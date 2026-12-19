package com.dailyworks.apnalaundry.ui.screens.bill

import kotlin.math.abs

/**
 * A small QR encoder for the bill's UPI pay QR (the Android app uses zxing's
 * QRCodeWriter, which isn't on iOS): byte mode, error correction M, the smallest
 * version that fits, and the mask zxing would pick (its MaskUtil penalty rules).
 * [encode] returns rows of modules (true = dark) with a [margin]-module quiet zone.
 */
internal object QrEncoder {
    // Error correction level M, indexed by version (1..40).
    private val ECC_PER_BLOCK = intArrayOf(
        -1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28,
        28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28,
    )
    private val NUM_BLOCKS = intArrayOf(
        -1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29,
        31, 33, 35, 37, 38, 40, 43, 45, 47, 49,
    )
    private const val ECL_M_FORMAT_BITS = 0

    fun encode(text: String, margin: Int = 4): Array<BooleanArray> {
        val data = text.encodeToByteArray()
        var version = 1
        while (true) {
            require(version <= 40) { "Data too long for a QR code" }
            val cap = numDataCodewords(version) * 8
            val needed = 4 + (if (version <= 9) 8 else 16) + data.size * 8
            if (needed <= cap) break
            version++
        }
        // Bit stream: mode (byte), count, data, terminator, padding.
        val bits = ArrayList<Boolean>()
        fun append(value: Int, len: Int) { for (i in len - 1 downTo 0) bits.add((value ushr i) and 1 != 0) }
        append(4, 4)
        append(data.size, if (version <= 9) 8 else 16)
        data.forEach { append(it.toInt() and 0xFF, 8) }
        val capBits = numDataCodewords(version) * 8
        append(0, minOf(4, capBits - bits.size))
        append(0, (8 - bits.size % 8) % 8)
        var pad = 0xEC
        while (bits.size < capBits) { append(pad, 8); pad = pad xor 0xEC xor 0x11 }
        val codewords = IntArray(bits.size / 8) { i -> (0 until 8).fold(0) { acc, j -> (acc shl 1) or (if (bits[i * 8 + j]) 1 else 0) } }

        val all = addEccAndInterleave(codewords, version)
        val q = Matrix(version)
        q.drawFunctionPatterns()
        q.drawCodewords(all)
        // The mask with the lowest penalty (zxing's rules), ties to the lower mask.
        var best = 0
        var bestPenalty = Int.MAX_VALUE
        for (mask in 0 until 8) {
            q.applyMask(mask)
            q.drawFormatBits(mask)
            val pen = q.penalty()
            if (pen < bestPenalty) { bestPenalty = pen; best = mask }
            q.applyMask(mask) // undo (XOR)
        }
        q.applyMask(best)
        q.drawFormatBits(best)

        val n = q.size + margin * 2
        return Array(n) { y -> BooleanArray(n) { x -> val mx = x - margin; val my = y - margin; mx in 0 until q.size && my in 0 until q.size && q.modules[my][mx] } }
    }

    private fun numRawDataModules(ver: Int): Int {
        var result = (16 * ver + 128) * ver + 64
        if (ver >= 2) {
            val numAlign = ver / 7 + 2
            result -= (25 * numAlign - 10) * numAlign - 55
            if (ver >= 7) result -= 36
        }
        return result
    }

    private fun numDataCodewords(ver: Int): Int = numRawDataModules(ver) / 8 - ECC_PER_BLOCK[ver] * NUM_BLOCKS[ver]

