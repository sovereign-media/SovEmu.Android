package media.sovereign.sovemu.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the input channel carries, and when, from the controllers' readings. */
class InputPumpTest {
    private val sent = mutableListOf<ByteArray>()
    private val pump = InputPump { sent += it }
    private val reading = InputMixer.Snapshot()

    private fun le(b: ByteArray) = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
    private fun seq(b: ByteArray) = le(b).getInt(1)
    private fun stamp(b: ByteArray) = le(b).getInt(5)
    private fun flags(b: ByteArray) = b[9].toInt()
    private fun ports(b: ByteArray) = b[10].toInt()
    private fun buttons(b: ByteArray, port: Int = 0) = le(b).getShort(11 + 2 * port).toInt()
    private fun withSticks(b: ByteArray) = flags(b) and 4 != 0

    private fun tick(now: Long, eventMs: Long? = null, paused: Boolean = false) =
        pump.tick(reading, paused, nowMs = now, stampMs = now, eventMs = eventMs)

    @Test
    fun `only controller state is sent`() {
        reading.ports[0] = Button.A.bit
        reading.fastForward = true
        reading.analog[0] = Protocol.Analog(lx = 20_000)
        tick(0)
        assertEquals(1, sent.size)
        assertTrue(sent.all { it[0] == 0x10.toByte() })
    }

    @Test
    fun `a press is sent at once, stamped with its event, then twice more with its number`() {
        tick(1_000)
        sent.clear()
        reading.ports[0] = Button.A.bit
        val wait = tick(1_010, eventMs = 1_004)
        assertEquals(1, sent.size)
        assertEquals("the event's time, not the send's", 1_004, stamp(sent[0]))
        assertEquals(Button.A.bit, buttons(sent[0]))
        assertEquals("looks again for the copy", InputPumpDefaults.RESEND_MS, wait)
        tick(1_010 + InputPumpDefaults.RESEND_MS)
        tick(1_010 + 2 * InputPumpDefaults.RESEND_MS)
        tick(1_010 + 3 * InputPumpDefaults.RESEND_MS)
        assertEquals(3, sent.size)
        assertTrue("copies carry the same number", sent.map(::seq).toSet().size == 1)
        assertTrue("copies are the same packet", sent.all { it.contentEquals(sent[0]) })
    }

    @Test
    fun `held input is sent again every heartbeat, stamped now, with a new number`() {
        reading.ports[0] = Button.A.bit
        tick(0)
        val first = seq(sent[0])
        sent.clear()
        // Nothing changed: no copies once they are done, then the heartbeat.
        val wait = tick(2 * InputPumpDefaults.RESEND_MS + 1)
        sent.clear()
        tick(InputPumpDefaults.HEARTBEAT_MS, eventMs = 1)
        assertEquals(1, sent.size)
        assertEquals(InputPumpDefaults.HEARTBEAT_MS.toInt(), stamp(sent[0]))
        assertEquals(first + 1, seq(sent[0]))
        assertTrue(wait <= InputPumpDefaults.HEARTBEAT_MS)
    }

    @Test
    fun `a new pump numbers from 1`() {
        tick(0)
        assertEquals(1, seq(sent[0]))
    }

    @Test
    fun `with nothing to do it sleeps until the heartbeat`() {
        // The first reading is sent, and its copies; then nothing until the heartbeat.
        tick(0)
        tick(InputPumpDefaults.RESEND_MS)
        tick(2 * InputPumpDefaults.RESEND_MS)
        assertEquals(InputPumpDefaults.HEARTBEAT_MS - 50, tick(50))
    }

