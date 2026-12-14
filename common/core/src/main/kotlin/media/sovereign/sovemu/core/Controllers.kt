package media.sovereign.sovemu.core

import java.util.Locale
import kotlin.math.abs

/*
 * Controllers as every SovEmu client names them (docs/CONTROLLERS.md in SovEmu): controller IDs,
 * families and their button labels, positional input names, and the default mappings. Change
 * that document, and all three clients, together.
 */

/** Which button labels a controller shows. `GENERIC` uses the Xbox labels. */
enum class Family(val title: String, val layoutId: String) {
    XBOX("Xbox", "xbox"),
    PLAYSTATION("PlayStation", "playstation"),
    NINTENDO("Nintendo", "nintendo"),
    GENERIC("Controller", "generic"),
    ;

    /** What this family prints on [input] (a positional name: `south`, `l1`, `up` …). */
    fun label(input: String): String {
        val i = when (this) {
            PLAYSTATION -> 1
            NINTENDO -> 2
            else -> 0
        }
        STICK.matchEntire(input)?.let { m ->
            return "${m.groupValues[1].uppercase()} ${ARROWS[m.groupValues[2]]}"
        }
        return LABELS[input]?.get(i) ?: input
    }

    private companion object {
        val STICK = Regex("(ls|rs)_(up|down|left|right)")
        val ARROWS = mapOf("up" to "↑", "down" to "↓", "left" to "←", "right" to "→")
        val LABELS = mapOf(
            "south" to listOf("A", "✕", "B"),
            "east" to listOf("B", "○", "A"),
            "west" to listOf("X", "□", "Y"),
            "north" to listOf("Y", "△", "X"),
            "l1" to listOf("LB", "L1", "L"),
            "r1" to listOf("RB", "R1", "R"),
            "l2" to listOf("LT", "L2", "ZL"),
            "r2" to listOf("RT", "R2", "ZR"),
            "select" to listOf("View", "Create", "−"),
            "start" to listOf("Menu", "Options", "+"),
            "l3" to listOf("LS", "L3", "LS"),
            "r3" to listOf("RS", "R3", "RS"),
            "up" to List(3) { "D-pad ↑" },
            "down" to List(3) { "D-pad ↓" },
            "left" to List(3) { "D-pad ←" },
            "right" to List(3) { "D-pad →" },
        )
    }
}

/** A controller model: the ID its mapping is saved under, and its family. */
data class ControllerModel(val id: String, val family: Family)

object Controllers {
    /**
     * Whether an input device is a TV remote rather than a controller. TV remotes often declare
     * gamepad sources (for their D-pad), but a remote is never a player of its own: its D-pad
     * goes through the keyboard path, so a real controller is player 1 without being moved.
     * Remotes are told by Android TV's virtual remote's IDs, a remote-like name, or having no
     * A/B face buttons ([faceButtons]).
     */
    fun isRemote(name: String, vendor: Int, product: Int, faceButtons: Boolean): Boolean {
        if (vendor == 0x18d1 && product == 0x0100) return true
        val n = " ${name.lowercase()} "
        return !faceButtons || REMOTE_NAMES.any { it in n }
    }

    private val REMOTE_NAMES =
        listOf("remote", " rc ", "consumer control", "keypad", "virtual", "cec", "rcu")

    /** Every keyboard shares this mapping. */
    const val KEYBOARD = "keyboard"

    /** A controller's stick directions (pushed past half-way), bindable like buttons. */
    val STICK_INPUTS =
        listOf("ls_up", "ls_down", "ls_left", "ls_right", "rs_up", "rs_down", "rs_left", "rs_right")

    /** The diagram key an input lights: a stick direction lights its stick. */
    fun diagramKey(input: String): String = when {
        input.startsWith("ls_") -> "l3"
        input.startsWith("rs_") -> "r3"
        else -> input
    }

    /** A controller's inputs, by position: the W3C standard gamepad's buttons 0 to 15. */
    val PAD_INPUTS = listOf(
        "south", "east", "west", "north", "l1", "r1", "l2", "r2",
        "select", "start", "l3", "r3", "up", "down", "left", "right",
    )

    private const val MICROSOFT = 0x045e
    private const val SONY = 0x054c
    private const val NINTENDO = 0x057e

    private val KNOWN: Map<Int, String> = buildMap {
        for (p in intArrayOf(
            0x028e, 0x0291, 0x0719, 0x02d1, 0x02dd, 0x02e0, 0x02e3, 0x02ea, 0x02fd,
            0x0b00, 0x0b05, 0x0b12, 0x0b13, 0x0b20, 0x0b22,
        )) {
            put(key(MICROSOFT, p), "xbox")
        }
        put(key(SONY, 0x0ce6), "dualsense")
        put(key(SONY, 0x0df2), "dualsense")
        put(key(SONY, 0x05c4), "dualshock4")
        put(key(SONY, 0x09cc), "dualshock4")
        put(key(SONY, 0x0ba0), "dualshock4")
        put(key(NINTENDO, 0x2009), "switch-pro")
    }

    private fun key(vendor: Int, product: Int) = (vendor and 0xffff) shl 16 or (product and 0xffff)

    /**
     * Recognises a controller from Android's `InputDevice.vendorId`, `productId` and `name`: a
     * known model, else `pad:<vendor>:<product>`, else (both IDs 0) `pad:name:<slug>`.
     */
    fun identify(vendorId: Int, productId: Int, name: String): ControllerModel {
        val id = KNOWN[key(vendorId, productId)]
            ?: if (vendorId != 0 || productId != 0) {
                "pad:%04x:%04x".format(vendorId and 0xffff, productId and 0xffff)
            } else {
                "pad:name:" + slug(name).ifEmpty { "unknown" }
            }
        return ControllerModel(id, family(id, vendorId, name))
    }

