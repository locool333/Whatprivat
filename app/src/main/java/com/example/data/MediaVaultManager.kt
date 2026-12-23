package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.example.crypto.CryptoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class StoredMediaResult(
    val encPath: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val fileName: String,
    val thumbEncPath: String? = null
)

class MediaVaultManager(private val context: Context) {
    private val vaultDir: File = File(context.filesDir, "vault").apply { mkdirs() }
    private val thumbDir: File = File(context.filesDir, "vault_thumbs").apply { mkdirs() }
    private val cacheMediaDir: File = File(context.cacheDir, "media_cache").apply { mkdirs() }
    private val cameraTempDir: File = File(context.cacheDir, "camera_capture").apply { mkdirs() }
    private val exportsDir: File = File(context.filesDir, "exports").apply { mkdirs() }

    private val decryptedBytesCache = ConcurrentHashMap<String, ByteArray>()
    private val videoThumbCache = ConcurrentHashMap<String, Bitmap>()

    @Volatile
    var stripExifByDefault: Boolean = true

    suspend fun importAndEncryptUri(uri: Uri, fallbackExt: String = "bin"): StoredMediaResult? =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val mime = resolver.getType(uri) ?: "application/octet-stream"
                var fileName = "file_${System.currentTimeMillis()}.$fallbackExt"
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) fileName = c.getString(idx) ?: fileName
                    }
                }
                val originalBytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
                val sanitizedBytes = if (stripExifByDefault && mime.startsWith("image/")) {
                    stripImageMetadata(originalBytes, mime)
                } else {
                    originalBytes
                }
                val durationMs = if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractDurationFromUri(uri)
                } else 0L
                val encBytes = CryptoEngine.encryptLocalBytes(sanitizedBytes)
                val targetFile = File(vaultDir, "${UUID.randomUUID()}.enc")
                targetFile.writeBytes(encBytes)
                val thumbEncPath = if (mime.startsWith("image/")) {
                    createAndEncryptImageThumbnail(sanitizedBytes)
                } else null
                if (sanitizedBytes.size <= 4_000_000) {
                    decryptedBytesCache[targetFile.absolutePath] = sanitizedBytes
                }
                StoredMediaResult(
                    encPath = targetFile.absolutePath,
                    mimeType = mime,
                    sizeBytes = sanitizedBytes.size.toLong(),
                    durationMs = durationMs,
                    fileName = fileName,
                    thumbEncPath = thumbEncPath
                )
            }.getOrNull()
        }

    suspend fun encryptAndStoreBytes(
        rawBytes: ByteArray,
        mimeType: String,
        fileName: String,
        durationMs: Long = 0L,
        stripMetadata: Boolean = stripExifByDefault
    ): StoredMediaResult = withContext(Dispatchers.IO) {
        val processed = if (stripMetadata && mimeType.startsWith("image/")) {
            stripImageMetadata(rawBytes, mimeType)
        } else {
            rawBytes
        }
        val encBytes = CryptoEngine.encryptLocalBytes(processed)
        val targetFile = File(vaultDir, "${UUID.randomUUID()}.enc")
        targetFile.writeBytes(encBytes)
        val thumbEncPath = if (mimeType.startsWith("image/")) {
            createAndEncryptImageThumbnail(processed)
        } else null
        if (processed.size <= 4_000_000) {
            decryptedBytesCache[targetFile.absolutePath] = processed
        }
        StoredMediaResult(
            encPath = targetFile.absolutePath,
            mimeType = mimeType,
            sizeBytes = processed.size.toLong(),
            durationMs = durationMs,
            fileName = fileName,
            thumbEncPath = thumbEncPath
        )
    }

    suspend fun encryptAndStoreFile(
        sourceFile: File,
        mimeType: String,
        durationMs: Long = 0L,
        deleteSource: Boolean = true
    ): StoredMediaResult? = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || sourceFile.length() == 0L) return@withContext null
        runCatching {
            val rawBytes = sourceFile.readBytes()
            val measuredDuration = if (durationMs > 0L) durationMs else extractDurationFromFile(sourceFile)
            val stored = encryptAndStoreBytes(rawBytes, mimeType, sourceFile.name, measuredDuration)
            CryptoEngine.wipeBytes(rawBytes)
            if (deleteSource) sourceFile.delete()
            stored
        }.getOrNull()
    }

    fun stripImageMetadata(rawBytes: ByteArray, mimeType: String): ByteArray {
        if (rawBytes.isEmpty()) return rawBytes
        if (mimeType.equals("image/gif", ignoreCase = true)) return rawBytes

        val reencoded = runCatching {
            val orientation = runCatching {
                ExifInterface(ByteArrayInputStream(rawBytes))
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return@runCatching null
            val rotated = applyOrientation(decoded, orientation)
            val out = ByteArrayOutputStream()
            val format = when {
                mimeType.contains("png", ignoreCase = true) -> Bitmap.CompressFormat.PNG
                mimeType.contains("webp", ignoreCase = true) -> {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
                else -> Bitmap.CompressFormat.JPEG
            }
            val ok = rotated.compress(format, 92, out)
            if (rotated !== decoded) rotated.recycle()
            decoded.recycle()
            if (ok && out.size() > 0) out.toByteArray() else null
        }.getOrNull()

        if (reencoded != null) return reencoded

        if (rawBytes.size >= 4 && (rawBytes[0].toInt() and 0xFF) == 0xFF && (rawBytes[1].toInt() and 0xFF) == 0xD8) {
            return stripJpegMetadataSegments(rawBytes)
        }
        return rawBytes
    }

    private fun stripJpegMetadataSegments(jpeg: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(jpeg.size)
        out.write(0xFF)
        out.write(0xD8)
        var i = 2
        while (i + 1 < jpeg.size) {
            if ((jpeg[i].toInt() and 0xFF) != 0xFF) {
                out.write(jpeg, i, jpeg.size - i)
                break
            }
            while (i < jpeg.size && (jpeg[i].toInt() and 0xFF) == 0xFF) i++
            if (i >= jpeg.size) break
            val marker = jpeg[i].toInt() and 0xFF
            i++
            if (marker == 0xDA) {
                out.write(0xFF)
                out.write(marker)
                out.write(jpeg, i, jpeg.size - i)
                break
            }
            if (marker == 0xD9) {
                out.write(0xFF)
                out.write(marker)
                break
            }
            if (marker in 0xD0..0xD7 || marker == 0x01) {
                out.write(0xFF)
                out.write(marker)
                continue
            }
            if (i + 1 >= jpeg.size) break
            val segLen = ((jpeg[i].toInt() and 0xFF) shl 8) or (jpeg[i + 1].toInt() and 0xFF)
            if (segLen < 2 || i + segLen > jpeg.size) break
            val shouldDrop = (marker in 0xE1..0xEF) || marker == 0xFE
            if (!shouldDrop) {
                out.write(0xFF)
                out.write(marker)
                out.write(jpeg, i, segLen)
            }
            i += segLen
        }
        return out.toByteArray()
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    private fun createAndEncryptImageThumbnail(rawBytes: ByteArray): String? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
        val maxDim = maxOf(opts.outWidth, opts.outHeight)
        if (maxDim <= 0) return@runCatching null
        val sample = (maxDim / 240).coerceAtLeast(1)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts) ?: return@runCatching null
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 70, out)
        bmp.recycle()
        val enc = CryptoEngine.encryptLocalBytes(out.toByteArray())
        val f = File(thumbDir, "${UUID.randomUUID()}.tenc")
        f.writeBytes(enc)
        f.absolutePath
    }.getOrNull()

    suspend fun decryptToBytes(encPath: String?): ByteArray? = withContext(Dispatchers.IO) {
        if (encPath.isNullOrBlank()) return@withContext null
        decryptedBytesCache[encPath]?.let { return@withContext it }
        val file = File(encPath)
        if (!file.exists()) return@withContext null
        if (!isInsideVaultOrThumbs(file)) return@withContext null
        runCatching {
            val plain = CryptoEngine.decryptLocalBytes(file.readBytes())
            if (plain.size <= 4_000_000) {
                decryptedBytesCache[encPath] = plain
            }
            plain
        }.getOrNull()
    }

    suspend fun decryptToTempFile(encPath: String?, extension: String = "tmp"): File? =
        withContext(Dispatchers.IO) {
            if (encPath.isNullOrBlank()) return@withContext null
            val keyName = "${encPath.hashCode().toUInt()}_${File(encPath).nameWithoutExtension}.$extension"
            val outFile = File(cacheMediaDir, keyName)
            if (outFile.exists() && outFile.length() > 0L) return@withContext outFile
            val bytes = decryptToBytes(encPath) ?: return@withContext null
            outFile.writeBytes(bytes)
            outFile
        }

    suspend fun extractVideoThumbnail(encPath: String?): Bitmap? = withContext(Dispatchers.IO) {
        if (encPath.isNullOrBlank()) return@withContext null
        videoThumbCache[encPath]?.let { return@withContext it }
        val tempVideo = decryptToTempFile(encPath, "mp4") ?: return@withContext null
        val mmr = MediaMetadataRetriever()
        val thumb = try {
            mmr.setDataSource(tempVideo.absolutePath)
            mmr.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
        if (thumb != null) videoThumbCache[encPath] = thumb
        thumb
    }

    suspend fun secureDeleteMedia(encPath: String?) = withContext(Dispatchers.IO) {
        if (encPath.isNullOrBlank()) return@withContext
        decryptedBytesCache.remove(encPath)
        videoThumbCache.remove(encPath)
        val file = File(encPath)
        if (file.exists() && isInsideVaultOrThumbs(file)) {
            runCatching { file.delete() }
        }
    }

    fun createCameraCaptureFile(extension: String = "jpg"): File {
        cameraTempDir.mkdirs()
        return File(cameraTempDir, "cap_${System.currentTimeMillis()}.$extension")
    }

    fun createVoiceRecordingFile(): File {
        cameraTempDir.mkdirs()
        return File(cameraTempDir, "voice_${System.currentTimeMillis()}.m4a")
    }

    suspend fun calculateVaultSizeBytes(): Long = withContext(Dispatchers.IO) {
        val v1 = vaultDir.listFiles()?.sumOf { it.length() } ?: 0L
        val v2 = thumbDir.listFiles()?.sumOf { it.length() } ?: 0L
        v1 + v2
    }

    suspend fun calculateCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        val c1 = cacheMediaDir.listFiles()?.sumOf { it.length() } ?: 0L
        val c2 = cameraTempDir.listFiles()?.sumOf { it.length() } ?: 0L
        c1 + c2
    }

    suspend fun clearTempCache() = withContext(Dispatchers.IO) {
        cacheMediaDir.listFiles()?.forEach { it.delete() }
        cameraTempDir.listFiles()?.forEach { it.delete() }
        decryptedBytesCache.values.forEach { CryptoEngine.wipeBytes(it) }
        decryptedBytesCache.clear()
        videoThumbCache.clear()
    }

    suspend fun exportPassphraseBackup(jsonContent: String, passphrase: String): File =
        withContext(Dispatchers.IO) {
            val payload = CryptoEngine.encryptWithPassphrase(jsonContent.toByteArray(Charsets.UTF_8), passphrase)
            val out = File(exportsDir, "privchat_backup_${System.currentTimeMillis()}.pvenc")
            out.writeBytes(payload)
            out
        }

    suspend fun wipeAllMedia() = withContext(Dispatchers.IO) {
        vaultDir.listFiles()?.forEach { it.delete() }
        thumbDir.listFiles()?.forEach { it.delete() }
        cacheMediaDir.listFiles()?.forEach { it.delete() }
        cameraTempDir.listFiles()?.forEach { it.delete() }
        exportsDir.listFiles()?.forEach { it.delete() }
        decryptedBytesCache.values.forEach { CryptoEngine.wipeBytes(it) }
        decryptedBytesCache.clear()
        videoThumbCache.clear()
    }

    private fun isInsideVaultOrThumbs(file: File): Boolean = runCatching {
        val canonical = file.canonicalPath
        canonical.startsWith(vaultDir.canonicalPath + File.separator) ||
            canonical.startsWith(thumbDir.canonicalPath + File.separator)
    }.getOrDefault(false)

    private fun extractDurationFromUri(uri: Uri): Long {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun extractDurationFromFile(file: File): Long {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { mmr.release() }
        }
    }
}