    private fun addEccAndInterleave(data: IntArray, ver: Int): IntArray {
        val numBlocks = NUM_BLOCKS[ver]
        val blockEccLen = ECC_PER_BLOCK[ver]
        val rawCodewords = numRawDataModules(ver) / 8
        val numShortBlocks = numBlocks - rawCodewords % numBlocks
        val shortBlockLen = rawCodewords / numBlocks
        val divisor = rsDivisor(blockEccLen)
        val blocks = ArrayList<IntArray>()
        var k = 0
        for (i in 0 until numBlocks) {
            val datLen = shortBlockLen - blockEccLen + (if (i < numShortBlocks) 0 else 1)
            val dat = data.copyOfRange(k, k + datLen)
            k += datLen
            val ecc = rsRemainder(dat, divisor)
            val block = IntArray(shortBlockLen + 1)
            dat.copyInto(block, 0)
            ecc.copyInto(block, block.size - blockEccLen)
            blocks.add(block)
        }
        val result = ArrayList<Int>(rawCodewords)
        for (i in 0 until shortBlockLen + 1) {
            for (j in blocks.indices) {
                // Skip the padding byte in short blocks.
                if (i != shortBlockLen - blockEccLen || j >= numShortBlocks) result.add(blocks[j][i])
            }
        }
        return result.toIntArray()
    }