    /** Lowercase; every run of other characters a `-`; trimmed of `-`; at most 48 characters. */
    fun slug(name: String): String = name.lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
        .take(48)
        .trimEnd('-')

    /** From the model, else the vendor, else the name, else generic. */
    fun family(id: String, vendorId: Int, name: String): Family {
        when (id) {
            "xbox" -> return Family.XBOX
            "dualsense", "dualshock4" -> return Family.PLAYSTATION
            "switch-pro" -> return Family.NINTENDO
        }
        when (vendorId) {
            MICROSOFT -> return Family.XBOX
            SONY -> return Family.PLAYSTATION
            NINTENDO -> return Family.NINTENDO
        }
        val n = name.lowercase(Locale.ROOT)
        return when {
            "xbox" in n || "xinput" in n -> Family.XBOX
            "playstation" in n || "dualshock" in n || "dualsense" in n -> Family.PLAYSTATION
            "nintendo" in n || "joy-con" in n || "switch" in n -> Family.NINTENDO
            else -> Family.GENERIC
        }
    }

    /** The RetroPad buttons in the order a remap screen lists them. */
    val REMAP_ORDER = listOf(
        Button.UP, Button.DOWN, Button.LEFT, Button.RIGHT,
        Button.B, Button.A, Button.Y, Button.X,
        Button.L, Button.R, Button.L2, Button.R2, Button.L3, Button.R3,
        Button.SELECT, Button.START,
    )

    /** A RetroPad button's name for people. */
    fun buttonLabel(button: Button): String = when (button) {
        Button.UP -> "Up"
        Button.DOWN -> "Down"
        Button.LEFT -> "Left"
        Button.RIGHT -> "Right"
        Button.SELECT -> "Select"
        Button.START -> "Start"
        else -> button.name
    }

    /** How a remap screen shows an input of this controller (a keyboard key, or a pad input). */
    fun inputLabel(controllerId: String, family: Family, input: String): String =
        if (controllerId ==
            KEYBOARD
        ) {
            Keys.label(input)
        } else {
            family.label(input)
        }
}

/**
 * One controller model's bindings: each input drives one RetroPad button, and a button may
 * have several inputs. A saved mapping replaces the defaults.
 */
class Mapping private constructor(private val byInput: Map<String, Button>) {
    /**
     * Whether any of the left stick's directions is bound (then it no longer doubles as the D-pad).
     */
    val bindsLeftStick: Boolean = byInput.keys.any { it.startsWith("ls_") }

    val bindings: List<Binding> get() = byInput.map { (input, button) -> Binding(input, button) }

    fun button(input: String): Button? = byInput[input]

    fun inputs(button: Button): List<String> = byInput.filterValues { it == button }.keys.toList()

    /** The RetroPad state (bits) for the inputs held. */
    fun buttons(held: Collection<String>): Int = held.fold(0) { state, input ->
        state or
            (byInput[input]?.bit ?: 0)
    }

    /**
     * [button] is now driven by [input] alone: its other inputs are unbound, and [input] leaves
     * whatever button it drove before.
     */
    fun rebind(button: Button, input: String): Mapping = Mapping(
        byInput.filter { (i, b) ->
            b != button && i != input
        } + (input to button),
    )

    override fun equals(other: Any?) = other is Mapping && other.byInput == byInput
    override fun hashCode() = byInput.hashCode()
    override fun toString() = "Mapping($byInput)"

    companion object {
        /** A saved mapping; an input listed twice keeps its first button. */
        fun of(bindings: List<Binding>): Mapping {
            val map = LinkedHashMap<String, Button>()
            for (b in bindings) map.putIfAbsent(b.input, b.button)
            return Mapping(map)
        }

        /** By position, as libretro's SNES-shaped RetroPad expects (bottom face = B). */
        val PAD_DEFAULT = Mapping(
            linkedMapOf(
                "south" to Button.B, "east" to Button.A, "west" to Button.Y, "north" to Button.X,
                "l1" to Button.L, "r1" to Button.R, "l2" to Button.L2, "r2" to Button.R2,
                "select" to Button.SELECT, "start" to Button.START, "l3" to Button.L3,
                "r3" to Button.R3,
                "up" to Button.UP, "down" to Button.DOWN, "left" to Button.LEFT,
                "right" to Button.RIGHT,
            ),
        )

        val KEYBOARD_DEFAULT = Mapping(
            linkedMapOf(
                "ArrowUp" to Button.UP, "ArrowDown" to Button.DOWN, "ArrowLeft" to Button.LEFT,
                "ArrowRight" to Button.RIGHT,
                "KeyZ" to Button.B, "KeyX" to Button.A, "KeyA" to Button.Y, "KeyS" to Button.X,
                "KeyQ" to Button.L, "KeyW" to Button.R, "Enter" to Button.START,
                "ShiftLeft" to Button.SELECT, "ShiftRight" to Button.SELECT,
            ),
        )

        fun defaults(controllerId: String): Mapping = if (controllerId ==
            Controllers.KEYBOARD
        ) {
            KEYBOARD_DEFAULT
        } else {
            PAD_DEFAULT
        }
    }
}

/**
 * Android key codes as SovEmu input names: a controller's positional inputs, and a keyboard's
 * W3C `KeyboardEvent.code` values. The numbers are `android.view.KeyEvent.KEYCODE_*` (core is
 * plain JVM; the app's `KeycodesTest` checks them against the SDK).
 */
object Keys {
    /** The keyboard's fast-forward and rewind keys: never bound. */
    const val FAST_FORWARD = "Tab"
    const val REWIND = "Backspace"

    fun bindable(code: String) = code != FAST_FORWARD && code != REWIND

