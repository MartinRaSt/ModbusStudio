// File: ModbusStudio/app/src/test/java/cz/radvansky/modbusstudio/macro/MacroTest.kt
package cz.radvansky.modbusstudio.macro

import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.model.ValueType
import cz.radvansky.modbusstudio.protocol.*
import cz.radvansky.modbusstudio.session.CommEvent
import cz.radvansky.modbusstudio.session.Direction
import cz.radvansky.modbusstudio.session.ModbusSession
import cz.radvansky.modbusstudio.transport.ModbusTransport
import cz.radvansky.modbusstudio.transport.SimulatedTransport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroTest {
    private val device = DeviceProfile("d", 7, "Test", retries = 0)
    private val events = mutableListOf<CommEvent>()
    private val session = ModbusSession { events += it }.apply { transport = SimulatedTransport() }
    private val sent get() = events.filter { it.direction == Direction.TX }.map { it.bytes.copyOf(it.bytes.size - 2).toHex() }

    private fun run(script: String, repeat: Int = 1, intervalMs: Long = 0): List<Cycle> = runBlocking {
        mutableListOf<Cycle>().also { cycles -> MacroRunner(session).run(parseScript(script), device, repeat, intervalMs) { cycles += it } }
    }

    private fun expect(line: Int, error: InputError, script: String) {
        val e = assertThrows(script, ScriptException::class.java) { parseScript(script) }
        assertEquals(script, line to error, e.line to e.error)
    }

    @Test
    fun deviceAddressIsTakenFromTheDeviceUnlessGiven() {
        run("READ_HR @ 100 2\nREAD_IR 9 0x10 1 INT16\nREAD_DI @ 5 3")
        assertEquals(listOf("07 03 00 64 00 02", "09 04 00 10 00 01", "07 02 00 05 00 03"), sent)
    }

    @Test
    fun fiveBytesAreReadAsThreeRegisters() {
        val result = run("READ_HR @ 100 3 HEX BYTES 5").single().results.single()
        assertEquals("07 03 00 64 00 03", sent.single())
        assertEquals(5, result.text.split(" ").size)
        assertTrue(result.values.isEmpty())
    }

    @Test
    fun mistakesAreFoundBeforeAnythingIsSent() {
        expect(3, InputError.UNKNOWN_COMMAND, "# comment\nREAD_HR @ 1 1\nREAD_XX @ 1 1")
        expect(1, InputError.EMPTY_SCRIPT, "# only a comment")
        expect(1, InputError.MISSING_PARAMETER, "READ_HR @ 100")
        expect(1, InputError.BAD_TYPE, "READ_HR @ 100 1 INT17")
        expect(1, InputError.BAD_COUNT, "READ_HR @ 100 1 FLOAT32")
        expect(1, InputError.BAD_COUNT, "READ_HR @ 100 2 HEX BYTES 5")
        expect(1, InputError.TOO_MANY, "READ_HR @ 100 126")
        expect(1, InputError.BAD_EXPRESSION, "READ_HR @ 100 1 CALC x /")
        expect(1, InputError.BAD_EXPRESSION, "READ_HR @ 100 1 CALC (x + 1")
        expect(1, InputError.BAD_EXPRESSION, "READ_HR @ 100 1 CALC x 2")
        expect(1, InputError.BAD_EXPRESSION, "READ_HR @ 100 1 CALC")
        expect(1, InputError.BAD_SLAVE, "READ_HR 256 100 1")
        expect(1, InputError.BROADCAST_READ, "READ_HR 0 100 1")
        expect(1, InputError.BAD_VALUE, "WRITE_REG_VAL @ 1 UINT16 70000")
        expect(1, InputError.BAD_VALUE, "DELAY -5")
        for (value in listOf("UINT16 1\$last", "UINT16 \$last0", "ASCII \$last")) expect(1, InputError.BAD_VALUE, "WRITE_REG_VAL @ 2 $value")
        expect(1, InputError.BAD_VALUE, "WRITE_COILS @ 2 \$last")
        expect(1, InputError.BAD_ADDRESS, "WRITE_REG_VAL @ 70000 UINT16 \$last")
        expect(1, InputError.PAST_END, "WRITE_REG_VAL @ 65535 FLOAT32 \$last")
        expect(1, InputError.BAD_VALUE, "WRITE_REGS @ 1 FLOAT64 1e999")
        expect(1, InputError.BAD_VALUE, "WRITE_REGS @ 1 ASCII M\u011b\u0159en\u00ed")
        assertTrue(sent.isEmpty())
    }

    @Test
    fun writesUseTheRightFunction() {
        run("WRITE_REG_VAL @ 1 INT16 -2\nWRITE_REGS @ 1 UINT16 5\nWRITE_REG_VAL @ 1 FLOAT32 12.5\nWRITE_COIL @ 3 ON\nWRITE_COILS @ 0 1 0 1\nWRITE_REG_VAL @ 0 ASCII A B")
        assertEquals(
            listOf(
                "07 06 00 01 FF FE", "07 10 00 01 00 01 02 00 05", "07 10 00 01 00 02 04 41 48 00 00",
                "07 05 00 03 FF 00", "07 0F 00 00 00 03 01 05", "07 10 00 00 00 02 04 41 20 42 00"
            ), sent
        )
    }

    @Test
    fun typedBytesAreSentWithOrWithoutCrc() {
        val results = run("SEND_HEX 07 06 00 01 00 05\nsend_hex 07 03 00 01 00 01").single().results
        assertEquals(listOf("07 06 00 01 00 05", "07 03 00 01 00 01"), sent)
        assertTrue(results[1].text.startsWith("07 03 02 00 05"))
        assertEquals("07 06 00", (parseScript("SEND_EXACT 07 06 00").single() as RawMacroCommand).frame.toHex())
        assertEquals(listOf(true, false, true), listOf("SEND_HEX 07 06 00 01 00 05", "SEND_HEX 07 03 00 01 00 01", "SEND_EXACT 07 10").map { writes(it) })
        expect(1, InputError.MISSING_PARAMETER, "SEND_HEX")
        expect(1, InputError.BAD_HEX, "SEND_HEX 07 0G")
        expect(1, InputError.CRC_MISMATCH, "SEND_HEX 07 03 00 01 00 01 00 00")
        assertNull(formOf("SEND_HEX 07 03 00 01 00 01"))
    }

    @Test
    fun lastValueIsCalculatedAndWritten() {
        val results = run("WRITE_REG_VAL @ 1 INT16 -250\nREAD_HR @ 1 1 INT16 CALC x / 10\nWRITE_REG_VAL @ 2 INT16 \$last").single().results
        assertEquals(listOf(-25.0), results[1].values)
        assertEquals("07 06 00 02 FF E7", sent.last())
    }

    @Test
    fun failedReadIsAGapAndItsValueIsNeverWritten() {
        session.transport = object : ModbusTransport {
            override val isSimulated = false
            override suspend fun transceive(tx: ByteArray, device: DeviceProfile, exact: Boolean) = ByteArray(0)
            override fun close() = Unit
        }
        val cycles = run("READ_HR @ 1 2\nWRITE_REG_VAL @ 2 UINT16 \$last", repeat = 2)
        assertEquals(2, cycles.size)
        assertEquals(listOf(null, null), cycles[0].results[0].values)
        assertTrue(cycles[0].results[1].error is NoValueException)
        assertEquals(2, sent.size)
    }

    @Test
    fun lostConnectionEndsTheRun() {
        session.transport = null
        val cycles = mutableListOf<Cycle>()
        assertThrows(ModbusException::class.java) {
            runBlocking { MacroRunner(session).run(parseScript("READ_HR @ 1 1"), device, 0, 0) { cycles += it } }
        }
        assertEquals(1, cycles.size)
    }

    @Test
    fun cyclesKeepTheInterval() {
        val start = System.nanoTime()
        val cycles = run("READ_HR @ 1 1", repeat = 4, intervalMs = 150)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertEquals(listOf(1, 2, 3, 4), cycles.map { it.number })
        // Three intervals plus one request of 60 ms, not four requests on top of the intervals
        assertTrue("$ms ms", ms in 480..680)
    }

    @Test
    fun numbersKeepTheirPrecision() {
        assertEquals("1234567.891234", number(1234567.891234))
        assertEquals("40000000.55", number(40000000.55))
        assertEquals("123456789.4", number(123456789.4))
        assertEquals("0.3", number(0.1 + 0.2))
        assertEquals("-25", number(-25.0))
        assertEquals("4294967295", number(4294967295.0))
        assertEquals("1.5E200", number(1.5e200))
    }

    @Test
    fun manySeriesKeepFewerSamples() {
        var run = ValueRun("m", "M", false, List(2000) { "C $it" }, 0)
        repeat(300) { run = run.add(Cycle(it + 1, 0, emptyList())) }
        assertEquals(250, run.samples.size)
    }

    @Test
    fun runKeepsStatisticsAndGaps() {
        val command = parseScript("READ_HR @ 1 1").single() as ModbusCommand
        var run = ValueRun("m", "M", false, listOf("HR 1"), 0)
        for ((i, v) in listOf(2.0, null, 4.0).withIndex()) run = run.add(Cycle(i + 1, i * 1000L, listOf(CommandResult(command, listOf(v), "", null))))
        assertEquals(SeriesStats(2, 1, 4.0, 2.0, 4.0, 3.0), run.stats.single())
        assertEquals(listOf(2.0, null, 4.0), run.samples.map { it.values.single() })
        run = run.add(Cycle(4, 4000, emptyList()))
        assertNull(run.samples.last().values.single())
    }

    @Test
    fun seriesAreNamedByAddressAndUnique() {
        assertEquals(listOf("HR 10", "HR 12", "HR 10 (2)", "C 3", "C 4"), seriesNames(parseScript("READ_HR @ 10 4 FLOAT32\nREAD_HR @ 10 1\nREAD_COIL @ 3 2")))
    }

    @Test
    fun formAndScriptConvertBothWays() {
        val form = CommandForm(3, "100", count = "5", unit = CountUnit.BYTES, type = ValueType.HEX)
        assertEquals("READ_HR @ 100 3 HEX BYTES 5", scriptLine(form))
        assertEquals(form to "", formOf("READ_HR @ 100 3 HEX BYTES 5"))
        assertEquals("READ_HR @ 99 1 INT16 CALC x / 100", scriptLine(CommandForm(3, "40100", true, type = ValueType.INT16), "x / 100"))
        for (line in listOf("READ_COIL @ 1 8", "WRITE_REGS @ 1 UINT16 5", "WRITE_REG_VAL @ 1 INT16 -5", "WRITE_COIL @ 1 OFF", "READ_IR @ 1 4 FLOAT64"))
            assertEquals(line, formOf(line)!!.let { (f, c) -> scriptLine(f, c) })
        assertNull(formOf("READ_HR 5 100 1"))
        assertNull(formOf("READ_HR @ 1 1\nREAD_HR @ 2 1"))
        assertNull(formOf("READ_HR @ 1 5 HEX BYTES 3"))
        assertNotNull(formOf("READ_HR @ 1 1 CALC x * 2"))
    }
}
