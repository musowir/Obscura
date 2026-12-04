package com.obscura.gallery.util

import android.graphics.Bitmap
import android.graphics.Color

/**
 * Dependency-free ISO/IEC 18004 QR Code encoder (Version 5, Error Correction Level M, 37x37 modules).
 * Used to render offline recovery keys as printable / scannable QR codes without external libraries
 * or network permissions.
 */
object QrCodeGenerator {

    private const val VERSION = 5
    private const val MODULE_COUNT = 17 + 4 * VERSION // 37
    private const val DATA_CODEWORDS = 86 // 2 blocks * 43
    private const val EC_CODEWORDS_PER_BLOCK = 24 // 2 blocks * 24 = 48 (total 134)
    private const val BLOCK_DATA_BYTES = 43
    private const val ALPHANUMERIC_CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"

    /**
     * Encodes [text] into a boolean matrix (`[row][col]`, `true` = dark module) of size 37x37.
     * Supports up to 122 QR alphanumeric characters or 84 UTF-8 bytes.
     */
    fun encodeMatrix(text: String): Array<BooleanArray> {
        val codewords = buildDataCodewords(text)
        val interleaved = interleaveBlocksAndEcc(codewords)

        var bestMask = 0
        var bestScore = Int.MAX_VALUE
        var bestMatrix: Array<BooleanArray>? = null

        for (mask in 0..7) {
            val isFunction = Array(MODULE_COUNT) { BooleanArray(MODULE_COUNT) }
            val matrix = Array(MODULE_COUNT) { BooleanArray(MODULE_COUNT) }
            placeFunctionPatterns(matrix, isFunction)
            placeDataAndMask(matrix, isFunction, interleaved, mask)
            writeFormatBits(matrix, mask)
            val score = computePenaltyScore(matrix)
            if (score < bestScore) {
                bestScore = score
                bestMask = mask
                bestMatrix = matrix
            }
        }
        return bestMatrix ?: Array(MODULE_COUNT) { BooleanArray(MODULE_COUNT) }
            .also {
                val fn = Array(MODULE_COUNT) { BooleanArray(MODULE_COUNT) }
                placeFunctionPatterns(it, fn)
                placeDataAndMask(it, fn, interleaved, bestMask)
                writeFormatBits(it, bestMask)
            }
    }

    /**
     * Renders [text] as a crisp black-on-white ARGB_8888 [Bitmap] with [quietZoneModules] white border.
     */
    fun generateBitmap(
        text: String,
        pixelsPerModule: Int = 12,
        quietZoneModules: Int = 4
    ): Bitmap {
        val matrix = encodeMatrix(text)
        val totalModules = MODULE_COUNT + quietZoneModules * 2
        val dim = totalModules * pixelsPerModule
        val pixels = IntArray(dim * dim) { Color.WHITE }

        for (r in 0 until MODULE_COUNT) {
            for (c in 0 until MODULE_COUNT) {
                if (!matrix[r][c]) continue
                val startY = (r + quietZoneModules) * pixelsPerModule
                val startX = (c + quietZoneModules) * pixelsPerModule
                for (dy in 0 until pixelsPerModule) {
                    val rowOffset = (startY + dy) * dim + startX
                    for (dx in 0 until pixelsPerModule) {
                        pixels[rowOffset + dx] = Color.BLACK
                    }
                }
            }
        }

        return Bitmap.createBitmap(pixels, dim, dim, Bitmap.Config.ARGB_8888)
    }

    private fun buildDataCodewords(text: String): ByteArray {
        val bits = BitBuffer()
        val useAlpha = text.isNotEmpty() && text.all { ALPHANUMERIC_CHARS.indexOf(it) >= 0 } && text.length <= 122

        if (useAlpha) {
            bits.appendBits(0b0010, 4) // Alphanumeric mode
            bits.appendBits(text.length, 9) // Version 1-9 char count
            var i = 0
            while (i + 1 < text.length) {
                val c1 = ALPHANUMERIC_CHARS.indexOf(text[i])
                val c2 = ALPHANUMERIC_CHARS.indexOf(text[i + 1])
                bits.appendBits(c1 * 45 + c2, 11)
                i += 2
            }
            if (i < text.length) {
                bits.appendBits(ALPHANUMERIC_CHARS.indexOf(text[i]), 6)
            }
        } else {
            val bytes = text.toByteArray(Charsets.UTF_8)
            require(bytes.size <= 84) { "Input too long for QR Version 5-M (${bytes.size} bytes)" }
            bits.appendBits(0b0100, 4) // Byte mode
            bits.appendBits(bytes.size, 8)
            for (b in bytes) {
                bits.appendBits(b.toInt() and 0xFF, 8)
            }
        }

        val capacityBits = DATA_CODEWORDS * 8
        require(bits.bitLength <= capacityBits) { "Encoded QR payload exceeds capacity" }

        val terminatorBits = minOf(4, capacityBits - bits.bitLength)
        bits.appendBits(0, terminatorBits)
        while (bits.bitLength % 8 != 0) {
            bits.appendBit(0)
        }

        val out = ByteArray(DATA_CODEWORDS)
        val raw = bits.toByteArray()
        raw.copyInto(out)
        var idx = raw.size
        var padByte = 0xEC
        while (idx < DATA_CODEWORDS) {
            out[idx++] = padByte.toByte()
            padByte = if (padByte == 0xEC) 0x11 else 0xEC
        }
        return out
    }