    /**
     * Whether a key from a controller ([fromPad]: a gamepad, never a TV remote) is its Back key
     * standing for Select, while a game is played. Many pads send Back for their Select, View or
     * − button (Amazon's Fire TV pads among them), and would otherwise have no Select, nor
     * Select+Start. Android's own fallback Back for an unhandled B ([FLAG_FALLBACK]) is not one:
     * Back from a remote, a keyboard or the phone's gesture still opens the menu.
     */
    fun isPadBack(keyCode: Int, flags: Int, fromPad: Boolean): Boolean =
        fromPad && keyCode == Android.BACK && flags and FLAG_FALLBACK == 0

    /** `KeyEvent.FLAG_FALLBACK`: a key Android made from another that nothing took. */
    const val FLAG_FALLBACK = 0x400

    /** `KEYCODE_BUTTON_*` and `KEYCODE_DPAD_*` from a controller; null for anything else. */
    fun padInput(keyCode: Int): String? = when (keyCode) {
        Android.BUTTON_A -> "south"
        Android.BUTTON_B -> "east"
        Android.BUTTON_X -> "west"
        Android.BUTTON_Y -> "north"
        Android.BUTTON_L1 -> "l1"
        Android.BUTTON_R1 -> "r1"
        Android.BUTTON_L2 -> "l2"
        Android.BUTTON_R2 -> "r2"
        Android.BUTTON_SELECT -> "select"
        Android.BUTTON_START -> "start"
        Android.BUTTON_THUMBL -> "l3"
        Android.BUTTON_THUMBR -> "r3"
        Android.DPAD_UP -> "up"
        Android.DPAD_DOWN -> "down"
        Android.DPAD_LEFT -> "left"
        Android.DPAD_RIGHT -> "right"
        else -> null
    }

    /** A keyboard key's `KeyboardEvent.code`, or null if it has none we know. */
    fun keyboardCode(keyCode: Int): String? = when (keyCode) {
        in Android.A..Android.Z -> "Key" + ('A' + (keyCode - Android.A))
        in Android.DIGIT_0..Android.DIGIT_9 -> "Digit" + (keyCode - Android.DIGIT_0)
        in Android.NUMPAD_0..Android.NUMPAD_9 -> "Numpad" + (keyCode - Android.NUMPAD_0)
        in Android.F1..Android.F12 -> "F" + (keyCode - Android.F1 + 1)
        else -> NAMED[keyCode]
    }

    private val NAMED = mapOf(
        Android.DPAD_UP to "ArrowUp", Android.DPAD_DOWN to "ArrowDown",
        Android.DPAD_LEFT to "ArrowLeft", Android.DPAD_RIGHT to "ArrowRight",
        Android.ENTER to "Enter", Android.NUMPAD_ENTER to "NumpadEnter", Android.SPACE to "Space",
        Android.SHIFT_LEFT to "ShiftLeft", Android.SHIFT_RIGHT to "ShiftRight",
        Android.CTRL_LEFT to "ControlLeft", Android.CTRL_RIGHT to "ControlRight",
        Android.ALT_LEFT to "AltLeft", Android.ALT_RIGHT to "AltRight",
        Android.META_LEFT to "MetaLeft", Android.META_RIGHT to "MetaRight",
        Android.ESCAPE to "Escape", Android.TAB to "Tab", Android.DEL to "Backspace",
        Android.FORWARD_DEL to "Delete", Android.INSERT to "Insert",
        Android.MOVE_HOME to "Home", Android.MOVE_END to "End",
        Android.PAGE_UP to "PageUp", Android.PAGE_DOWN to "PageDown",
        Android.CAPS_LOCK to "CapsLock",
        Android.MINUS to "Minus", Android.EQUALS to "Equal",
        Android.LEFT_BRACKET to "BracketLeft", Android.RIGHT_BRACKET to "BracketRight",
        Android.BACKSLASH to "Backslash", Android.SEMICOLON to "Semicolon",
        Android.APOSTROPHE to "Quote",
        Android.GRAVE to "Backquote", Android.COMMA to "Comma", Android.PERIOD to "Period",
        Android.SLASH to "Slash",
    )

    /**
     * A `KeyboardEvent.code` for people: `KeyZ` is "Z", `ArrowUp` "↑", `ShiftLeft` "Left Shift".
     */
    fun label(code: String): String = when {
        code.startsWith("Key") && code.length == 4 -> code.substring(3)
        code.startsWith("Digit") -> code.substring(5)
        code == "ArrowUp" -> "↑"
        code == "ArrowDown" -> "↓"
        code == "ArrowLeft" -> "←"
        code == "ArrowRight" -> "→"
        code.endsWith("Left") -> "Left " + code.removeSuffix("Left").replace("Control", "Ctrl")
        code.endsWith("Right") -> "Right " + code.removeSuffix("Right").replace("Control", "Ctrl")
        else -> code
    }

