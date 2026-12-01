package com.nizhal.gallery.core.ui.components

import android.net.Uri

/**
 * Pure offline ISO/IEC 18004 QR Code encoder (Byte mode, Error Correction Level M, Versions 1..10).
 * Used to render scannable UPI payment QR codes with zero network dependency.
 */
object QrCodeGenerator {

    data class QrMatrix(val size: Int, val modules: BooleanArray) {
        operator fun get(x: Int, y: Int): Boolean = modules[y * size + x]

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is QrMatrix) return false
            return size == other.size && modules.contentEquals(other.modules)
        }

        override fun hashCode(): Int = 31 * size + modules.contentHashCode()
    }

    fun buildUpiPaymentUri(upiId: String, payeeName: String): String {
        val cleanId = upiId.trim()
        val cleanName = payeeName.trim().ifBlank { "Developer" }
        return "upi://pay?pa=${Uri.encode(cleanId)}&pn=${Uri.encode(cleanName)}&cu=INR"
    }

    fun encodeUtf8(text: String): QrMatrix {
        val payload = text.toByteArray(Charsets.UTF_8)
        val versionSpec = VERSION_SPECS_M.firstOrNull { spec ->
            val countBits = if (spec.version <= 9) 8 else 16
            val usedBits = 4 + countBits + payload.size * 8
            usedBits <= spec.totalDataBytes * 8
        } ?: error("Payload too long (${payload.size} bytes) for QR versions 1..10")

        val dataCodewords = buildDataCodewords(payload, versionSpec)
        val finalBytes = interleaveDataAndEc(dataCodewords, versionSpec)
        return buildMatrix(versionSpec.version, finalBytes)
    }

    private data class VersionSpecM(
        val version: Int,
        val totalDataBytes: Int,
        val ecPerBlock: Int,
        val block1Count: Int,
        val block1DataLen: Int,
        val block2Count: Int = 0
    ) {
        val totalBlocks: Int get() = block1Count + block2Count
        val totalOutputBytes: Int get() = totalDataBytes + totalBlocks * ecPerBlock
    }

    private val VERSION_SPECS_M = listOf(
        VersionSpecM(version = 1, totalDataBytes = 16, ecPerBlock = 10, block1Count = 1, block1DataLen = 16),
        VersionSpecM(version = 2, totalDataBytes = 28, ecPerBlock = 16, block1Count = 1, block1DataLen = 28),
        VersionSpecM(version = 3, totalDataBytes = 44, ecPerBlock = 26, block1Count = 1, block1DataLen = 44),
        VersionSpecM(version = 4, totalDataBytes = 64, ecPerBlock = 18, block1Count = 2, block1DataLen = 32),
        VersionSpecM(version = 5, totalDataBytes = 86, ecPerBlock = 24, block1Count = 2, block1DataLen = 43),
        VersionSpecM(version = 6, totalDataBytes = 108, ecPerBlock = 16, block1Count = 4, block1DataLen = 27),
        VersionSpecM(version = 7, totalDataBytes = 124, ecPerBlock = 18, block1Count = 4, block1DataLen = 31),
        VersionSpecM(version = 8, totalDataBytes = 154, ecPerBlock = 22, block1Count = 2, block1DataLen = 38, block2Count = 2),
        VersionSpecM(version = 9, totalDataBytes = 182, ecPerBlock = 22, block1Count = 3, block1DataLen = 36, block2Count = 2),
        VersionSpecM(version = 10, totalDataBytes = 216, ecPerBlock = 26, block1Count = 4, block1DataLen = 43, block2Count = 1)
    )

    private val ALIGNMENT_POSITIONS = arrayOf(
        intArrayOf(),
        intArrayOf(6, 18),
        intArrayOf(6, 22),
        intArrayOf(6, 26),
        intArrayOf(6, 30),
        intArrayOf(6, 34),
        intArrayOf(6, 22, 38),
        intArrayOf(6, 24, 42),
        intArrayOf(6, 26, 46),
        intArrayOf(6, 28, 50)
    )

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var value = 1
        for (i in 0 until 255) {
            GF_EXP[i] = value
            GF_EXP[i + 255] = value
            GF_LOG[value] = i
            value = value shl 1
            if ((value and 0x100) != 0) {
                value = value xor 0x11D
            }
        }
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[GF_LOG[a] + GF_LOG[b]]
    }

    private fun buildGeneratorPoly(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val factor = intArrayOf(1, GF_EXP[i])
            val next = IntArray(poly.size + 1)
            for (pIdx in poly.indices) {
                next[pIdx] = next[pIdx] xor gfMul(poly[pIdx], factor[0])
                next[pIdx + 1] = next[pIdx + 1] xor gfMul(poly[pIdx], factor[1])
            }
            poly = next
        }
        return poly
    }

    private fun computeReedSolomonEc(data: ByteArray, ecCount: Int): ByteArray {
        val gen = buildGeneratorPoly(ecCount)
        val buffer = IntArray(data.size + ecCount)
        for (i in data.indices) {
            buffer[i] = data[i].toInt() and 0xFF
        }
        for (i in data.indices) {
            val coef = buffer[i]
            if (coef != 0) {
                for (j in 1 until gen.size) {
                    buffer[i + j] = buffer[i + j] xor gfMul(gen[j], coef)
                }
            }
        }
        return ByteArray(ecCount) { idx -> buffer[data.size + idx].toByte() }
    }

    private fun buildDataCodewords(payload: ByteArray, spec: VersionSpecM): ByteArray {
        val totalBits = spec.totalDataBytes * 8
        val bits = ArrayList<Int>(totalBits)
        fun appendBits(value: Int, count: Int) {
            for (shift in (count - 1) downTo 0) {
                bits.add((value ushr shift) and 1)
            }
        }

        // Mode indicator: Byte (0100)
        appendBits(0b0100, 4)
        // Character count indicator
        val countBits = if (spec.version <= 9) 8 else 16
        appendBits(payload.size, countBits)
        for (b in payload) {
            appendBits(b.toInt() and 0xFF, 8)
        }
        // Terminator up to 4 zero bits
        val termBits = minOf(4, totalBits - bits.size)
        repeat(termBits) { bits.add(0) }
        // Pad to byte boundary
        while (bits.size % 8 != 0) bits.add(0)

        val out = ByteArray(spec.totalDataBytes)
        var byteIdx = 0
        var bitCursor = 0
        while (bitCursor < bits.size) {
            var v = 0
            for (k in 0 until 8) {
                v = (v shl 1) or bits[bitCursor + k]
            }
            out[byteIdx++] = v.toByte()
            bitCursor += 8
        }
        val padBytes = byteArrayOf(0xEC.toByte(), 0x11)
        var padIdx = 0
        while (byteIdx < spec.totalDataBytes) {
            out[byteIdx++] = padBytes[padIdx % 2]
            padIdx++
        }
        return out
    }

    private fun interleaveDataAndEc(dataCodewords: ByteArray, spec: VersionSpecM): ByteArray {
        val dataBlocks = ArrayList<ByteArray>(spec.totalBlocks)
        val ecBlocks = ArrayList<ByteArray>(spec.totalBlocks)
        var offset = 0
        repeat(spec.block1Count) {
            val block = dataCodewords.copyOfRange(offset, offset + spec.block1DataLen)
            offset += spec.block1DataLen
            dataBlocks.add(block)
            ecBlocks.add(computeReedSolomonEc(block, spec.ecPerBlock))
        }
        val block2Len = spec.block1DataLen + 1
        repeat(spec.block2Count) {
            val block = dataCodewords.copyOfRange(offset, offset + block2Len)
            offset += block2Len
            dataBlocks.add(block)
            ecBlocks.add(computeReedSolomonEc(block, spec.ecPerBlock))
        }

        val out = ByteArray(spec.totalOutputBytes)
        var outPos = 0
        val maxDataLen = maxOf(spec.block1DataLen, if (spec.block2Count > 0) block2Len else 0)
        for (col in 0 until maxDataLen) {
            for (block in dataBlocks) {
                if (col < block.size) out[outPos++] = block[col]
            }
        }
        for (col in 0 until spec.ecPerBlock) {
            for (ec in ecBlocks) {
                out[outPos++] = ec[col]
            }
        }
        return out
    }

    private fun buildMatrix(version: Int, codewords: ByteArray): QrMatrix {
        val size = 4 * version + 17
        val modules = BooleanArray(size * size)
        val isFunction = BooleanArray(size * size)

        fun setFn(x: Int, y: Int, dark: Boolean) {
            if (x in 0 until size && y in 0 until size) {
                val idx = y * size + x
                modules[idx] = dark
                isFunction[idx] = true
            }
        }

        fun isFinderDark(dx: Int, dy: Int): Boolean {
            if (dx !in 0..6 || dy !in 0..6) return false
            val onOuterBorder = dx == 0 || dx == 6 || dy == 0 || dy == 6
            val inCenterSquare = dx in 2..4 && dy in 2..4
            return onOuterBorder || inCenterSquare
        }

        fun drawFinder(startX: Int, startY: Int) {
            for (dy in -1..7) {
                for (dx in -1..7) {
                    val x = startX + dx
                    val y = startY + dy
                    if (x in 0 until size && y in 0 until size) {
                        setFn(x, y, isFinderDark(dx, dy))
                    }
                }
            }
        }

        drawFinder(0, 0)
        drawFinder(size - 7, 0)
        drawFinder(0, size - 7)

        // Timing patterns
        for (i in 8 until size - 8) {
            val dark = i % 2 == 0
            setFn(i, 6, dark)
            setFn(6, i, dark)
        }

        // Alignment patterns
        fun overlapsFinder(ax: Int, ay: Int): Boolean {
            val topLeft = ax <= 8 && ay <= 8
            val topRight = ax >= size - 9 && ay <= 8
            val bottomLeft = ax <= 8 && ay >= size - 9
            return topLeft || topRight || bottomLeft
        }
        val alignCoords = ALIGNMENT_POSITIONS[version - 1]
        for (ay in alignCoords) {
            for (ax in alignCoords) {
                if (overlapsFinder(ax, ay)) continue
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val dark = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1
                        setFn(ax + dx, ay + dy, dark)
                    }
                }
            }
        }

        // Reserve format info strips + fixed dark module
        for (i in 0..8) {
            if (i != 6) {
                setFn(8, i, false)
                setFn(i, 8, false)
            }
        }
        for (i in (size - 8) until size) {
            setFn(i, 8, false)
            setFn(8, i, false)
        }
        setFn(8, 4 * version + 9, true)

        // Version info (versions 7..10)
        if (version >= 7) {
            var rem = version
            repeat(12) {
                rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25)
            }
            val versionBits = (version shl 12) or rem
            for (i in 0 until 18) {
                val dark = ((versionBits ushr i) and 1) != 0
                val a = size - 11 + (i % 3)
                val b = i / 3
                setFn(a, b, dark)
                setFn(b, a, dark)
            }
        }

        // Zigzag data placement
        var bitIdx = 0
        val totalDataBits = codewords.size * 8
        var rightCol = size - 1
        while (rightCol >= 1) {
            if (rightCol == 6) rightCol = 5
            for (vert in 0 until size) {
                for (j in 0..1) {
                    val x = rightCol - j
                    val upward = ((rightCol + 1) and 2) == 0
                    val y = if (upward) size - 1 - vert else vert
                    val idx = y * size + x
                    if (!isFunction[idx] && bitIdx < totalDataBits) {
                        val b = codewords[bitIdx ushr 3].toInt() and 0xFF
                        modules[idx] = ((b ushr (7 - (bitIdx and 7))) and 1) != 0
                        bitIdx++
                    }
                }
            }
            rightCol -= 2
        }

        // Pick best mask pattern 0..7
        var bestPenalty = Int.MAX_VALUE
        var bestModules = modules
        for (mask in 0..7) {
            val candidate = modules.copyOf()
            applyMask(size, candidate, isFunction, mask)
            writeFormatInfo(size, candidate, mask)
            val penalty = evaluatePenalty(size, candidate)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestModules = candidate
            }
        }
        return QrMatrix(size = size, modules = bestModules)
    }

    private fun shouldInvertMask(mask: Int, x: Int, y: Int): Boolean = when (mask) {
        0 -> (x + y) % 2 == 0
        1 -> y % 2 == 0
        2 -> x % 3 == 0
        3 -> (x + y) % 3 == 0
        4 -> ((y / 2) + (x / 3)) % 2 == 0
        5 -> ((x * y) % 2 + (x * y) % 3) == 0
        6 -> (((x * y) % 2 + (x * y) % 3) % 2) == 0
        7 -> (((x + y) % 2 + (x * y) % 3) % 2) == 0
        else -> false
    }

    private fun applyMask(size: Int, modules: BooleanArray, isFunction: BooleanArray, mask: Int) {
        for (y in 0 until size) {
            for (x in 0 until size) {
                val idx = y * size + x
                if (!isFunction[idx] && shouldInvertMask(mask, x, y)) {
                    modules[idx] = !modules[idx]
                }
            }
        }
    }

    private fun writeFormatInfo(size: Int, modules: BooleanArray, mask: Int) {
        // EC Level M = 00
        val data = mask and 0x07
        var rem = data
        repeat(10) {
            rem = (rem shl 1) xor ((rem ushr 9) * 0x537)
        }
        val bits = ((data shl 10) or rem) xor 0x5412

        // Copy 1: around top-left finder (bit 14 MSB -> bit 0 LSB)
        for (b in 9..14) modules[8 * size + (14 - b)] = ((bits ushr b) and 1) != 0
        modules[8 * size + 7] = ((bits ushr 8) and 1) != 0
        modules[8 * size + 8] = ((bits ushr 7) and 1) != 0
        modules[7 * size + 8] = ((bits ushr 6) and 1) != 0
        for (b in 0..5) modules[b * size + 8] = ((bits ushr b) and 1) != 0

        // Copy 2: bottom-left (bits 14..8) and top-right (bits 7..0)
        for (b in 8..14) modules[(size - 1 - (14 - b)) * size + 8] = ((bits ushr b) and 1) != 0
        modules[(size - 8) * size + 8] = true
        for (b in 0..7) modules[8 * size + (size - 1 - b)] = ((bits ushr b) and 1) != 0
    }

    private fun evaluatePenalty(size: Int, modules: BooleanArray): Int {
        var score = 0
        // N1: runs of 5+ same color in rows and columns
        for (y in 0 until size) {
            var runColor = modules[y * size]
            var runLen = 1
            for (x in 1 until size) {
                val c = modules[y * size + x]
                if (c == runColor) {
                    runLen++
                    score += if (runLen == 5) {
                        3
                    } else if (runLen > 5) {
                        1
                    } else {
                        0
                    }
                } else {
                    runColor = c
                    runLen = 1
                }
            }
        }
        for (x in 0 until size) {
            var runColor = modules[x]
            var runLen = 1
            for (y in 1 until size) {
                val c = modules[y * size + x]
                if (c == runColor) {
                    runLen++
                    score += if (runLen == 5) {
                        3
                    } else if (runLen > 5) {
                        1
                    } else {
                        0
                    }
                } else {
                    runColor = c
                    runLen = 1
                }
            }
        }
        // N2: 2x2 solid blocks
        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val c = modules[y * size + x]
                if (c == modules[y * size + x + 1] &&
                    c == modules[(y + 1) * size + x] &&
                    c == modules[(y + 1) * size + x + 1]
                ) {
                    score += 3
                }
            }
        }
        // N3: finder-like 1:1:3:1:1 patterns
        for (y in 0 until size) {
            var bits = 0
            for (x in 0 until size) {
                bits = ((bits shl 1) or if (modules[y * size + x]) 1 else 0) and 0x7FF
                if (x >= 10 && (bits == 0b10111010000 || bits == 0b00001011101)) score += 40
            }
        }
        for (x in 0 until size) {
            var bits = 0
            for (y in 0 until size) {
                bits = ((bits shl 1) or if (modules[y * size + x]) 1 else 0) and 0x7FF
                if (y >= 10 && (bits == 0b10111010000 || bits == 0b00001011101)) score += 40
            }
        }
        // N4: dark module balance
        val darkCount = modules.count { it }
        val total = size * size
        val k = kotlin.math.abs((darkCount * 20 - total * 10) / total)
        score += k * 10
        return score
    }
}
