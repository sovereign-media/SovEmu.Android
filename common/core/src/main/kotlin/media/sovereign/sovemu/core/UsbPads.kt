package media.sovereign.sovemu.core

import kotlin.math.abs

// Controllers the app reads itself over USB, for devices whose own system has no driver for them:
// Fire OS is built without the kernel's joystick drivers (`CONFIG_INPUT_JOYSTICK` is not set),
// so a wired Xbox pad is seen on USB but never becomes an input device, and Android, and every
// app, never hears of it. These are the protocols, as Linux's `xpad` and `hid-nintendo` speak
// them: which devices they are, what to send them to start, and how to read their reports. The
// app's `UsbPads` (`:common:stream`) does the USB itself.

/** A family of USB controllers the app reads itself. */
enum class UsbPadKind(val title: String) {
    /**
     * Xbox 360 wired pads and the many that copy them (most off-brand "Xbox" pads, 8BitDo and
     * Logitech pads in their X mode): XInput, one vendor-specific interface, 20-byte reports.
     */
    XBOX_360("Xbox 360"),

    /** Xbox One and Series pads (and their licensed copies): GIP, which must be switched on. */
    XBOX_ONE("Xbox"),

    /** Nintendo's Switch Pro Controller: silent over USB until it is shaken hands with. */
    SWITCH_PRO("Switch Pro"),
}

/** A USB interface's class, subclass and protocol, as the device describes it. */
data class UsbInterfaceId(val cls: Int, val subclass: Int, val protocol: Int)

/** A pad's state from one report: inputs held (docs/CONTROLLERS.md's names), sticks and triggers. */
data class UsbPadState(
    /** `south`, `east`, `up`, `start`, `guide` …: as Android's keys map to them (`Keys.padInput`). */
    val held: Set<String> = emptySet(),
    /** Sticks from -1 to 1, y down, as Android's axes. */
    val lx: Float = 0f,
    val ly: Float = 0f,
    val rx: Float = 0f,
    val ry: Float = 0f,
    /** Triggers from 0 to 1. */
    val lt: Float = 0f,
    val rt: Float = 0f,
)

object UsbPads {
    private const val VENDOR_SPECIFIC = 0xFF
    private const val NINTENDO = 0x057E
    private const val SWITCH_PRO_CONTROLLER = 0x2009

    /**
     * Which family a device is, from its IDs and interfaces; null for one the app leaves to the
     * system. By interface for Xbox pads, so every copy is found whatever its IDs: XInput is
     * class 0xFF, subclass 0x5D, protocol 0x01 (0x81 is the wireless receiver, not handled), GIP
     * subclass 0x47, protocol 0xD0.
     */
    fun kind(vendor: Int, product: Int, interfaces: List<UsbInterfaceId>): UsbPadKind? = when {
        interfaces.any { it == UsbInterfaceId(VENDOR_SPECIFIC, 0x5D, 0x01) } -> UsbPadKind.XBOX_360
        interfaces.any { it == UsbInterfaceId(VENDOR_SPECIFIC, 0x47, 0xD0) } -> UsbPadKind.XBOX_ONE
        vendor == NINTENDO && product == SWITCH_PRO_CONTROLLER -> UsbPadKind.SWITCH_PRO
        else -> null
    }

    /** The interface a family is read through: the first that [kind] matched on. */
    fun isPadInterface(kind: UsbPadKind, id: UsbInterfaceId): Boolean = when (kind) {
        UsbPadKind.XBOX_360 -> id == UsbInterfaceId(VENDOR_SPECIFIC, 0x5D, 0x01)
        UsbPadKind.XBOX_ONE -> id == UsbInterfaceId(VENDOR_SPECIFIC, 0x47, 0xD0)
        UsbPadKind.SWITCH_PRO -> id.cls == 0x03
    }

    /**
     * What to send once the interface is claimed, in order. Xbox 360: player 1's light on (no
     * more is needed; the pad reports as soon as it has power). Xbox One: GIP's power-on, then
     * the One S's start (harmless to the others), as `xpad` sends them. Switch Pro: the USB
     * handshake, then "USB only", without which it stops after a few seconds and waits for
     * Bluetooth; then the full report mode, 0x30.
     */
    fun start(kind: UsbPadKind): List<ByteArray> = when (kind) {
        UsbPadKind.XBOX_360 -> listOf(bytes(0x01, 0x03, 0x06))

        UsbPadKind.XBOX_ONE -> listOf(
            bytes(0x05, 0x20, 0x00, 0x01, 0x00),
            bytes(0x05, 0x20, 0x01, 0x0F, 0x06),
        )

        UsbPadKind.SWITCH_PRO -> listOf(
            bytes(0x80, 0x02),
            bytes(0x80, 0x03),
            bytes(0x80, 0x02),
            bytes(0x80, 0x04),
            switchSubcommand(0, 0x03, 0x30),
        )
    }