    /** `android.view.KeyEvent` constants. */
    object Android {
        const val BACK = 4
        const val DPAD_UP = 19
        const val DPAD_DOWN = 20
        const val DPAD_LEFT = 21
        const val DPAD_RIGHT = 22
        const val DIGIT_0 = 7
        const val DIGIT_9 = 16
        const val A = 29
        const val Z = 54
        const val COMMA = 55
        const val PERIOD = 56
        const val ALT_LEFT = 57
        const val ALT_RIGHT = 58
        const val SHIFT_LEFT = 59
        const val SHIFT_RIGHT = 60
        const val TAB = 61
        const val SPACE = 62
        const val ENTER = 66
        const val DEL = 67
        const val GRAVE = 68
        const val MINUS = 69
        const val EQUALS = 70
        const val LEFT_BRACKET = 71
        const val RIGHT_BRACKET = 72
        const val BACKSLASH = 73
        const val SEMICOLON = 74
        const val APOSTROPHE = 75
        const val SLASH = 76
        const val PAGE_UP = 92
        const val PAGE_DOWN = 93
        const val BUTTON_A = 96
        const val BUTTON_B = 97
        const val BUTTON_X = 99
        const val BUTTON_Y = 100
        const val BUTTON_L1 = 102
        const val BUTTON_R1 = 103
        const val BUTTON_L2 = 104
        const val BUTTON_R2 = 105
        const val BUTTON_THUMBL = 106
        const val BUTTON_THUMBR = 107
        const val BUTTON_START = 108
        const val BUTTON_SELECT = 109
        const val ESCAPE = 111
        const val FORWARD_DEL = 112
        const val CTRL_LEFT = 113
        const val CTRL_RIGHT = 114
        const val CAPS_LOCK = 115
        const val META_LEFT = 117
        const val META_RIGHT = 118
        const val MOVE_HOME = 122
        const val MOVE_END = 123
        const val INSERT = 124
        const val F1 = 131
        const val F12 = 142
        const val NUMPAD_0 = 144
        const val NUMPAD_9 = 153
        const val NUMPAD_ENTER = 160
    }
}

/**
 * Hotkeys, read after mapping from each port's RetroPad buttons: Select+R fast-forwards,
 * Select+L rewinds, Select+Start opens the menu. A combo's buttons are kept from the game while
 * it is held.
 */
object Hotkeys {
    data class Result(
        val ports: List<Int>,
        val fastForward: Boolean,
        val rewind: Boolean,
        val menu: Boolean,
    )

    fun apply(ports: List<Int>): Result {
        val masked = ports.toIntArray()
        val found = applyInPlace(masked)
        return Result(
            masked.toList(),
            found and FAST_FORWARD != 0,
            found and REWIND != 0,
            found and MENU != 0,
        )
    }

    /** What [applyInPlace] found held, as bits. */
    const val FAST_FORWARD = 1
    const val REWIND = 2
    const val MENU = 4

    /**
     * [apply] without allocating, for the input pump: takes the combos out of [ports] where they
     * are, and returns the hotkeys found ([FAST_FORWARD], [REWIND], [MENU]).
     */
    fun applyInPlace(ports: IntArray): Int {
        var found = 0
        for (i in ports.indices) {
            val state = ports[i]
            if (state and Button.SELECT.bit == 0) continue
            var mask = 0
            if (state and Button.R.bit != 0) {
                found = found or FAST_FORWARD
                mask = mask or Button.SELECT.bit or Button.R.bit
            }
            if (state and Button.L.bit != 0) {
                found = found or REWIND
                mask = mask or Button.SELECT.bit or Button.L.bit
            }
            if (state and Button.START.bit != 0) {
                found = found or MENU
                mask = mask or Button.SELECT.bit or Button.START.bit
            }
            ports[i] = state and mask.inv()
        }
        return found
    }
}

/**
 * Which player each controller is. A new controller takes the lowest free player, in the order
 * controllers connect; a disconnected one frees its player. Players are ports 0-3 (shown 1-4).
 * Not thread-safe: [InputMixer] guards it.
 */
class Players(private val count: Int = Protocol.MAX_PORTS) {
    private val byDevice = LinkedHashMap<Int, Int?>()

    /** The device's player (its existing one if already connected); null when all are taken. */
    fun connect(device: Int): Int? {
        if (device in byDevice) return byDevice[device]
        val taken = byDevice.values.filterNotNull().toSet()
        val port = (0 until count).firstOrNull { it !in taken }
        byDevice[device] = port
        return port
    }

    fun disconnect(device: Int) {
        byDevice.remove(device)
    }

    /**
     * Moves a connected device to [port], for this session only. A player is never two devices:
     * whoever had [port] takes the moved device's old player (or none, if it had none). Returns
     * the device that was swapped, if any.
     */
    fun assign(device: Int, port: Int): Int? {
        require(port in 0 until count) { "no player ${port + 1}" }
        if (device !in byDevice) return null
        val old = byDevice[device]
        val holder = byDevice.entries.firstOrNull { it.key != device && it.value == port }?.key
        if (holder != null) byDevice[holder] = old
        byDevice[device] = port
        return holder
    }

    /** The device on [port], if any. */
    fun holder(port: Int): Int? = byDevice.entries.firstOrNull { it.value == port }?.key

    fun port(device: Int): Int? = byDevice[device]

    val devices: List<Int> get() = byDevice.keys.toList()
}

/** The left stick (or a hat) as D-pad bits: past half-way on an axis presses that direction. */
fun dpadBits(x: Float, y: Float): Int {
    var state = 0
    if (x < -0.5f) state = state or Button.LEFT.bit
    if (x > 0.5f) state = state or Button.RIGHT.bit
    if (y < -0.5f) state = state or Button.UP.bit
    if (y > 0.5f) state = state or Button.DOWN.bit
    return state
}

/**
 * The inputs a controller's axes are pressing: the hat as the D-pad, the analog triggers as
 * `l2`/`r2`, and the sticks' directions past half-way (`ls_left` …).
 */
fun axisInputs(
    hatX: Float,
    hatY: Float,
    leftTrigger: Float,
    rightTrigger: Float,
    lx: Float = 0f,
    ly: Float = 0f,
    rx: Float = 0f,
    ry: Float = 0f,
): Set<String> {
    // Most motion events hold nothing over the line (a stick drifting near centre): nothing made.
    if (abs(hatX) <= 0.5f && abs(hatY) <= 0.5f && leftTrigger <= 0.5f && rightTrigger <= 0.5f &&
        abs(lx) <= 0.5f && abs(ly) <= 0.5f && abs(rx) <= 0.5f && abs(ry) <= 0.5f
    ) {
        return emptySet()
    }
    return heldAxes(hatX, hatY, leftTrigger, rightTrigger, lx, ly, rx, ry)
}