    @Test
    fun `sticks go with the buttons while off-centre, and centre is sent three times`() {
        reading.analog[0] = Protocol.Analog(lx = 20_000)
        tick(0)
        assertTrue(withSticks(sent.last()))
        assertEquals(11 + 2 + 12, sent.last().size)
        assertEquals(20_000, le(sent.last()).getShort(13).toInt())
        // Off-centre: the heartbeat carries them.
        sent.clear()
        tick(InputPumpDefaults.HEARTBEAT_MS)
        assertTrue(withSticks(sent.single()))
        reading.analog[0] = Protocol.Analog.CENTRED
        sent.clear()
        val at = InputPumpDefaults.HEARTBEAT_MS + 10
        tick(at)
        tick(at + InputPumpDefaults.RESEND_MS)
        tick(at + 2 * InputPumpDefaults.RESEND_MS)
        assertEquals(3, sent.size)
        assertTrue(sent.map(::seq).toSet().size == 1)
        assertTrue("centred: no sticks", sent.none(::withSticks))
        assertEquals(11 + 2, sent[0].size)
    }

    @Test
    fun `a second player joining is a change`() {
        tick(0)
        sent.clear()
        reading.count = 2
        tick(5)
        assertEquals(1, sent.size)
        assertEquals(2, ports(sent[0]))
    }

    @Test
    fun `fast-forward and rewind are flags of the state`() {
        reading.fastForward = true
        tick(0)
        assertEquals(1, flags(sent.last()))
        reading.fastForward = false
        reading.rewind = true
        tick(5)
        assertEquals(2, flags(sent.last()))
    }

    @Test
    fun `paused, the game is sent nothing held`() {
        reading.ports[0] = Button.A.bit
        reading.fastForward = true
        reading.analog[0] = Protocol.Analog(lx = 20_000)
        tick(0)
        sent.clear()
        tick(5, paused = true)
        val packet = sent.single()
        assertEquals(0, buttons(packet))
        assertEquals("no hotkeys, no sticks", 0, flags(packet))
    }

    @Test
    fun `a stick moving is sent once, with no copies`() {
        reading.analog[0] = Protocol.Analog(lx = 20_000)
        tick(0)
        tick(InputPumpDefaults.RESEND_MS)
        tick(2 * InputPumpDefaults.RESEND_MS)
        sent.clear()
        reading.analog[0] = Protocol.Analog(lx = 21_000)
        val wait = tick(50)
        assertEquals(1, sent.size)
        assertEquals("no copy due: the heartbeat", InputPumpDefaults.HEARTBEAT_MS, wait)
        tick(50 + InputPumpDefaults.RESEND_MS)
        tick(50 + 2 * InputPumpDefaults.RESEND_MS)
        assertEquals(1, sent.size)
    }

    @Test
    fun `stick movements are coalesced, a button never waits`() {
        reading.analog[0] = Protocol.Analog(lx = 20_000)
        tick(0)
        sent.clear()
        reading.analog[0] = Protocol.Analog(lx = 21_000)
        val wait = tick(1)
        assertTrue("held back", sent.isEmpty())
        assertEquals(InputPumpDefaults.ANALOG_MS - 1, wait)
        reading.ports[0] = Button.A.bit
        tick(2)
        assertEquals("the button goes at once, with the stick", 1, sent.size)
        assertEquals(Button.A.bit, buttons(sent[0]))
        assertEquals(21_000, le(sent[0]).getShort(13).toInt())
    }

    @Test
    fun `a stick moving during a press's copies moves the copies on`() {
        reading.analog[0] = Protocol.Analog(lx = 20_000)
        tick(0)
        tick(InputPumpDefaults.RESEND_MS)
        tick(2 * InputPumpDefaults.RESEND_MS)
        sent.clear()
        reading.ports[0] = Button.A.bit
        tick(100)
        reading.analog[0] = Protocol.Analog(lx = 21_000)
        tick(105)
        tick(100 + InputPumpDefaults.RESEND_MS)
        tick(100 + 2 * InputPumpDefaults.RESEND_MS)
        assertEquals(4, sent.size)
        assertEquals("the copies are the newest state", seq(sent[1]), seq(sent[3]))
        assertTrue(withSticks(sent[3]))
        assertEquals(Button.A.bit, buttons(sent[3]))
    }
}