    private fun gfMul(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            z = z xor (((y ushr i) and 1) * x)
        }
        return z and 0xFF
    }

    private fun rsDivisor(degree: Int): IntArray {
        val result = IntArray(degree)
        result[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in 0 until degree) {
                result[j] = gfMul(result[j], root)
                if (j + 1 < degree) result[j] = result[j] xor result[j + 1]
            }
            root = gfMul(root, 0x02)
        }
        return result
    }

    private fun rsRemainder(data: IntArray, divisor: IntArray): IntArray {
        val result = IntArray(divisor.size)
        for (b in data) {
            val factor = b xor result[0]
            for (i in 0 until result.size - 1) result[i] = result[i + 1]
            result[result.size - 1] = 0
            for (i in result.indices) result[i] = result[i] xor gfMul(divisor[i], factor)
        }
        return result
    }

    private class Matrix(val version: Int) {
        val size = version * 4 + 17
        val modules = Array(size) { BooleanArray(size) }
        val isFunction = Array(size) { BooleanArray(size) }

        private fun setFunc(x: Int, y: Int, dark: Boolean) {
            modules[y][x] = dark
            isFunction[y][x] = true
        }

        fun drawFunctionPatterns() {
            for (i in 0 until size) {
                setFunc(6, i, i % 2 == 0)
                setFunc(i, 6, i % 2 == 0)
            }
            finder(3, 3); finder(size - 4, 3); finder(3, size - 4)
            val pos = alignmentPositions()
            val n = pos.size
            for (i in 0 until n) for (j in 0 until n) {
                if (!(i == 0 && j == 0 || i == 0 && j == n - 1 || i == n - 1 && j == 0)) alignment(pos[i], pos[j])
            }
            drawFormatBits(0)
            drawVersion()
        }

        private fun finder(x: Int, y: Int) {
            for (dy in -4..4) for (dx in -4..4) {
                val dist = maxOf(abs(dx), abs(dy))
                val xx = x + dx
                val yy = y + dy
                if (xx in 0 until size && yy in 0 until size) setFunc(xx, yy, dist != 2 && dist != 4)
            }
        }

        private fun alignment(x: Int, y: Int) {
            for (dy in -2..2) for (dx in -2..2) setFunc(x + dx, y + dy, maxOf(abs(dx), abs(dy)) != 1)
        }

        private fun alignmentPositions(): IntArray {
            if (version == 1) return IntArray(0)
            val numAlign = version / 7 + 2
            val step = (version * 8 + numAlign * 3 + 5) / (numAlign * 4 - 4) * 2
            val result = IntArray(numAlign)
            result[0] = 6
            var pos = size - 7
            for (i in numAlign - 1 downTo 1) { result[i] = pos; pos -= step }
            return result
        }

        fun drawFormatBits(mask: Int) {
            val data = (ECL_M_FORMAT_BITS shl 3) or mask
            var rem = data
            repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
            val bits = ((data shl 10) or rem) xor 0x5412
            fun bit(i: Int) = (bits ushr i) and 1 != 0
            for (i in 0..5) setFunc(8, i, bit(i))
            setFunc(8, 7, bit(6))
            setFunc(8, 8, bit(7))
            setFunc(7, 8, bit(8))
            for (i in 9 until 15) setFunc(14 - i, 8, bit(i))
            for (i in 0 until 8) setFunc(size - 1 - i, 8, bit(i))
            for (i in 8 until 15) setFunc(8, size - 15 + i, bit(i))
            setFunc(8, size - 8, true)
        }

        private fun drawVersion() {
            if (version < 7) return
            var rem = version
            repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
            val bits = (version shl 12) or rem
            for (i in 0 until 18) {
                val b = (bits ushr i) and 1 != 0
                val a = size - 11 + i % 3
                val c = i / 3
                setFunc(a, c, b)
                setFunc(c, a, b)
            }
        }

        fun drawCodewords(data: IntArray) {
            var i = 0
            var right = size - 1
            while (right >= 1) {
                if (right == 6) right = 5
                for (vert in 0 until size) {
                    for (j in 0 until 2) {
                        val x = right - j
                        val upward = ((right + 1) and 2) == 0
                        val y = if (upward) size - 1 - vert else vert
                        if (!isFunction[y][x] && i < data.size * 8) {
                            modules[y][x] = (data[i ushr 3] ushr (7 - (i and 7))) and 1 != 0
                            i++
                        }
                    }
                }
                right -= 2
            }
        }

        fun applyMask(mask: Int) {
            for (y in 0 until size) for (x in 0 until size) {
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> x * y % 2 + x * y % 3 == 0
                    6 -> (x * y % 2 + x * y % 3) % 2 == 0
                    else -> ((x + y) % 2 + x * y % 3) % 2 == 0
                }
                if (invert && !isFunction[y][x]) modules[y][x] = !modules[y][x]
            }
        }

        /** zxing MaskUtil: rules 1–4. */
        fun penalty(): Int {
            val m = modules
            var p = 0
            // Rule 1: runs of 5+ same-coloured modules, rows and columns.
            for (horizontal in listOf(true, false)) {
                for (i in 0 until size) {
                    var run = 0
                    var prev: Boolean? = null
                    for (j in 0 until size) {
                        val bit = if (horizontal) m[i][j] else m[j][i]
                        if (bit == prev) run++ else {
                            if (run >= 5) p += 3 + (run - 5)
                            run = 1; prev = bit
                        }
                    }
                    if (run >= 5) p += 3 + (run - 5)
                }
            }
            // Rule 2: 2×2 blocks of one colour.
            for (y in 0 until size - 1) for (x in 0 until size - 1) {
                val v = m[y][x]
                if (v == m[y][x + 1] && v == m[y + 1][x] && v == m[y + 1][x + 1]) p += 3
            }
            // Rule 3: 1:1:3:1:1 finder-like patterns with 4 light modules on a side.
            fun light(get: (Int) -> Boolean, from: Int, to: Int): Boolean {
                for (k in maxOf(from, 0) until minOf(to, size)) if (get(k)) return false
                return true
            }
            var n3 = 0
            for (y in 0 until size) for (x in 0 until size) {
                val row = { k: Int -> m[y][k] }
                if (x + 6 < size && m[y][x] && !m[y][x + 1] && m[y][x + 2] && m[y][x + 3] && m[y][x + 4] && !m[y][x + 5] && m[y][x + 6] &&
                    (light(row, x - 4, x) || light(row, x + 7, x + 11))
                ) n3++
                val col = { k: Int -> m[k][x] }
                if (y + 6 < size && m[y][x] && !m[y + 1][x] && m[y + 2][x] && m[y + 3][x] && m[y + 4][x] && !m[y + 5][x] && m[y + 6][x] &&
                    (light(col, y - 4, y) || light(col, y + 7, y + 11))
                ) n3++
            }
            p += n3 * 40
            // Rule 4: how far the dark share is from 50%.
            var dark = 0
            for (y in 0 until size) for (x in 0 until size) if (m[y][x]) dark++
            val total = size * size
            p += abs(dark * 2 - total) * 10 / total * 10
            return p
        }
    }
}