private fun heldAxes(
    hatX: Float,
    hatY: Float,
    leftTrigger: Float,
    rightTrigger: Float,
    lx: Float,
    ly: Float,
    rx: Float,
    ry: Float,
): Set<String> = buildSet {
    if (lx < -0.5f) add("ls_left")
    if (lx > 0.5f) add("ls_right")
    if (ly < -0.5f) add("ls_up")
    if (ly > 0.5f) add("ls_down")
    if (rx < -0.5f) add("rs_left")
    if (rx > 0.5f) add("rs_right")
    if (ry < -0.5f) add("rs_up")
    if (ry > 0.5f) add("rs_down")
    if (hatX < -0.5f) add("left")
    if (hatX > 0.5f) add("right")
    if (hatY < -0.5f) add("up")
    if (hatY > 0.5f) add("down")
    if (leftTrigger > 0.5f) add("l2")
    if (rightTrigger > 0.5f) add("r2")
}

/** Two devices on one port: each axis takes whichever is further from centre. */
fun mixAnalog(a: Protocol.Analog, b: Protocol.Analog): Protocol.Analog {
    // The usual case, a stick at rest: nothing to make.
    if (b.centred) return a
    if (a.centred) return b
    fun pick(x: Int, y: Int) = if (kotlin.math.abs(y) > kotlin.math.abs(x)) y else x
    return Protocol.Analog(
        pick(a.lx, b.lx),
        pick(a.ly, b.ly),
        pick(a.rx, b.rx),
        pick(a.ry, b.ry),
        pick(a.l2, b.l2),
        pick(a.r2, b.r2),
    )
}

/**
 * Whether the player needs on-screen controls: a touch screen and nothing else to play with.
 * Any controller or keyboard in [devices] (the connected ones) takes over from them.
 */
fun touchControlsWanted(touchscreen: Boolean, devices: List<InputDeviceInfo>): Boolean =
    touchscreen && devices.isEmpty()

/**
 * Whether a game has nothing to be played with, and the player says to connect a controller: no
 * controller or keyboard, and no touch screen for the on-screen controls. A TV remote never counts
 * ([Controllers.isRemote]): it cannot play a game reliably, and as a player it would hold the
 * first player's place when a real controller connects.
 */
fun controllerNeeded(touchscreen: Boolean, devices: List<InputDeviceInfo>): Boolean =
    !touchscreen && devices.isEmpty()

/** What the player says while [controllerNeeded]. */
object ControllerText {
    const val NEEDED = "Connect a game controller to play"
    const val NEEDED_HINT = "Pair one in your TV's Bluetooth settings, or plug one in."

    /** Asked before a game starts with nothing to play it with. */
    const val CONFIRM_TITLE = "No game controller connected"
    const val CONFIRM_BODY = "A controller is required for proper gameplay, please connect one"
    const val CONFIRM_CANCEL = "Cancel"
    const val CONFIRM_START = "Start anyway"
}

/** How a controller is connected, as the controllers screen says: null for one built in. */
enum class Connection(val label: String) {
    /** A cable, or a USB receiver (which Android cannot tell from one). */
    USB("USB"),
    BLUETOOTH("Bluetooth"),
}

data class InputDeviceInfo(
    /** Android's device ID; [InputMixer.KEYBOARD_DEVICE] for the keyboard(s). */
    val device: Int,
    val name: String,
    val model: ControllerModel,
    /** 0-3, or null when four players are already taken. */
    val port: Int?,
    /** USB or Bluetooth; null when not known (built in, or the keyboard). */
    val connection: Connection? = null,
) {
    val isKeyboard: Boolean get() = device == InputMixer.KEYBOARD_DEVICE
}

/**
 * Every device's RetroPad state, per player: each controller through its model's mapping into
 * its own port; the keyboard (all keyboards) through the keyboard mapping into its port (player
 * 1 unless reassigned); the touch controller into port 0. Thread-safe: input events arrive on
 * the main thread and the stream reads from another.
 */
class InputMixer {
    private class Pad(
        val name: String,
        val model: ControllerModel,
        val physical: String?,
        val connection: Connection?,
    ) {
        val held = HashSet<String>()
        var axes: Set<String> = emptySet()
        var stick = 0
        var analog = Protocol.Analog.CENTRED

        /** Its Back key, held as its Select ([padBack]). */
        var back = false

        /** Inputs, D-pad bits and Back pressed since the pump last read ([read]). */
        val pressed = HashSet<String>()
        var stickPressed = 0
        var backPressed = false

        fun clearPressed() {
            if (pressed.isNotEmpty()) pressed.clear()
            stickPressed = 0
            backPressed = false
        }
    }

    data class Reading(
        /** One RetroPad state per port (always [Protocol.MAX_PORTS]), hotkey combos removed. */
        val ports: List<Int>,
        val analog: List<Protocol.Analog>,
        /** Ports in use: the highest player any device is on, plus one. */
        val count: Int,
        val fastForward: Boolean,
        val rewind: Boolean,
        val menu: Boolean,
    )

    private val lock = Any()
    private val pads = LinkedHashMap<Int, Pad>()
    private val players = Players()
    private val mappings = HashMap<String, Mapping>()
    private val sources = HashMap<String, String>()
    private val keys = HashSet<String>()
    private var touch = 0

    /** Keys and touch buttons pressed since the pump last read ([read]). */
    private val keysPressed = HashSet<String>()
    private var touchPressed = 0
    private var keyboardPresent = false
    private var keyboardPort = 0
    private val keyboardModel = ControllerModel(Controllers.KEYBOARD, Family.GENERIC)