    /**
     * A rumble of both motors at [strength] (0 to 1), or off at 0, for *Identify*; null for a
     * family that has none here (a Switch Pro pad's rumble needs its HD-rumble encoding). GIP's
     * sequence number is the caller's to count.
     */
    fun rumble(kind: UsbPadKind, strength: Float, sequence: Int): ByteArray? {
        val level = (strength.coerceIn(0f, 1f) * 255).toInt()
        return when (kind) {
            UsbPadKind.XBOX_360 -> bytes(0x00, 0x08, 0x00, level, level, 0x00, 0x00, 0x00)

            UsbPadKind.XBOX_ONE -> bytes(
                0x09, 0x00, sequence and 0xFF, 0x09, 0x00, 0x0F, 0x00, 0x00,
                level * 100 / 255, level * 100 / 255, 0xFF, 0x00, 0xFF,
            )

            UsbPadKind.SWITCH_PRO -> null
        }
    }

    /**
     * A report read: the pad's whole state, or null for a report that is not one (a GIP
     * announcement, a Switch reply). [last] is kept for what this report does not carry (GIP's
     * guide button comes in its own packet).
     */
    fun read(kind: UsbPadKind, report: ByteArray, length: Int, last: UsbPadState): UsbPadState? =
        when (kind) {
            UsbPadKind.XBOX_360 -> readXbox360(report, length)
            UsbPadKind.XBOX_ONE -> readXboxOne(report, length, last)
            UsbPadKind.SWITCH_PRO -> readSwitchPro(report, length, last)
        }

    /**
     * Whether a GIP packet asks for its receipt to be acknowledged (its flags' 0x10): the guide
     * button's does, and the pad repeats it until it is.
     */
    fun gipNeedsAck(report: ByteArray, length: Int): Boolean =
        length >= 4 && report[1].toInt() and 0x10 != 0

    /** The acknowledgement of GIP packet [report] (`xpad`'s), sent back as it asks. */
    fun gipAck(report: ByteArray): ByteArray = bytes(
        0x01, 0x20, report[2].toInt() and 0xFF, 0x09, 0x00, report[0].toInt() and 0xFF, 0x20,
        report[3].toInt() and 0xFF, 0x00, 0x00, 0x00, 0x00, 0x00,
    )

    // Xbox 360: [0] 0x00, [1] 0x14; [2] D-pad up, down, left, right, start, back, L3, R3;
    // [3] LB, RB, guide, -, A, B, X, Y; [4] LT, [5] RT; [6..13] LX, LY, RX, RY (signed, y up).
    private fun readXbox360(r: ByteArray, n: Int): UsbPadState? {
        if (n < 14 || r[0].toInt() != 0x00 || r[1].toInt() != 0x14) return null
        val b = u8(r, 2) or (u8(r, 3) shl 8)
        return UsbPadState(
            held = held(b, XBOX_360_BITS),
            lx = axis(s16(r, 6)),
            ly = -axis(s16(r, 8)),
            rx = axis(s16(r, 10)),
            ry = -axis(s16(r, 12)),
            lt = u8(r, 4) / 255f,
            rt = u8(r, 5) / 255f,
        )
    }

    private val XBOX_360_BITS = listOf(
        0 to "up", 1 to "down", 2 to "left", 3 to "right", 4 to "start", 5 to "select",
        6 to "l3", 7 to "r3", 8 to "l1", 9 to "r1", 10 to "guide",
        12 to "south", 13 to "east", 14 to "west", 15 to "north",
    )

    // GIP 0x20: [4] -, -, menu, view, A, B, X, Y; [5] up, down, left, right, LB, RB, L3, R3;
    // [6..9] LT, RT (0-1023); [10..17] LX, LY, RX, RY (signed, y up). 0x07: [4] bit 0, guide.
    private fun readXboxOne(r: ByteArray, n: Int, last: UsbPadState): UsbPadState? {
        if (n < 4) return null
        return when (u8(r, 0)) {
            0x20 -> {
                if (n < 18) return null
                val b = u8(r, 4) or (u8(r, 5) shl 8)
                val guide = if ("guide" in last.held) setOf("guide") else emptySet()
                UsbPadState(
                    held = held(b, XBOX_ONE_BITS) + guide,
                    lx = axis(s16(r, 10)),
                    ly = -axis(s16(r, 12)),
                    rx = axis(s16(r, 14)),
                    ry = -axis(s16(r, 16)),
                    lt = (u8(r, 6) or (u8(r, 7) shl 8)) / 1023f,
                    rt = (u8(r, 8) or (u8(r, 9) shl 8)) / 1023f,
                )
            }

            0x07 -> if (n < 5) {
                null
            } else if (u8(r, 4) and 0x01 != 0) {
                last.copy(held = last.held + "guide")
            } else {
                last.copy(held = last.held - "guide")
            }

            else -> null
        }
    }

