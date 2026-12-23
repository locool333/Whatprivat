package com.example.crypto

import kotlin.math.abs

/**
 * Pure-Kotlin ISO/IEC 18004 QR Code encoder (Byte mode, Error Correction Level L, Versions 1..14)
 * Supports pairing codes up to ~450 UTF-8 bytes without truncation. Zero external dependencies.
 */
object QrCodeGenerator {
    private val EXP_TABLE = IntArray(512)
    private val LOG_TABLE = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            EXP_TABLE[i] = x
            LOG_TABLE[x] = i
            x = x shl 1
            if (x >= 256) x = x xor 0x11D
        }
        for (i in 255 until 512) {
            EXP_TABLE[i] = EXP_TABLE[i - 255]
        }
    }

    private data class VersionSpec(
        val version: Int,
        val totalCodewords: Int,
        val ecCodewordsPerBlock: Int,
        val numBlocks: Int,
        val dataCodewords: Int,
        val alignmentCoords: IntArray
    )

    // Error Correction Level L specs (uniform or remainder-balanced RS blocks, Versions 1..14)
    private val SPECS = listOf(
        VersionSpec(1, 26, 7, 1, 19, intArrayOf()),
        VersionSpec(2, 44, 10, 1, 34, intArrayOf(6, 18)),
        VersionSpec(3, 70, 15, 1, 55, intArrayOf(6, 22)),
        VersionSpec(4, 100, 20, 1, 80, intArrayOf(6, 26)),
        VersionSpec(5, 134, 26, 1, 108, intArrayOf(6, 30)),
        VersionSpec(6, 172, 18, 2, 136, intArrayOf(6, 34)),
        VersionSpec(7, 196, 20, 2, 156, intArrayOf(6, 22, 38)),
        VersionSpec(8, 242, 24, 2, 194, intArrayOf(6, 24, 42)),
        VersionSpec(9, 292, 30, 2, 232, intArrayOf(6, 26, 46)),
        VersionSpec(10, 346, 18, 4, 274, intArrayOf(6, 28, 50)),
        VersionSpec(11, 404, 20, 4, 324, intArrayOf(6, 30, 54)),
        VersionSpec(12, 466, 24, 4, 370, intArrayOf(6, 32, 58)),
        VersionSpec(13, 532, 26, 4, 428, intArrayOf(6, 34, 62)),
        VersionSpec(14, 581, 30, 4, 461, intArrayOf(6, 26, 46, 66))
    )

    fun encode(content: String): Array<BooleanArray> {
        val bytes = content.toByteArray(Charsets.UTF_8)
        val spec = SPECS.firstOrNull { bytes.size + 3 <= it.dataCodewords } ?: SPECS.last()
        val maxDataLen = spec.dataCodewords - if (spec.version < 10) 2 else 3
        val dataBytes = if (bytes.size > maxDataLen) bytes.copyOf(maxDataLen) else bytes

        val bitBuffer = BitBuffer()
        bitBuffer.append(0b0100, 4)
        bitBuffer.append(dataBytes.size, if (spec.version < 10) 8 else 16)
        for (b in dataBytes) {
            bitBuffer.append(b.toInt() and 0xFF, 8)
        }
        val totalDataBits = spec.dataCodewords * 8
        bitBuffer.append(0, minOf(4, totalDataBits - bitBuffer.length))
        while (bitBuffer.length % 8 != 0) bitBuffer.append(0, 1)
        var pad = 0xEC
        while (bitBuffer.length < totalDataBits) {
            bitBuffer.append(pad, 8)
            pad = if (pad == 0xEC) 0x11 else 0xEC
        }

        val dataCodewords = bitBuffer.toBytes()
        val allCodewords = interleaveWithEcc(dataCodewords, spec)

        val size = 17 + 4 * spec.version
        val modules = Array(size) { BooleanArray(size) }
        val isFunction = Array(size) { BooleanArray(size) }

        drawFunctionPatterns(modules, isFunction, spec)
        drawDataBits(modules, isFunction, allCodewords)

        val bestMask = (0..7).minByOrNull { mask ->
            val candidate = Array(size) { r -> modules[r].clone() }
            applyMask(candidate, isFunction, mask)
            drawFormatInfo(candidate, mask)
            penaltyScore(candidate)
        } ?: 0

        applyMask(modules, isFunction, bestMask)
        drawFormatInfo(modules, bestMask)
        return modules
    }

    private fun interleaveWithEcc(data: ByteArray, spec: VersionSpec): ByteArray {
        val blockDataLen = spec.dataCodewords / spec.numBlocks
        val remainder = spec.dataCodewords % spec.numBlocks
        val dataBlocks = Array(spec.numBlocks) { b ->
            val shortBlocks = spec.numBlocks - remainder
            val start = if (b < shortBlocks) b * blockDataLen
            else shortBlocks * blockDataLen + (b - shortBlocks) * (blockDataLen + 1)
            val len = blockDataLen + if (b >= shortBlocks) 1 else 0
            data.copyOfRange(start, start + len)
        }
        val ecBlocks = Array(spec.numBlocks) { b ->
            reedSolomonRemainder(dataBlocks[b], spec.ecCodewordsPerBlock)
        }
        val result = ArrayList<Byte>(spec.totalCodewords)
        val maxData = dataBlocks.maxOf { it.size }
        for (i in 0 until maxData) {
            for (b in 0 until spec.numBlocks) {
                if (i < dataBlocks[b].size) result.add(dataBlocks[b][i])
            }
        }
        for (i in 0 until spec.ecCodewordsPerBlock) {
            for (b in 0 until spec.numBlocks) {
                result.add(ecBlocks[b][i])
            }
        }
        return result.toByteArray()
    }

    private fun reedSolomonRemainder(data: ByteArray, degree: Int): ByteArray {
        val gen = IntArray(degree + 1)
        gen[0] = 1
        for (i in 0 until degree) {
            for (j in i downTo 0) {
                gen[j + 1] = gen[j + 1] xor gfMul(gen[j], EXP_TABLE[i])
            }
        }
        val rem = IntArray(degree)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor rem[0]
            System.arraycopy(rem, 1, rem, 0, degree - 1)
            rem[degree - 1] = 0
            for (i in 0 until degree) {
                rem[i] = rem[i] xor gfMul(gen[i + 1], factor)
            }
        }
        return ByteArray(degree) { rem[it].toByte() }
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return EXP_TABLE[LOG_TABLE[a] + LOG_TABLE[b]]
    }

    private fun drawFunctionPatterns(modules: Array<BooleanArray>, isFunc: Array<BooleanArray>, spec: VersionSpec) {
        val size = modules.size
        for (i in 0 until size) {
            setFunc(modules, isFunc, 6, i, i % 2 == 0)
            setFunc(modules, isFunc, i, 6, i % 2 == 0)
        }
        drawFinder(modules, isFunc, 3, 3)
        drawFinder(modules, isFunc, size - 4, 3)
        drawFinder(modules, isFunc, 3, size - 4)
        val coords = spec.alignmentCoords
        for (r in coords) {
            for (c in coords) {
                if ((r == 6 && c == 6) || (r == 6 && c == size - 7) || (r == size - 7 && c == 6)) continue
                for (dr in -2..2) {
                    for (dc in -2..2) {
                        setFunc(modules, isFunc, c + dc, r + dr, maxOf(abs(dr), abs(dc)) != 1)
                    }
                }
            }
        }
        for (i in 0..8) {
            if (i != 6) {
                setFunc(modules, isFunc, 8, i, false)
                setFunc(modules, isFunc, i, 8, false)
            }
        }
        for (i in 0..7) {
            setFunc(modules, isFunc, size - 1 - i, 8, false)
            setFunc(modules, isFunc, 8, size - 1 - i, false)
        }
        setFunc(modules, isFunc, 8, size - 8, true)
        if (spec.version >= 7) {
            drawVersionInfo(modules, isFunc, spec.version)
        }
    }

    private fun drawFinder(modules: Array<BooleanArray>, isFunc: Array<BooleanArray>, cx: Int, cy: Int) {
        val size = modules.size
        for (dy in -4..4) {
            for (dx in -4..4) {
                val x = cx + dx
                val y = cy + dy
                if (x in 0 until size && y in 0 until size) {
                    val dist = maxOf(abs(dx), abs(dy))
                    setFunc(modules, isFunc, x, y, dist != 2 && dist != 4)
                }
            }
        }
    }

    private fun drawVersionInfo(modules: Array<BooleanArray>, isFunc: Array<BooleanArray>, version: Int) {
        val size = modules.size
        var rem = version
        repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
        val bits = (version shl 12) or rem
        for (i in 0 until 18) {
            val bit = ((bits ushr i) and 1) == 1
            val a = size - 11 + i % 3
            val b = i / 3
            setFunc(modules, isFunc, a, b, bit)
            setFunc(modules, isFunc, b, a, bit)
        }
    }

    /**
     * Fixed ISO/IEC 18004 format information placement:
     * Copy 1: top-left around finder (col=8 rows 0..5,7,8; row=8 cols 7,5..0)
     * Copy 2: bits 0..7 vertical bottom-left (col=8, row=size-1..size-8),
     *         bits 8..14 horizontal top-right (row=8, col=size-7..size-1)
     */
    private fun drawFormatInfo(modules: Array<BooleanArray>, mask: Int) {
        val size = modules.size
        val data = (0b01 shl 3) or mask // ECC Level L = 01
        var rem = data
        repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
        val bits = ((data shl 10) or rem) xor 0x5412

        // First copy (top-left)
        for (i in 0..5) modules[i][8] = ((bits ushr i) and 1) == 1
        modules[7][8] = ((bits ushr 6) and 1) == 1
        modules[8][8] = ((bits ushr 7) and 1) == 1
        modules[8][7] = ((bits ushr 8) and 1) == 1
        for (i in 9..14) modules[8][14 - i] = ((bits ushr i) and 1) == 1

        // Second copy (bottom-left vertical for bits 0..6, top-right horizontal for bits 7..14)
        for (i in 0..6) modules[size - 1 - i][8] = ((bits ushr i) and 1) == 1
        for (i in 7..14) modules[8][size - 15 + i] = ((bits ushr i) and 1) == 1

        // Always-dark module
        modules[size - 8][8] = true
    }

    private fun drawDataBits(modules: Array<BooleanArray>, isFunc: Array<BooleanArray>, data: ByteArray) {
        val size = modules.size
        var bitIdx = 0
        var upward = true
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right--
            for (vert in 0 until size) {
                val y = if (upward) size - 1 - vert else vert
                for (j in 0..1) {
                    val x = right - j
                    if (!isFunc[y][x]) {
                        val dark = bitIdx < data.size * 8 &&
                            (((data[bitIdx ushr 3].toInt() and 0xFF) ushr (7 - (bitIdx and 7))) and 1) == 1
                        modules[y][x] = dark
                        bitIdx++
                    }
                }
            }
            upward = !upward
            right -= 2
        }
    }

    private fun applyMask(modules: Array<BooleanArray>, isFunc: Array<BooleanArray>, mask: Int) {
        val size = modules.size
        for (y in 0 until size) {
            for (x in 0 until size) {
                if (isFunc[y][x]) continue
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> (x * y) % 2 + (x * y) % 3 == 0
                    6 -> ((x * y) % 2 + (x * y) % 3) % 2 == 0
                    else -> ((x + y) % 2 + (x * y) % 3) % 2 == 0
                }
                if (invert) modules[y][x] = !modules[y][x]
            }
        }
    }

    private fun penaltyScore(modules: Array<BooleanArray>): Int {
        val size = modules.size
        var score = 0
        for (y in 0 until size) {
            var run = 1
            for (x in 1 until size) {
                if (modules[y][x] == modules[y][x - 1]) {
                    run++
                    if (run == 5) score += 3 else if (run > 5) score++
                } else run = 1
            }
        }
        for (x in 0 until size) {
            var run = 1
            for (y in 1 until size) {
                if (modules[y][x] == modules[y - 1][x]) {
                    run++
                    if (run == 5) score += 3 else if (run > 5) score++
                } else run = 1
            }
        }
        return score
    }

    private fun setFunc(modules: Array<BooleanArray>, isFunc: Array<BooleanArray>, x: Int, y: Int, dark: Boolean) {
        modules[y][x] = dark
        isFunc[y][x] = true
    }

    private class BitBuffer {
        private val bits = ArrayList<Boolean>()
        val length: Int get() = bits.size
        fun append(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                bits.add(((value ushr i) and 1) == 1)
            }
        }
        fun toBytes(): ByteArray {
            val out = ByteArray((bits.size + 7) / 8)
            for (i in bits.indices) {
                if (bits[i]) {
                    out[i ushr 3] = (out[i ushr 3].toInt() or (1 shl (7 - (i and 7)))).toByte()
                }
            }
            return out
        }
    }
}