    /** The game reads analog sticks: the left stick no longer doubles as the D-pad. */
    @Volatile var analogSticks = false

    /**
     * Connects a controller (again: no change); returns its player. [physical] names the
     * physical controller (Android's `InputDevice.descriptor`): one that comes back under a new
     * device ID (a Bluetooth pad reconnecting before its old ID was removed) replaces its old
     * self, on its old player, rather than leaving the old one holding whatever it last pressed.
     */
    fun connect(
        device: Int,
        name: String,
        model: ControllerModel,
        physical: String? = null,
        connection: Connection? = null,
    ): Int? = synchronized(lock) {
        if (device in pads) return@synchronized players.connect(device)
        val stale = physical?.let { key ->
            pads.entries.firstOrNull { it.value.physical == key }?.key
        }
        val oldPort = stale?.let(players::port)
        if (stale != null) {
            pads.remove(stale)
            players.disconnect(stale)
        }
        pads[device] = Pad(name, model, physical, connection)
        val port = players.connect(device)
        if (oldPort != null && port != oldPort) players.assign(device, oldPort)
        players.port(device)
    }

    fun disconnect(device: Int) = synchronized(lock) {
        pads.remove(device)
        players.disconnect(device)
    }

    fun isPad(device: Int): Boolean = synchronized(lock) { device in pads }

    fun model(device: Int): ControllerModel? = synchronized(lock) {
        if (device == KEYBOARD_DEVICE) keyboardModel else pads[device]?.model
    }

    fun setKeyboardPresent(present: Boolean) = synchronized(lock) { keyboardPresent = present }

    /**
     * Moves a device (or the keyboard) to another player for this session, swapping with the
     * device that had it, so no player is ever two devices.
     */
    fun assign(device: Int, port: Int) = synchronized(lock) {
        require(port in 0 until Protocol.MAX_PORTS)
        if (device == KEYBOARD_DEVICE) {
            val old = keyboardPort
            keyboardPort = port
            // A controller on that player moves to the keyboard's old one, or the lowest free.
            players.holder(port)?.let { pad -> free(old, port)?.let { players.assign(pad, it) } }
        } else {
            val old = players.port(device)
            players.assign(device, port)
            // The keyboard on that player moves to the controller's old one, or the lowest free.
            if (keyboardPresent && keyboardPort == port) free(old, port)?.let { keyboardPort = it }
        }
    }

    /**
     * [preferred] if no controller holds it (and it is not [except]), else the lowest such player.
     */
    private fun free(preferred: Int?, except: Int): Int? {
        val ok = { p: Int -> p != except && players.holder(p) == null }
        return preferred?.takeIf(ok) ?: (0 until Protocol.MAX_PORTS).firstOrNull(ok)
    }

    /**
     * The mappings in force for this user (`controllerMappings`: theirs, else the server's
     * default), replacing whatever was loaded before. A model not listed uses the built-in
     * defaults.
     */
    fun setMappings(inForce: List<ControllerMapping>) = synchronized(lock) {
        mappings.clear()
        sources.clear()
        for (m in inForce) {
            mappings[m.controller] = Mapping.of(m.bindings)
            sources[m.controller] = m.source
        }
    }

    /** One model's mapping and where it comes from; null puts it on the built-in defaults. */
    fun setMapping(controllerId: String, mapping: Mapping?, source: String = MappingSource.USER) =
        synchronized(lock) {
            if (mapping == null) {
                mappings.remove(controllerId)
                sources.remove(controllerId)
            } else {
                mappings[controllerId] = mapping
                sources[controllerId] = source
            }
        }

    /** Where a model's mapping comes from (a [MappingSource]); null for the built-in defaults. */
    fun source(controllerId: String): String? = synchronized(lock) { sources[controllerId] }

    fun mapping(controllerId: String): Mapping = synchronized(lock) {
        mappings[controllerId] ?: Mapping.defaults(controllerId)
    }

    /** A controller input (`south`, `up` …) pressed or released. */
    fun pad(device: Int, input: String, down: Boolean) = synchronized(lock) {
        val pad = pads[device] ?: return@synchronized
        if (down) {
            if (pad.held.add(input)) pad.pressed += input
        } else {
            pad.held -= input
        }
    }

    /**
     * A controller's Back key pressed or released: its Select ([Keys.isPadBack]), held apart
     * from a `select` button, so a pad that has both keeps Select held while either is.
     */
    fun padBack(device: Int, down: Boolean) = synchronized(lock) {
        val pad = pads[device] ?: return@synchronized
        if (down && !pad.back) pad.backPressed = true
        pad.back = down
    }

    /**
     * A controller's sticks, triggers and hat. Returns whether the buttons they press changed
     * (the hat, a trigger or a stick's direction crossing its line), not merely the analog values.
     */
    fun padAxes(
        device: Int,
        axes: Set<String>,
        stickX: Float,
        stickY: Float,
        analog: Protocol.Analog,
    ): Boolean = synchronized(lock) {
        val pad = pads[device] ?: return@synchronized false
        val stick = dpadBits(stickX, stickY)
        val changed = axes != pad.axes || stick != pad.stick
        if (changed) {
            for (input in axes) if (input !in pad.axes) pad.pressed += input
            pad.stickPressed = pad.stickPressed or (stick and pad.stick.inv())
        }
        pad.axes = axes
        pad.stick = stick
        pad.analog = analog
        changed
    }

    /** A keyboard key, by `KeyboardEvent.code`, pressed or released. */
    fun key(code: String, down: Boolean) = synchronized(lock) {
        keyboardPresent = true
        if (down) {
            if (keys.add(code)) keysPressed += code
        } else {
            keys -= code
        }
    }

