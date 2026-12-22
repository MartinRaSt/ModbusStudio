// File: ModbusStudio/app/src/test/java/cz/radvansky/modbusstudio/protocol/ProtocolTest.kt
package cz.radvansky.modbusstudio.protocol

import cz.radvansky.modbusstudio.model.ValueType
import cz.radvansky.modbusstudio.model.WordOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    @Test
    fun readHoldingFrameMatchesKnownCrc() {
        assertEquals("01 03 00 00 00 0A C5 CD", ModbusCodec.buildFc03Holding(1, 0, 10).toHex())
    }

    @Test
    fun writeCoilUsesFf00ForOnAnd0000ForOff() {
        val on = ModbusCodec.buildFc05WriteCoil(1, 172, true)
        assertEquals("01 05 00 AC FF 00", on.copyOf(6).toHex())
        assertTrue(ModbusCodec.verifyCrc(on))
        assertEquals("01 05 00 AC 00 00", ModbusCodec.buildFc05WriteCoil(1, 172, false).copyOf(6).toHex())
    }

    @Test
    fun corruptedAndExceptionResponsesAreRejected() {
        val bad = ModbusCodec.buildFc03Holding(1, 0, 10).also { it[2] = 1 }
        assertFalse(ModbusCodec.verifyCrc(bad))
        val exception = ModbusCodec.withCrc(byteArrayOf(1, 0x83.toByte(), 2))
        assertThrows(IllegalStateException::class.java) { ModbusCodec.extractPayload(exception) }
    }

    @Test
    fun float32RoundTripsInEveryWordOrder() {
        for (order in WordOrder.entries) {
            val regs = ValueConverter.encodeRegisters("12.5", ValueType.FLOAT32, order)
            val bytes = regs.flatMap { listOf((it ushr 8).toByte(), it.toByte()) }.toByteArray()
            assertEquals("12.5", ValueConverter.decode(bytes, ValueType.FLOAT32, order))
        }
    }

    @Test
    fun wordOrderAppliesToFloat64() {
        assertEquals("1.0", ValueConverter.decode(parseHex("00 00 00 00 00 00 3F F0"), ValueType.FLOAT64, WordOrder.CDAB))
        assertEquals(listOf(0, 0, 0, 0xF03F), ValueConverter.encodeRegisters("1", ValueType.FLOAT64, WordOrder.DCBA))
        assertEquals("1", ValueConverter.decode(parseHex("00 01 00 00"), ValueType.UINT32, WordOrder.CDAB))
    }

    @Test
    fun expressionHandlesNegativeInputAndPrecedence() {
        assertEquals(-2.5, ValueConverter.evalExpression("x / 100", -250.0), 1e-9)
        assertEquals(2e-5, ValueConverter.evalExpression("x * 2", 1e-5), 1e-12)
        assertThrows(IllegalArgumentException::class.java) { ValueConverter.evalExpression("x * 2", Double.NaN) }
        assertEquals(7.0, ValueConverter.evalExpression("1 + x * 2", 3.0), 1e-9)
    }
}