    private val XBOX_ONE_BITS = listOf(
        2 to "start", 3 to "select", 4 to "south", 5 to "east", 6 to "west", 7 to "north",
        8 to "up", 9 to "down", 10 to "left", 11 to "right", 12 to "l1", 13 to "r1",
        14 to "l3", 15 to "r3",
    )

    // Switch 0x30: [3] Y, X, B, A, -, -, R, ZR; [4] -, +, R3, L3, home, capture; [5] down, up,
    // right, left, -, -, L, ZL; [6..8] left stick, [9..11] right, 12 bits each (x, then y, up).
    // Nintendo's A is on the right (east), B at the bottom (south): positions, as every pad here.
    private fun readSwitchPro(r: ByteArray, n: Int, last: UsbPadState): UsbPadState? {
        if (n < 12 || u8(r, 0) != 0x30) return null
        val b = u8(r, 3) or (u8(r, 4) shl 8) or (u8(r, 5) shl 16)
        val held = held(b, SWITCH_BITS)
        val zl = "l2" in held
        val zr = "r2" in held
        return last.copy(
            held = held,
            lx = switchAxis(u8(r, 6) or ((u8(r, 7) and 0x0F) shl 8)),
            ly = -switchAxis((u8(r, 7) shr 4) or (u8(r, 8) shl 4)),
            rx = switchAxis(u8(r, 9) or ((u8(r, 10) and 0x0F) shl 8)),
            ry = -switchAxis((u8(r, 10) shr 4) or (u8(r, 11) shl 4)),
            lt = if (zl) 1f else 0f,
            rt = if (zr) 1f else 0f,
        )
    }

    private val SWITCH_BITS = listOf(
        0 to "west", 1 to "north", 2 to "south", 3 to "east", 6 to "r1", 7 to "r2",
        8 to "select", 9 to "start", 10 to "r3", 11 to "l3", 12 to "guide",
        16 to "down", 17 to "up", 18 to "right", 19 to "left", 22 to "l1", 23 to "l2",
    )

    /** A Switch subcommand over USB: its 0x01 report, with the neutral rumble every one carries. */
    private fun switchSubcommand(packet: Int, command: Int, argument: Int): ByteArray = bytes(
        0x01, packet and 0x0F, 0x00, 0x01, 0x40, 0x40, 0x00, 0x01, 0x40, 0x40, command, argument,
    )

    /** A stick's 12-bit reading: about 2048 at rest, some 1400 either way at the edge. */
    private fun switchAxis(v: Int): Float = ((v - 2048) / 1400f).coerceIn(-1f, 1f)

    private fun held(bits: Int, names: List<Pair<Int, String>>): Set<String> = buildSet {
        for ((bit, name) in names) if (bits and (1 shl bit) != 0) add(name)
    }

    private fun axis(v: Int): Float = (v / 32767f).coerceIn(-1f, 1f)

    private fun u8(r: ByteArray, i: Int) = r[i].toInt() and 0xFF

    private fun s16(r: ByteArray, i: Int) = ((u8(r, i) or (u8(r, i + 1) shl 8)).toShort()).toInt()

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
}

/**
 * A stick as the D-pad direction it points (`up`, `down`, `left`, `right`), or none, for the
 * app's menus: Android turns a pad it reads itself into D-pad keys for them, and a USB pad the
 * app reads ([UsbPadState]) must be turned the same way. Only the stronger axis counts, so a
 * stick pushed a little off straight still moves one way through a grid. [held], the direction
 * already pressed, stays until its own axis falls back under [STICK_RELEASE], not [STICK_PRESS]:
 * a stick resting near the threshold does not press and let go over and over.
 */
fun stickDirection(x: Float, y: Float, held: String?): String? {
    if (held != null && along(held, x, y) >= STICK_RELEASE) return held
    if (maxOf(abs(x), abs(y)) < STICK_PRESS) return null
    return if (abs(x) > abs(y)) {
        if (x > 0) "right" else "left"
    } else {
        if (y > 0) "down" else "up"
    }
}

/** How far a stick must be pushed to press a direction ([stickDirection]). */
const val STICK_PRESS = 0.5f

/** How far back a pressed direction's stick must come to let go of it. */
const val STICK_RELEASE = 0.35f

private fun along(direction: String, x: Float, y: Float): Float = when (direction) {
    "up" -> -y
    "down" -> y
    "left" -> -x
    "right" -> x
    else -> 0f
}