    private fun interleaveBlocksAndEcc(data: ByteArray): ByteArray {
        val block0 = data.copyOfRange(0, BLOCK_DATA_BYTES)
        val block1 = data.copyOfRange(BLOCK_DATA_BYTES, DATA_CODEWORDS)
        val divisor = rsGeneratorPoly(EC_CODEWORDS_PER_BLOCK)
        val ecc0 = rsComputeRemainder(block0, divisor)
        val ecc1 = rsComputeRemainder(block1, divisor)

        val result = ByteArray(DATA_CODEWORDS + EC_CODEWORDS_PER_BLOCK * 2)
        var outIdx = 0
        for (i in 0 until BLOCK_DATA_BYTES) {
            result[outIdx++] = block0[i]
            result[outIdx++] = block1[i]
        }
        for (i in 0 until EC_CODEWORDS_PER_BLOCK) {
            result[outIdx++] = ecc0[i]
            result[outIdx++] = ecc1[i]
        }
        return result
    }

    private fun placeFunctionPatterns(matrix: Array<BooleanArray>, isFunction: Array<BooleanArray>) {
        // Finder patterns + 1-module white separator
        drawFinder(matrix, isFunction, 0, 0)
        drawFinder(matrix, isFunction, 0, MODULE_COUNT - 7)
        drawFinder(matrix, isFunction, MODULE_COUNT - 7, 0)

        // Single alignment pattern at (30, 30) for Version 5
        drawAlignment(matrix, isFunction, 30, 30)

        // Timing patterns
        for (i in 8 until MODULE_COUNT - 8) {
            val dark = (i % 2 == 0)
            setFn(matrix, isFunction, 6, i, dark)
            setFn(matrix, isFunction, i, 6, dark)
        }

        // Fixed dark module at (4*5 + 9 = 29, 8)
        setFn(matrix, isFunction, MODULE_COUNT - 8, 8, true)

        // Reserve format info cells (values filled later per mask)
        for (i in 0..8) {
            if (i != 6) {
                setFn(matrix, isFunction, 8, i, false)
                setFn(matrix, isFunction, i, 8, false)
            }
        }
        for (i in 0 until 7) {
            setFn(matrix, isFunction, MODULE_COUNT - 1 - i, 8, false)
        }
        for (i in 0 until 8) {
            setFn(matrix, isFunction, 8, MODULE_COUNT - 8 + i, false)
        }
    }

    private fun drawFinder(
        matrix: Array<BooleanArray>,
        isFunction: Array<BooleanArray>,
        top: Int,
        left: Int
    ) {
        for (dy in -1..7) {
            for (dx in -1..7) {
                val r = top + dy
                val c = left + dx
                if (r !in 0 until MODULE_COUNT || c !in 0 until MODULE_COUNT) continue
                val dark = dy in 0..6 && dx in 0..6 &&
                    (dy == 0 || dy == 6 || dx == 0 || dx == 6 || (dy in 2..4 && dx in 2..4))
                setFn(matrix, isFunction, r, c, dark)
            }
        }
    }

    private fun drawAlignment(
        matrix: Array<BooleanArray>,
        isFunction: Array<BooleanArray>,
        centerRow: Int,
        centerCol: Int
    ) {
        for (dy in -2..2) {
            for (dx in -2..2) {
                val dark = kotlin.math.abs(dy) == 2 || kotlin.math.abs(dx) == 2 || (dy == 0 && dx == 0)
                setFn(matrix, isFunction, centerRow + dy, centerCol + dx, dark)
            }
        }
    }

    private fun setFn(
        matrix: Array<BooleanArray>,
        isFunction: Array<BooleanArray>,
        r: Int,
        c: Int,
        dark: Boolean
    ) {
        matrix[r][c] = dark
        isFunction[r][c] = true
    }

    private fun placeDataAndMask(
        matrix: Array<BooleanArray>,
        isFunction: Array<BooleanArray>,
        codewords: ByteArray,
        mask: Int
    ) {
        var bitIndex = 0
        val totalDataBits = codewords.size * 8
        var col = MODULE_COUNT - 1
        var upward = true

        while (col >= 1) {
            if (col == 6) col--
            for (step in 0 until MODULE_COUNT) {
                val row = if (upward) (MODULE_COUNT - 1 - step) else step
                for (dc in 0..1) {
                    val c = col - dc
                    if (isFunction[row][c]) continue
                    val dataBit = if (bitIndex < totalDataBits) {
                        ((codewords[bitIndex ushr 3].toInt() ushr (7 - (bitIndex and 7))) and 1) != 0
                    } else {
                        false
                    }
                    bitIndex++
                    val masked = dataBit xor isMaskDark(mask, row, c)
                    matrix[row][c] = masked
                }
            }
            upward = !upward
            col -= 2
        }
    }