    /** Whether the keyboard mapping (or a hotkey) uses this key, so the game should get it. */
    fun keyUsed(code: String): Boolean =
        !Keys.bindable(code) || mapping(Controllers.KEYBOARD).button(code) != null

    fun touch(button: Button, down: Boolean) = synchronized(lock) {
        if (down) touchPressed = touchPressed or (button.bit and touch.inv())
        touch = if (down) touch or button.bit else touch and button.bit.inv()
    }

    /** Lets go of everything held (the game lost the input: menu, pause, quit). */
    fun release() = synchronized(lock) {
        for (pad in pads.values) {
            pad.held.clear()
            pad.axes = emptySet()
            pad.stick = 0
            pad.analog = Protocol.Analog.CENTRED
            pad.back = false
            pad.clearPressed()
        }
        keys.clear()
        keysPressed.clear()
        touch = 0
        touchPressed = 0
    }

    /**
     * The mixer's state, read into one [Snapshot] the reader keeps ([read] with it): the input
     * pump reads on every change and heartbeat, and allocates nothing to do so.
     */
    class Snapshot {
        val ports = IntArray(Protocol.MAX_PORTS)
        val analog = Array(Protocol.MAX_PORTS) { Protocol.Analog.CENTRED }
        var count = 1
        var fastForward = false
        var rewind = false
        var menu = false
    }

    fun read(): Reading {
        val s = Snapshot()
        read(s)
        return Reading(
            s.ports.toList(),
            s.analog.toList(),
            s.count,
            s.fastForward,
            s.rewind,
            s.menu,
        )
    }

    /**
     * Reads into [into], overwriting all of it. With [presses] (the input pump's read), every
     * button pressed since the last such read is in it too, even if already let go, and those
     * presses are then forgotten: the game reads once a frame, and a press and its release that
     * both land between two reads (the main thread late, a USB pad's reports queued) must still
     * reach it (docs/GAMEPLAY.md §4). Presses go through the mapping and hotkeys as held input.
     */
    fun read(into: Snapshot, presses: Boolean = false) = synchronized(lock) {
        val ports = into.ports
        val analog = into.analog
        ports.fill(0)
        analog.fill(Protocol.Analog.CENTRED)
        var count = 1
        ports[0] = if (presses) touch or touchPressed else touch
        for ((device, pad) in pads) {
            val port = players.port(device)
            if (port == null) {
                if (presses) pad.clearPressed()
                continue
            }
            val map = mappings[pad.model.id] ?: Mapping.PAD_DEFAULT
            var state = map.buttons(pad.held) or map.buttons(pad.axes)
            var stick = pad.stick
            var back = pad.back
            if (presses) {
                if (pad.pressed.isNotEmpty()) state = state or map.buttons(pad.pressed)
                stick = stick or pad.stickPressed
                back = back || pad.backPressed
                pad.clearPressed()
            }
            if (back) state = state or map.buttons(SELECT_INPUT)
            // Unbound, the left stick doubles as the D-pad (not on a system that reads the sticks).
            if (!analogSticks && !map.bindsLeftStick) state = state or stick
            ports[port] = ports[port] or state
            analog[port] = mixAnalog(analog[port], pad.analog)
            count = maxOf(count, port + 1)
        }
        if (keyboardPresent) {
            val map = mappings[Controllers.KEYBOARD] ?: Mapping.KEYBOARD_DEFAULT
            var state = map.buttons(keys)
            if (presses && keysPressed.isNotEmpty()) state = state or map.buttons(keysPressed)
            ports[keyboardPort] = ports[keyboardPort] or state
            count = maxOf(count, keyboardPort + 1)
        }
        if (presses) {
            keysPressed.clear()
            touchPressed = 0
        }
        val hot = Hotkeys.applyInPlace(ports)
        into.count = count
        into.fastForward = hot and Hotkeys.FAST_FORWARD != 0 || Keys.FAST_FORWARD in keys
        into.rewind = hot and Hotkeys.REWIND != 0 || Keys.REWIND in keys
        into.menu = hot and Hotkeys.MENU != 0
    }

    /** The keyboard (if any) first, then the controllers in the order they connected. */
    fun devices(): List<InputDeviceInfo> = synchronized(lock) {
        buildList {
            if (keyboardPresent) {
                add(InputDeviceInfo(KEYBOARD_DEVICE, "Keyboard", keyboardModel, keyboardPort))
            }
            for ((device, pad) in pads) {
                add(
                    InputDeviceInfo(
                        device,
                        pad.name,
                        pad.model,
                        players.port(device),
                        pad.connection,
                    ),
                )
            }
        }
    }

    companion object {
        /** The device ID [devices] gives the keyboard (Android's device IDs are never this). */
        const val KEYBOARD_DEVICE = Int.MIN_VALUE

        /** What a controller's Back key presses: its `select` input, through its mapping. */
        private val SELECT_INPUT = listOf("select")
    }
}

/**
 * Waiting for the input to bind to a button, on one device (docs/CONTROLLERS.md, "Remapping").
 * Fed the inputs [update] sees held and a clock: any other new input binds at once; the menu
 * Back input ([back]: `east` on a pad, `Escape` on a keyboard) cancels on a quick tap and binds
 * once held for [HOLD_MS]; home/guide cancels; [TIMEOUT_MS] without a new input cancels. Inputs
 * held when the wait starts are ignored until released.
 */
class RebindCapture(private val back: String, alreadyHeld: Set<String>, startMs: Long) {
    sealed interface Outcome {
        data object Waiting : Outcome
        data class Bind(val input: String) : Outcome
        data class Cancel(val timedOut: Boolean) : Outcome
    }

    private var ignored: Set<String> = alreadyHeld
    private var backSince: Long? = null
    private var lastInput = startMs

