// File: ModbusStudio/app/src/test/java/cz/radvansky/modbusstudio/protocol/CommandTest.kt
package cz.radvansky.modbusstudio.protocol

import cz.radvansky.modbusstudio.model.ValueType
import cz.radvansky.modbusstudio.model.WordOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CommandTest {
    private fun CommandForm.range() = build(1, WordOrder.ABCD).range!!
    private fun CommandForm.hex() = build(1, WordOrder.ABCD).frame.let { it.copyOf(it.size - 2).toHex() }
    private fun expect(error: InputError, block: () -> Unit) =
        assertEquals(error, assertThrows(InputException::class.java) { block() }.error)

    @Test
    fun hexIsAcceptedInCommonNotations() {
        for (text in listOf("01 03 00 0A", "0103000a", "0x01,0x03,0x00,0x0A", "1 3 0 A", "01-03:00;0A\n"))
            assertEquals(text, "01 03 00 0A", parseHex(text).toHex())
        expect(InputError.BAD_HEX) { parseHex("01 0G") }
        expect(InputError.BAD_HEX) { parseHex("01 030") }
        expect(InputError.EMPTY) { parseHex("  ") }
    }

    @Test
    fun crcIsAddedKeptOrRefused() {
        assertEquals(CrcState.ADDED, prepareRaw("01 03 00 00 00 0A", false).crc)
        assertEquals("01 03 00 00 00 0A C5 CD", prepareRaw("01 03 00 00 00 0A", false).frame.toHex())
        val complete = prepareRaw("01 03 00 00 00 0A C5 CD", false)
        assertEquals(CrcState.PRESENT, complete.crc)
        assertEquals(8, complete.frame.size)
        expect(InputError.CRC_MISMATCH) { prepareRaw("01 03 00 00 00 0A C5 CC", false) }
        assertEquals("01 03 00 00 00 0A C5 CC", prepareRaw("01 03 00 00 00 0A C5 CC", true).frame.toHex())
    }

    @Test
    fun unitsAreConvertedToRegisters() {
        val form = CommandForm(address = "100")
        assertEquals(ReadRange(100, 3, 5), form.copy(count = "5", unit = CountUnit.BYTES).range())
        assertEquals(102, form.copy(count = "5", unit = CountUnit.BYTES).range().lastAddress)
        assertEquals(ReadRange(100, 5, 10), form.copy(count = "5", unit = CountUnit.WORDS).range())
        assertEquals(ReadRange(100, 4, 8), form.copy(count = "2", unit = CountUnit.VALUES, type = ValueType.FLOAT32).range())
        assertEquals(ReadRange(100, 10, 2), form.copy(function = 1, count = "10").range())
    }

    @Test
    fun rangesOutsideTheLimitsAreRefused() {
        expect(InputError.TOO_MANY) { CommandForm(count = "126").range() }
        expect(InputError.TOO_MANY) { CommandForm(function = 1, count = "2001").range() }
        expect(InputError.PAST_END) { CommandForm(address = "65535", count = "2").range() }
        assertEquals(65535, CommandForm(address = "65535", count = "1").range().lastAddress)
        expect(InputError.BAD_COUNT) { CommandForm(count = "0").range() }
        expect(InputError.BAD_ADDRESS) { CommandForm(address = "65536").range() }
    }

    @Test
    fun addressesAreReadInAllNotations() {
        assertEquals(4000, CommandForm(address = "0x0FA0").range().address)
        fun doc(function: Int, address: String) = CommandForm(function = function, address = address, documentationAddress = true).range().address
        assertEquals(0, doc(3, "40001"))
        assertEquals(0, doc(3, "1"))
        assertEquals(65535, doc(3, "465536"))
        assertEquals(99, doc(4, "30100"))
        assertEquals(0, doc(2, "10001"))
        assertEquals(0, doc(1, "00001"))
        expect(InputError.BAD_NOTATION) { doc(3, "30001") }
        expect(InputError.BAD_NOTATION) { doc(3, "0") }
    }

    @Test
    fun writesAreBuiltAndValuesNeverTruncated() {
        assertEquals("01 06 00 0A FF FE", CommandForm(6, "10", type = ValueType.INT16, value = "-2").hex())
        assertEquals("01 10 00 0A 00 02 04 41 48 00 00", CommandForm(16, "10", type = ValueType.FLOAT32, value = "12,5").hex())
        assertEquals("01 0F 00 00 00 03 01 05", CommandForm(15, "0", value = "1 0 1").hex())
        expect(InputError.BAD_VALUE) { CommandForm(6, "10", value = "70000").hex() }
        expect(InputError.BAD_VALUE) { CommandForm(6, "10", type = ValueType.FLOAT32, value = "1").hex() }
        expect(InputError.BAD_VALUE) { CommandForm(16, "10", type = ValueType.UINT32, value = "-1").hex() }
        expect(InputError.BAD_VALUE) { CommandForm(6, "10", value = "").hex() }
        assertEquals("01 10 00 01 00 01 02 12 34", CommandForm(16, "1", type = ValueType.HEX, value = "12 34").hex())
        expect(InputError.ODD_BYTES) { CommandForm(16, "1", type = ValueType.HEX, value = "12").hex() }
        expect(InputError.BAD_COUNT) { CommandForm(count = "1", type = ValueType.FLOAT32).range() }
    }

    @Test
    fun severalValuesAreDecodedAndIncompleteOneIsLeftOut() {
        val bytes = parseHex("00 01 FF FF 05")
        assertEquals(listOf("1", "-1"), ValueConverter.decodeAll(bytes, ValueType.INT16, WordOrder.ABCD))
        assertEquals(listOf("00 01 FF FF 05"), ValueConverter.decodeAll(bytes, ValueType.HEX, WordOrder.ABCD))
    }
}
