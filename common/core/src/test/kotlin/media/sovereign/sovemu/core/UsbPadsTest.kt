package media.sovereign.sovemu.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbPadsTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun read(kind: UsbPadKind, r: ByteArray, last: UsbPadState = UsbPadState()) =
        UsbPads.read(kind, r, r.size, last)

    @Test
    fun xboxPadsAreFoundByTheirInterfaceWhateverTheirIds() {
        // An off-brand pad on Microsoft's IDs, as the one on the Fire TV Stick was.
        val xinput = listOf(UsbInterfaceId(0xFF, 0x5D, 0x01), UsbInterfaceId(0xFF, 0x5D, 0x03))
        assertEquals(UsbPadKind.XBOX_360, UsbPads.kind(0x045E, 0x028E, xinput))
        assertEquals(UsbPadKind.XBOX_360, UsbPads.kind(0x0E6F, 0x0213, xinput))
        assertEquals(
            UsbPadKind.XBOX_ONE,
            UsbPads.kind(0x045E, 0x0B12, listOf(UsbInterfaceId(0xFF, 0x47, 0xD0))),
        )
        assertEquals(
            UsbPadKind.SWITCH_PRO,
            UsbPads.kind(0x057E, 0x2009, listOf(UsbInterfaceId(3, 0, 0))),
        )
        // The wireless receiver (protocol 0x81), a HID pad and a keyboard are the system's.
        assertNull(UsbPads.kind(0x045E, 0x0719, listOf(UsbInterfaceId(0xFF, 0x5D, 0x81))))
        assertNull(UsbPads.kind(0x054C, 0x09CC, listOf(UsbInterfaceId(3, 0, 0))))
    }

    @Test
    fun readsAnXbox360Report() {
        // Up and start; A and RB; LT half; left stick right, up full.
        val r = bytes(
            0x00, 0x14, 0x11, 0x12, 0x80, 0x00, 0xFF, 0x7F, 0xFF, 0x7F,
            0x00, 0x80, 0, 0, 0, 0, 0, 0, 0, 0,
        )
        val s = read(UsbPadKind.XBOX_360, r)!!
        assertEquals(setOf("up", "start", "r1", "south"), s.held)
        assertEquals(1f, s.lx, 0.001f)
        assertEquals(-1f, s.ly, 0.001f)
        assertEquals(-1f, s.rx, 0.001f)
        assertEquals(0.5f, s.lt, 0.01f)
        // Anything else (an LED status, a header of another kind) is not a state.
        assertNull(read(UsbPadKind.XBOX_360, bytes(0x01, 0x03, 0x06)))
    }

    @Test
    fun readsGipAndItsGuideButtonApart() {
        val r = ByteArray(18)
        r[0] = 0x20
        r[4] = 0x14 // menu (start), A
        r[5] = 0x21 // up, RB
        r[8] = 0xFF.toByte()
        r[9] = 0x03 // RT 1023
        val s = read(UsbPadKind.XBOX_ONE, r)!!
        assertEquals(setOf("start", "south", "up", "r1"), s.held)
        assertEquals(1f, s.rt, 0.001f)
        val guide = read(UsbPadKind.XBOX_ONE, bytes(0x07, 0x30, 0x05, 0x02, 0x01, 0x5B), s)!!
        assertEquals(s.held + "guide", guide.held)
        // The next input report keeps it held; the guide's release lets it go.
        assertTrue("guide" in read(UsbPadKind.XBOX_ONE, r, guide)!!.held)
        val up = read(UsbPadKind.XBOX_ONE, bytes(0x07, 0x30, 0x06, 0x02, 0x00, 0x5B), guide)!!
        assertEquals(s.held, up.held)
        assertTrue(UsbPads.gipNeedsAck(bytes(0x07, 0x30, 0x05, 0x02, 0x01, 0x5B), 6))
        assertEquals(
            bytes(0x01, 0x20, 0x05, 0x09, 0x00, 0x07, 0x20, 0x02, 0, 0, 0, 0, 0).toList(),
            UsbPads.gipAck(bytes(0x07, 0x30, 0x05, 0x02, 0x01, 0x5B)).toList(),
        )
    }

    @Test
    fun readsASwitchProReportByPosition() {
        val r = ByteArray(12)
        r[0] = 0x30
        r[3] = 0x08 // A: the right-hand button, east
        r[4] = 0x02 // +
        r[5] = 0x82.toByte() // up, ZL
        // Left stick centred (2048, 2048): 0x800 and 0x800 packed.
        r[6] = 0x00
        r[7] = 0x08
        r[8] = 0x80.toByte()
        val s = read(UsbPadKind.SWITCH_PRO, r)!!
        assertEquals(setOf("east", "start", "up", "l2"), s.held)
        assertEquals(0f, s.lx, 0.001f)
        assertEquals(0f, s.ly, 0.001f)
        assertEquals(1f, s.lt, 0.001f)
    }

    @Test
    fun startsAndRumblesEachFamilyAsItsDriverDoes() {
        assertEquals(
            listOf(bytes(0x01, 0x03, 0x06).toList()),
            UsbPads.start(UsbPadKind.XBOX_360).map {
                it.toList()
            },
        )
        assertEquals(
            bytes(0x05, 0x20, 0x00, 0x01, 0x00).toList(),
            UsbPads.start(UsbPadKind.XBOX_ONE)[0].toList(),
        )
        assertEquals(bytes(0x80, 0x04).toList(), UsbPads.start(UsbPadKind.SWITCH_PRO)[3].toList())
        assertEquals(
            bytes(0x00, 0x08, 0x00, 0xFF, 0xFF, 0, 0, 0).toList(),
            UsbPads.rumble(UsbPadKind.XBOX_360, 1f, 0)!!.toList(),
        )
        assertEquals(13, UsbPads.rumble(UsbPadKind.XBOX_ONE, 1f, 7)!!.size)
        assertNull(UsbPads.rumble(UsbPadKind.SWITCH_PRO, 1f, 0))
    }

    @Test
    fun aStickPressesTheWayItPointsMostAndLetsGoOnlyWhenWellBack() {
        assertNull("resting", stickDirection(0.1f, -0.2f, null))
        assertEquals("up", stickDirection(0.3f, -0.6f, null))
        assertEquals("right", stickDirection(0.9f, 0.4f, null))
        assertEquals("left", stickDirection(-0.7f, 0f, null))
        assertEquals("down", stickDirection(0f, 1f, null))
        // Under the press threshold but over the release one: held stays, nothing new presses.
        assertEquals("up", stickDirection(0f, -0.4f, "up"))
        assertNull(stickDirection(0f, -0.4f, null))
        assertNull("back under the release threshold", stickDirection(0f, -0.3f, "up"))
        // Swung round to the side: the held direction's own axis has gone, so the new one wins.
        assertEquals("right", stickDirection(0.9f, -0.2f, "up"))
    }
}