    /** [held]: the device's inputs held now; [guide]: home/guide was pressed. Call often. */
    fun update(held: Set<String>, nowMs: Long, guide: Boolean = false): Outcome {
        if (guide) return Outcome.Cancel(timedOut = false)
        ignored = ignored intersect held
        val fresh = held - ignored
        (fresh - back).firstOrNull()?.let { return Outcome.Bind(it) }
        val since = backSince
        when {
            back in fresh && since == null -> {
                backSince = nowMs
                lastInput = nowMs
            }

            back in fresh && since != null && nowMs - since >= HOLD_MS -> return Outcome.Bind(back)

            back !in fresh && since != null -> return Outcome.Cancel(timedOut = false)
        }
        if (backSince == null && nowMs - lastInput >= TIMEOUT_MS) {
            return Outcome.Cancel(timedOut = true)
        }
        return Outcome.Waiting
    }

    companion object {
        const val HOLD_MS = 1000L
        const val TIMEOUT_MS = 8000L

        /** The input that is the menu's Back on this kind of device. */
        fun backInput(controllerId: String) = if (controllerId ==
            Controllers.KEYBOARD
        ) {
            "Escape"
        } else {
            "east"
        }
    }
}

/** Which mapping a remap screen edits: the one for the game's system, or the every-system one. */
enum class MappingScope { SYSTEM, ALL }

/**
 * A user's mappings while playing one [system] (docs/CONTROLLERS.md, "Mappings"): those in force
 * on it (`controllerMappings(system:)`, which the game uses) and the every-system ones
 * (`controllerMappings` without a system), which the "All systems" scope edits.
 */
class MappingBook(val system: String) {
    @Volatile var forSystem: List<ControllerMapping> = emptyList()
        private set

    @Volatile var forAll: List<ControllerMapping> = emptyList()
        private set

    /** The `system` argument a scope saves and resets with. */
    fun systemArg(scope: MappingScope): String? = if (scope == MappingScope.SYSTEM) system else null

    /**
     * The mapping in force for a model in a scope, as the server sent it; null: built-in defaults.
     */
    fun entry(controllerId: String, scope: MappingScope): ControllerMapping? = (
        if (scope ==
            MappingScope.SYSTEM
        ) {
            forSystem
        } else {
            forAll
        }
        )
        .firstOrNull { it.controller == controllerId }

    fun mapping(controllerId: String, scope: MappingScope): Mapping =
        entry(controllerId, scope)?.let { Mapping.of(it.bindings) }
            ?: Mapping.defaults(controllerId)

    /** The user has a mapping of their own in exactly this scope, which a reset removes. */
    fun canReset(controllerId: String, scope: MappingScope): Boolean {
        val e = entry(controllerId, scope) ?: return false
        return e.source == MappingSource.USER &&
            (e.system != null) == (scope == MappingScope.SYSTEM)
    }

    /** Fetches both lists again (after a save or a reset, so the next layer applies). */
    suspend fun refresh(fetch: suspend (system: String?) -> List<ControllerMapping>) {
        forSystem = fetch(system)
        forAll = fetch(null)
    }

    /** Resets a model's mapping in a scope, then refetches. */
    suspend fun reset(
        controllerId: String,
        scope: MappingScope,
        reset: suspend (controller: String, system: String?) -> Boolean,
        fetch: suspend (system: String?) -> List<ControllerMapping>,
    ) {
        reset(controllerId, systemArg(scope))
        refresh(fetch)
    }

    companion object {
        /** Where a mapping in force comes from, for people. */
        fun sourceText(entry: ControllerMapping?): String = when {
            entry == null || entry.source != MappingSource.USER -> "Default"
            entry.system != null -> "Yours for this system"
            else -> "Yours for all systems"
        }
    }
}

/** The keys to light on both diagrams for one RetroPad button (docs/CONTROLLERS.md). */
data class Highlight(
    /** The system pad's key: the RetroPad button's name. */
    val systemKey: String,
    /** The controller pad's keys: every input mapped to the button. */
    val controllerKeys: Set<String>,
)

fun highlight(button: Button, mapping: Mapping): Highlight =
    Highlight(button.name, mapping.inputs(button).map(Controllers::diagramKey).toSet())

/** The part of a layout's canvas a diagram draws. */
data class Bounds(val x: Double, val y: Double, val w: Double, val h: Double)

/**
 * The bounding box of a layout's shapes plus [padding] canvas units, as the web client crops
 * it, so a flat pad (NES, Master System) does not float in empty space. The whole canvas when
 * the layout has no shapes.
 */
fun PadLayout.bounds(padding: Double = 3.0): Bounds {
    val rects =
        body.map { listOf(it.x, it.y, it.w, it.h) } + keys.map { listOf(it.x, it.y, it.w, it.h) }
    if (rects.isEmpty()) return Bounds(0.0, 0.0, width, height)
    val left = rects.minOf { it[0] } - padding
    val top = rects.minOf { it[1] } - padding
    val right = rects.maxOf { it[0] + it[2] } + padding
    val bottom = rects.maxOf { it[1] + it[3] } + padding
    return Bounds(left, top, right - left, bottom - top)
}

/** Fits a [width]×[height] layout into a box, centred: the scale and the offsets to draw at. */
data class Fit(val scale: Float, val dx: Float, val dy: Float) {
    companion object {
        fun of(width: Double, height: Double, boxWidth: Float, boxHeight: Float): Fit {
            if (width <= 0 || height <= 0) return Fit(1f, 0f, 0f)
            val scale = minOf(boxWidth / width.toFloat(), boxHeight / height.toFloat())
            return Fit(
                scale,
                (boxWidth - width.toFloat() * scale) / 2,
                (boxHeight - height.toFloat() * scale) / 2,
            )
        }
    }
}
