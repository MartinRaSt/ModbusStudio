// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/protocol/ValueConverter.kt
package cz.radvansky.modbusstudio.protocol

import cz.radvansky.modbusstudio.model.ValueType
import cz.radvansky.modbusstudio.model.WordOrder
import java.nio.ByteBuffer
import java.nio.ByteOrder

object ValueConverter {

    fun decode(bytes: ByteArray, type: ValueType, order: WordOrder = WordOrder.ABCD): String = when (type) {
        ValueType.HEX -> bytes.toHex()
        ValueType.ASCII -> String(bytes, Charsets.US_ASCII).map { if (it.code in 32..126) it else '.' }.joinToString("")
        ValueType.UINT16 -> readU16(bytes, 0).toString()
        ValueType.INT16 -> readU16(bytes, 0).toShort().toString()
        ValueType.UINT32 -> (reorder(bytes, 4, order).int.toLong() and 0xFFFF_FFFFL).toString()
        ValueType.INT32 -> reorder(bytes, 4, order).int.toString()
        ValueType.FLOAT32 -> reorder(bytes, 4, order).float.toString()
        ValueType.FLOAT64 -> reorder(bytes, 8, order).double.toString()
    }

    fun encodeRegisters(rawText: String, type: ValueType, order: WordOrder = WordOrder.ABCD): List<Int> = when (type) {
        ValueType.UINT16 -> listOf(rawText.trim().toInt().also { require(it in 0..0xFFFF) { "Value out of range" } })
        ValueType.INT16 -> listOf(rawText.trim().toShort().toInt() and 0xFFFF)
        ValueType.UINT32, ValueType.INT32 -> {
            val v = rawText.trim().toLong()
            val range = if (type == ValueType.UINT32) 0..0xFFFF_FFFFL else Int.MIN_VALUE.toLong()..Int.MAX_VALUE
            require(v in range) { "Value out of range" }
            val b = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v.toInt()).array()
            splitWords(applyWordOrder(b, order))
        }
        ValueType.FLOAT32 -> {
            val b = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putFloat(decimal(rawText).toFloat().also { require(it.isFinite()) { "Value out of range" } }).array()
            splitWords(applyWordOrder(b, order))
        }
        ValueType.FLOAT64 -> {
            val b = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putDouble(decimal(rawText).also { require(it.isFinite()) { "Value out of range" } }).array()
            splitWords(applyWordOrder(b, order))
        }
        ValueType.ASCII -> {
            require(rawText.all { it.code < 128 }) { "Not an ASCII text" }
            val bytes = rawText.toByteArray(Charsets.US_ASCII)
            val padded = if (bytes.size % 2 == 0) bytes else bytes + 0x00
            (0 until padded.size step 2).map { readU16(padded, it) }
        }
        ValueType.HEX -> error("Use RAW_HEX for direct HEX frames")
    }

    /** Every whole value in [bytes]; HEX and ASCII are one text. */
    fun decodeAll(bytes: ByteArray, type: ValueType, order: WordOrder): List<String> =
        if (type.byteSize == 1) listOf(decode(bytes, type, order))
        else bytes.toList().chunked(type.byteSize).filter { it.size == type.byteSize }.map { decode(it.toByteArray(), type, order) }

    /** Accepts a decimal comma. */
    private fun decimal(text: String): Double = text.trim().replace(',', '.').toDouble()

    fun evalExpression(expr: String, x: Double): Double {
        require(x.isFinite()) { "The value read is not a number" }
        val cleaned = expr.trim()
        if (cleaned.isEmpty() || cleaned == "x") return x
        val tokens = tokenize(cleaned.replace("x", "(${x})"))
        return ExprParser(tokens).parseAll()
    }

    private fun readU16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    private fun splitWords(bytes: ByteArray): List<Int> =
        (0 until bytes.size step 2).map { readU16(bytes, it) }

    private fun reorder(bytes: ByteArray, size: Int, order: WordOrder): ByteBuffer {
        require(bytes.size >= size) { "Need $size bytes" }
        return ByteBuffer.wrap(applyWordOrder(bytes.copyOf(size), order))
    }

    /** CDAB and DCBA reverse the registers, BADC and DCBA the bytes inside them. The same call converts back. */
    private fun applyWordOrder(b: ByteArray, order: WordOrder): ByteArray {
        val words = b.toList().chunked(2)
        val ordered = if (order == WordOrder.CDAB || order == WordOrder.DCBA) words.reversed() else words
        return ordered.flatMap { if (order == WordOrder.BADC || order == WordOrder.DCBA) it.reversed() else it }.toByteArray()
    }

    private fun tokenize(s: String): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c.isWhitespace() -> i++
                c.isDigit() || c == '.' -> {
                    val start = i
                    while (i < s.length && (s[i].isDigit() || s[i] == '.' || s[i] in "eE" || (s[i] in "+-" && s[i - 1] in "eE"))) i++
                    out += s.substring(start, i)
                }
                c in "+-*/()" -> { out += c.toString(); i++ }
                else -> error("Invalid token '$c' in expression")
            }
        }
        return out
    }

    private class ExprParser(private val tokens: List<String>) {
        private var pos = 0
        fun parseAll(): Double = parseExpr().also { require(pos == tokens.size) { "Unexpected '${tokens[pos]}' in expression" } }

        fun parseExpr(): Double {
            var v = parseTerm()
            while (pos < tokens.size && tokens[pos] in listOf("+", "-")) {
                val op = tokens[pos++]
                val r = parseTerm()
                v = if (op == "+") v + r else v - r
            }
            return v
        }
        private fun parseTerm(): Double {
            var v = parseFactor()
            while (pos < tokens.size && tokens[pos] in listOf("*", "/")) {
                val op = tokens[pos++]
                val r = parseFactor()
                v = if (op == "*") v * r else v / r
            }
            return v
        }
        private fun parseFactor(): Double {
            if (pos < tokens.size && tokens[pos] == "-") { pos++; return -parseFactor() }
            if (pos < tokens.size && tokens[pos] == "+") { pos++; return parseFactor() }
            val t = tokens[pos++]
            return if (t == "(") {
                val v = parseExpr()
                require(tokens.getOrNull(pos) == ")") { "Missing )" }
                pos++
                v
            } else t.toDouble()
        }
    }
}