    private fun isMaskDark(mask: Int, r: Int, c: Int): Boolean = when (mask) {
        0 -> (r + c) % 2 == 0
        1 -> r % 2 == 0
        2 -> c % 3 == 0
        3 -> (r + c) % 3 == 0
        4 -> (r / 2 + c / 3) % 2 == 0
        5 -> (r * c) % 2 + (r * c) % 3 == 0
        6 -> ((r * c) % 2 + (r * c) % 3) % 2 == 0
        else -> ((r + c) % 2 + (r * c) % 3) % 2 == 0
    }

    private fun writeFormatBits(matrix: Array<BooleanArray>, mask: Int) {
        // Error correction M = 00
        val data = mask and 0x07
        var rem = data shl 10
        for (bit in 14 downTo 10) {
            if ((rem ushr bit) and 1 != 0) {
                rem = rem xor (0x537 shl (bit - 10))
            }
        }
        val bits = ((data shl 10) or rem) xor 0x5412

        for (i in 0 until 15) {
            val dark = ((bits ushr (14 - i)) and 1) != 0
            // Around top-left finder
            when {
                i < 6 -> matrix[8][i] = dark
                i == 6 -> matrix[8][7] = dark
                i == 7 -> matrix[8][8] = dark
                i == 8 -> matrix[7][8] = dark
                else -> matrix[14 - i][8] = dark
            }
            // Split across bottom-left and top-right finders
            if (i < 7) {
                matrix[MODULE_COUNT - 1 - i][8] = dark
            } else {
                matrix[8][MODULE_COUNT - 15 + i] = dark
            }
        }
    }

    private fun computePenaltyScore(matrix: Array<BooleanArray>): Int {
        var score = 0
        // Rule 1: 5+ same-color consecutive modules in rows and columns
        for (r in 0 until MODULE_COUNT) {
            var runLen = 1
            for (c in 1 until MODULE_COUNT) {
                if (matrix[r][c] == matrix[r][c - 1]) {
                    runLen++
                } else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }
        for (c in 0 until MODULE_COUNT) {
            var runLen = 1
            for (r in 1 until MODULE_COUNT) {
                if (matrix[r][c] == matrix[r - 1][c]) {
                    runLen++
                } else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }
        // Rule 2: 2x2 blocks of same color
        for (r in 0 until MODULE_COUNT - 1) {
            for (c in 0 until MODULE_COUNT - 1) {
                val color = matrix[r][c]
                if (matrix[r][c + 1] == color && matrix[r + 1][c] == color && matrix[r + 1][c + 1] == color) {
                    score += 3
                }
            }
        }
        // Rule 4: balance of dark modules
        var darkCount = 0
        for (r in 0 until MODULE_COUNT) {
            for (c in 0 until MODULE_COUNT) {
                if (matrix[r][c]) darkCount++
            }
        }
        val total = MODULE_COUNT * MODULE_COUNT
        val k = kotlin.math.abs(darkCount * 20 - total * 10) / total
        score += k * 10
        return score
    }

    private fun rsGeneratorPoly(degree: Int): ByteArray {
        var poly = ByteArray(degree)
        poly[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in 0 until degree) {
                poly[j] = gfMul(poly[j].toInt() and 0xFF, root).toByte()
                if (j + 1 < degree) {
                    poly[j] = ((poly[j].toInt() and 0xFF) xor (poly[j + 1].toInt() and 0xFF)).toByte()
                }
            }
            root = gfMul(root, 0x02)
        }
        return poly
    }

    private fun rsComputeRemainder(data: ByteArray, divisor: ByteArray): ByteArray {
        val rem = ByteArray(divisor.size)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor (rem[0].toInt() and 0xFF)
            System.arraycopy(rem, 1, rem, 0, rem.size - 1)
            rem[rem.size - 1] = 0
            for (i in rem.indices) {
                rem[i] = ((rem[i].toInt() and 0xFF) xor gfMul(divisor[i].toInt() and 0xFF, factor)).toByte()
            }
        }
        return rem
    }

    private fun gfMul(x: Int, y: Int): Int {
        var res = 0
        var a = x
        var b = y
        for (i in 0 until 8) {
            if ((b and 1) != 0) res = res xor a
            val high = (a and 0x80) != 0
            a = (a shl 1) and 0xFF
            if (high) a = a xor 0x1D // 0x11D mod 256
            b = b ushr 1
        }
        return res
    }

    private class BitBuffer {
        private val bytes = mutableListOf<Byte>()
        var bitLength: Int = 0
            private set

        fun appendBit(bit: Int) {
            if (bitLength % 8 == 0) bytes.add(0)
            if ((bit and 1) != 0) {
                val idx = bitLength ushr 3
                bytes[idx] = (bytes[idx].toInt() or (1 shl (7 - (bitLength and 7)))).toByte()
            }
            bitLength++
        }

        fun appendBits(value: Int, numBits: Int) {
            for (i in numBits - 1 downTo 0) {
                appendBit((value ushr i) and 1)
            }
        }

        fun toByteArray(): ByteArray = bytes.toByteArray()
    }
}
