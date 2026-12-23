package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import com.example.crypto.CryptoEngine
import com.example.util.DeviceCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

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

    private val isLowRam = DeviceCompat.isLowRamDevice(context)
    private val maxBytesCacheKb = if (isLowRam) 6 * 1024 else 16 * 1024
    private val maxThumbCacheKb = if (isLowRam) 3 * 1024 else 6 * 1024
    private val maxTempCacheBytes = if (isLowRam) 18L * 1024L * 1024L else 40L * 1024L * 1024L

    private val decryptedBytesCache = object : LruCache<String, ByteArray>(maxBytesCacheKb) {
        override fun sizeOf(key: String, value: ByteArray): Int = (value.size / 1024).coerceAtLeast(1)
        override fun entryRemoved(evicted: Boolean, key: String, oldValue: ByteArray, newValue: ByteArray?) {
            CryptoEngine.wipeBytes(oldValue)
        }
    }

    private val videoThumbCache = object : LruCache<String, Bitmap>(maxThumbCacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    @Volatile
    var stripExifByDefault: Boolean = true

    suspend fun importAndEncryptUri(uri: Uri, fallbackExt: String = "bin"): StoredMediaResult? =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val mime = resolver.getType(uri) ?: "application/octet-stream"
                var fileName = "file_${System.currentTimeMillis()}.$fallbackExt"
                var declaredSize = -1L
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) fileName = c.getString(nameIdx) ?: fileName
                        val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0) declaredSize = c.getLong(sizeIdx)
                    }
                }
                val durationMs = if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractDurationFromUri(uri)
                } else 0L

                val useStreaming = !mime.startsWith("image/") && (declaredSize < 0L || declaredSize > 1_500_000L)
                if (useStreaming) {
                    val targetFile = File(vaultDir, "${UUID.randomUUID()}.enc")
                    val totalBytes = resolver.openInputStream(uri)?.use { inp ->
                        FileOutputStream(targetFile).use { out ->
                            CryptoEngine.encryptStreamLocal(inp, out)
                        }
                    } ?: return@runCatching null
                    return@runCatching StoredMediaResult(
                        encPath = targetFile.absolutePath,
                        mimeType = mime,
                        sizeBytes = totalBytes,
                        durationMs = durationMs,
                        fileName = fileName,
                        thumbEncPath = null
                    )
                }

                val originalBytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
                val sanitizedBytes = if (stripExifByDefault && mime.startsWith("image/")) {
                    stripImageMetadata(originalBytes, mime)
                } else {
                    originalBytes
                }
                val targetFile = File(vaultDir, "${UUID.randomUUID()}.enc")
                if (sanitizedBytes.size > 1_500_000) {
                    ByteArrayInputStream(sanitizedBytes).use { inp ->
                        FileOutputStream(targetFile).use { out ->
                            CryptoEngine.encryptStreamLocal(inp, out)
                        }
                    }
                } else {
                    targetFile.writeBytes(CryptoEngine.encryptLocalBytes(sanitizedBytes))
                }
                val thumbEncPath = if (mime.startsWith("image/")) {
                    createAndEncryptImageThumbnail(sanitizedBytes)
                } else null
                if (sanitizedBytes.isNotEmpty() && sanitizedBytes.size <= 2_500_000) {
                    decryptedBytesCache.put(targetFile.absolutePath, sanitizedBytes.copyOf())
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
        val targetFile = File(vaultDir, "${UUID.randomUUID()}.enc")
        if (processed.size > 1_500_000) {
            ByteArrayInputStream(processed).use { inp ->
                FileOutputStream(targetFile).use { out ->
                    CryptoEngine.encryptStreamLocal(inp, out)
                }
            }
        } else {
            targetFile.writeBytes(CryptoEngine.encryptLocalBytes(processed))
        }
        val thumbEncPath = if (mimeType.startsWith("image/")) {
            createAndEncryptImageThumbnail(processed)
        } else null
        if (processed.isNotEmpty() && processed.size <= 2_500_000) {
            decryptedBytesCache.put(targetFile.absolutePath, processed.copyOf())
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
            val measuredDuration = if (durationMs > 0L) durationMs else extractDurationFromFile(sourceFile)
            val fileLen = sourceFile.length()
            if (fileLen > 1_500_000L && !mimeType.startsWith("image/")) {
                val targetFile = File(vaultDir, "${UUID.randomUUID()}.enc")
                val plainLen = FileInputStream(sourceFile).use { inp ->
                    FileOutputStream(targetFile).use { out ->
                        CryptoEngine.encryptStreamLocal(inp, out)
                    }
                }
                if (deleteSource) sourceFile.delete()
                return@runCatching StoredMediaResult(
                    encPath = targetFile.absolutePath,
                    mimeType = mimeType,
                    sizeBytes = plainLen,
                    durationMs = measuredDuration,
                    fileName = sourceFile.name,
                    thumbEncPath = null
                )
            }
            val rawBytes = sourceFile.readBytes()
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

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOpts)
            val maxAllowed = if (isLowRam) 1440 else 2048
            val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
            val sample = if (maxDim > maxAllowed) (maxDim / maxAllowed).coerceAtLeast(1) else 1
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }

            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts) ?: return@runCatching null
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
            val ok = rotated.compress(format, if (isLowRam) 86 else 92, out)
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
        decryptedBytesCache.get(encPath)?.let { cached ->
            if (cached.isNotEmpty() && !isCorruptedZeroPrefix(cached)) {
                return@withContext cached.copyOf()
            } else {
                decryptedBytesCache.remove(encPath)
            }
        }
        val file = File(encPath)
        if (!file.exists()) return@withContext null
        if (!isInsideVaultOrThumbs(file)) return@withContext null
        if (file.length() > 16L * 1024L * 1024L) {
            // Large files must be streamed to temp file instead of decoded wholesale into RAM
            return@withContext null
        }
        runCatching {
            val header = ByteArray(4)
            FileInputStream(file).use { it.read(header) }
            val plain = if (CryptoEngine.isStreamingEnvelope(header)) {
                val baos = ByteArrayOutputStream()
                FileInputStream(file).use { inp ->
                    if (!CryptoEngine.decryptStreamLocal(inp, baos)) return@runCatching null
                }
                baos.toByteArray()
            } else {
                CryptoEngine.decryptLocalBytes(file.readBytes())
            }
            if (plain.isEmpty() || isCorruptedZeroPrefix(plain)) return@runCatching null
            if (plain.size <= 2_500_000) {
                decryptedBytesCache.put(encPath, plain.copyOf())
            }
            plain
        }.getOrNull()
    }

    suspend fun decryptToTempFile(encPath: String?, extension: String = "tmp"): File? =
        withContext(Dispatchers.IO) {
            if (encPath.isNullOrBlank()) return@withContext null
            cacheMediaDir.mkdirs()
            trimTempCacheIfOversize()
            val srcFile = File(encPath)
            if (!srcFile.exists() || !isInsideVaultOrThumbs(srcFile)) return@withContext null
            val keyName = "${encPath.hashCode().toUInt()}_${srcFile.nameWithoutExtension}.$extension"
            val outFile = File(cacheMediaDir, keyName)
            if (outFile.exists() && outFile.length() > 0L && !isCorruptedZeroHeaderFile(outFile)) {
                outFile.setLastModified(System.currentTimeMillis())
                return@withContext outFile
            }
            if (outFile.exists()) {
                runCatching { outFile.delete() }
            }

            val header = ByteArray(4)
            runCatching { FileInputStream(srcFile).use { it.read(header) } }
            val partFile = File(cacheMediaDir, "$keyName.part")
            val ok = if (CryptoEngine.isStreamingEnvelope(header)) {
                runCatching {
                    FileInputStream(srcFile).use { inp ->
                        FileOutputStream(partFile).use { out ->
                            CryptoEngine.decryptStreamLocal(inp, out)
                        }
                    }
                }.getOrDefault(false)
            } else {
                val bytes = decryptToBytes(encPath)
                if (bytes != null && bytes.isNotEmpty()) {
                    partFile.writeBytes(bytes)
                    CryptoEngine.wipeBytes(bytes)
                    true
                } else false
            }
            if (!ok || !partFile.exists() || partFile.length() == 0L) {
                runCatching { partFile.delete() }
                return@withContext null
            }
            if (!partFile.renameTo(outFile)) {
                runCatching {
                    partFile.copyTo(outFile, overwrite = true)
                    partFile.delete()
                }
            }
            if (outFile.exists() && outFile.length() > 0L) outFile else null
        }

    private fun trimTempCacheIfOversize() {
        val files = cacheMediaDir.listFiles()?.toList().orEmpty()
        var total = files.sumOf { it.length() }
        if (total <= maxTempCacheBytes) return
        files.sortedBy { it.lastModified() }.forEach { f ->
            if (total <= maxTempCacheBytes / 2) return
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    private fun isCorruptedZeroPrefix(bytes: ByteArray): Boolean {
        if (bytes.size < 16) return false
        val inspectLen = minOf(64, bytes.size)
        for (i in 0 until inspectLen) {
            if (bytes[i] != 0.toByte()) return false
        }
        return true
    }

    private fun isCorruptedZeroHeaderFile(file: File): Boolean = runCatching {
        val len = minOf(64L, file.length()).toInt()
        if (len < 16) return@runCatching false
        val header = ByteArray(len)
        file.inputStream().use { inp ->
            var read = 0
            while (read < len) {
                val n = inp.read(header, read, len - read)
                if (n <= 0) break
                read += n
            }
            if (read < 16) return@runCatching false
            for (i in 0 until read) {
                if (header[i] != 0.toByte()) return@runCatching false
            }
            true
        }
    }.getOrDefault(true)

    suspend fun extractVideoThumbnail(encPath: String?): Bitmap? = withContext(Dispatchers.IO) {
        if (encPath.isNullOrBlank()) return@withContext null
        videoThumbCache.get(encPath)?.let { return@withContext it }
        val tempVideo = decryptToTempFile(encPath, "mp4") ?: return@withContext null
        val mmr = MediaMetadataRetriever()
        val thumb = try {
            mmr.setDataSource(tempVideo.absolutePath)
            val raw = mmr.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            raw?.let { downscaleBitmap(it, 320) }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
        if (thumb != null) videoThumbCache.put(encPath, thumb)
        thumb
    }

    private fun downscaleBitmap(bmp: Bitmap, maxDim: Int): Bitmap {
        val maxSide = maxOf(bmp.width, bmp.height)
        if (maxSide <= maxDim || maxSide <= 0) return bmp
        val scale = maxDim.toFloat() / maxSide.toFloat()
        val w = (bmp.width * scale).toInt().coerceAtLeast(1)
        val h = (bmp.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
        if (scaled !== bmp) bmp.recycle()
        return scaled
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

    fun createVoiceRecordingFile(extension: String = "m4a"): File {
        cameraTempDir.mkdirs()
        return File(cameraTempDir, "voice_${System.currentTimeMillis()}.$extension")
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

    fun clearMemoryCaches() {
        decryptedBytesCache.evictAll()
        videoThumbCache.evictAll()
    }

    suspend fun clearTempCache() = withContext(Dispatchers.IO) {
        cacheMediaDir.listFiles()?.forEach { it.delete() }
        cameraTempDir.listFiles()?.forEach { it.delete() }
        clearMemoryCaches()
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
        clearMemoryCaches()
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
