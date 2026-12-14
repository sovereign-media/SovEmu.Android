package media.sovereign.sovemu

import android.content.Context
import android.hardware.input.InputManager
import android.hardware.lights.Light
import android.hardware.lights.LightState
import android.hardware.lights.LightsRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.annotation.RequiresApi
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import media.sovereign.sovemu.core.Button
import media.sovereign.sovemu.core.Connection
import media.sovereign.sovemu.core.ControllerMapping
import media.sovereign.sovemu.core.ControllerModel
import media.sovereign.sovemu.core.Controllers
import media.sovereign.sovemu.core.Identify
import media.sovereign.sovemu.core.InputDeviceInfo
import media.sovereign.sovemu.core.InputMixer
import media.sovereign.sovemu.core.Keys
import media.sovereign.sovemu.core.LatencyCheck
import media.sovereign.sovemu.core.LatencyCheckDefaults
import media.sovereign.sovemu.core.Protocol
import media.sovereign.sovemu.core.RebindCapture
import media.sovereign.sovemu.core.UsbPadKind
import media.sovereign.sovemu.core.axisInputs

/**
 * Android's input devices, fed into an [InputMixer] (core): each controller is identified by
 * model (docs/CONTROLLERS.md), mapped through its user's mapping, and drives its own player's
 * port; keyboards share the keyboard mapping; the touch controller is player 1. The activity
 * feeds key and motion events in; the stream reads [read].
 *
 * A remap screen can [startCapture] the input to bind on one controller model instead.
 */
class Controller {
    val mixer = InputMixer()

    private val _devices = MutableStateFlow<List<InputDeviceInfo>>(emptyList())

    /** The connected keyboard and controllers, with their players, for the remap screen. */
    val devices: StateFlow<List<InputDeviceInfo>> = _devices.asStateFlow()

    private var inputManager: InputManager? = null
    private var usbManager: android.hardware.usb.UsbManager? = null

    /** Rumbles a USB pad the app reads itself ([connectUsb]); set by whoever reads them. */
    var usbRumble: ((device: Int, strength: Float) -> Boolean)? = null
    private val keyboards = HashSet<Int>()

    /** The game reads analog sticks (a 3D system): the left stick no longer drives the D-pad. */
    var analogSticks: Boolean
        get() = mixer.analogSticks
        set(value) {
            mixer.analogSticks = value
        }

    /**
     * Input goes to the game. False while the in-game menu or the remap screen is open, so the
     * system's focus navigation gets it instead; turning it off lets go of everything held.
     */
    @Volatile var toGame = true
        set(value) {
            if (!value) mixer.release()
            field = value
            menuHeld = false
            wake()
        }

    private val listener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = add(deviceId)
        override fun onInputDeviceRemoved(deviceId: Int) = remove(deviceId)
        override fun onInputDeviceChanged(deviceId: Int) {
            remove(deviceId)
            add(deviceId)
        }
    }

    /** Starts tracking devices; the ones already connected join in device-ID order. */
    fun start(context: Context) {
        val im = context.getSystemService(InputManager::class.java) ?: return
        inputManager = im
        usbManager = context.getSystemService(android.hardware.usb.UsbManager::class.java)
        im.registerInputDeviceListener(listener, Handler(Looper.getMainLooper()))
        for (id in InputDevice.getDeviceIds().sorted()) add(id)
    }

    fun stop() {
        inputManager?.unregisterInputDeviceListener(listener)
        inputManager = null
    }

    /**
     * A controller: a gamepad or joystick with A/B face buttons, and not a TV remote (remotes
     * often claim gamepad sources for their D-pad; theirs goes through the keyboard path, so a
     * real controller is player 1 without being moved).
     */
    private fun isPad(d: InputDevice): Boolean {
        if (d.isVirtual) return false
        if (!d.supportsSource(InputDevice.SOURCE_GAMEPAD) &&
            !d.supportsSource(InputDevice.SOURCE_JOYSTICK)
        ) {
            return false
        }
        val faceButtons = d.hasKeys(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B).all { it }
        return !Controllers.isRemote(d.name, d.vendorId, d.productId, faceButtons)
    }

    private fun isKeyboard(d: InputDevice): Boolean =
        !d.isVirtual && !isPad(d) && d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC

    private fun add(id: Int) {
        val d = InputDevice.getDevice(id) ?: return
        when {
            isPad(d) -> connectPad(id, d)

            isKeyboard(d) -> {
                keyboards += id
                mixer.setKeyboardPresent(true)
            }
        }
        publish()
    }

    private fun remove(id: Int) {
        if (mixer.isPad(id)) Log.i(TAG, "controller $id removed")
        mixer.disconnect(id)
        if (keyboards.remove(id) && keyboards.isEmpty()) mixer.setKeyboardPresent(false)
        publish()
    }

    private fun connectPad(id: Int, d: InputDevice) {
        val name = d.name ?: "Controller"
        val model = Controllers.identify(d.vendorId, d.productId, name)
        val port = mixer.connect(
            id,
            name,
            model,
            physical = d.descriptor,
            connection = connection(d),
        )
        Log.i(TAG, "controller $id ($name, ${model.id}) connected as player ${port?.plus(1)}")
        // A model docs/CONTROLLERS.md does not know yet: worth adding.
        if (model.id.startsWith(
                "pad:",
            )
        ) {
            ClientEvents.report("CONTROLLER_UNKNOWN", "$name → ${model.id}")
        }
    }

    /**
     * A device we did not see connect (or that hides its gamepad source) sends a pad button. One
     * Android no longer knows is not a controller: a pad that reconnects (Bluetooth) comes back
     * under a new ID, and the last events of its old one would otherwise add a nameless
     * "Controller" that nothing ever removes, in a player's seat.
     */
    private fun padDevice(id: Int, keyCode: Int): Boolean {
        if (mixer.isPad(id)) return true
        if (!KeyEvent.isGamepadButton(keyCode)) return false
        val d = InputDevice.getDevice(id) ?: return false
        if (!isPad(d)) return false
        connectPad(id, d)
        publish()
        return true
    }

    /**
     * How [d] is connected, for the controllers screen: USB when a device of its IDs is on USB
     * (a cable, or a receiver), Bluetooth when it is otherwise external (Android 10+ says), else
     * not known (built in, or older Android).
     */
    private fun connection(d: InputDevice): Connection? {
        val onUsb = usbManager?.deviceList?.values?.any {
            it.vendorId == d.vendorId && it.productId == d.productId
        } == true
        return when {
            onUsb -> Connection.USB
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && d.isExternal -> Connection.BLUETOOTH
            else -> null
        }
    }

    /**
     * A pad the app reads itself over USB (`UsbControllers`: one Android has no driver for), as
     * [id], a device ID of its own: its events then come in through [onKey] and [onMotion] as any
     * other pad's. Every Xbox-protocol pad is the Xbox model, whatever its IDs.
     */
    fun connectUsb(id: Int, name: String, kind: UsbPadKind) {
        val model = when (kind) {
            UsbPadKind.XBOX_360, UsbPadKind.XBOX_ONE -> ControllerModel(
                "xbox",
                media.sovereign.sovemu.core.Family.XBOX,
            )

            UsbPadKind.SWITCH_PRO -> ControllerModel(
                "switch-pro",
                media.sovereign.sovemu.core.Family.NINTENDO,
            )
        }
        val port = mixer.connect(id, name, model, physical = "usb:$id", connection = Connection.USB)
        Log.i(TAG, "USB controller $id ($name, ${model.id}) connected as player ${port?.plus(1)}")
        publish()
    }

    /** A USB pad ([connectUsb]) is gone. */
    fun disconnectUsb(id: Int) = remove(id)

    private fun publish() {
        _devices.value = mixer.devices()
    }

    /**
     * *Identify*: rumbles [device] and blinks its lights, once for each player number it is on
     * ([Identify]): player four's pad pulses four times. Rumble works from Android 9 (the
     * device's own vibrator before Android 12, its VibratorManager after); lights only from
     * Android 12, the first that lets an app drive a controller's (a DualSense's light bar, a
     * Switch Pro pad's player LEDs, which show the player's number while lit). An Xbox pad
     * over Bluetooth exposes no lights, so it rumbles. Returns whether it could do either.
     */
    fun identify(device: Int, scope: CoroutineScope): Boolean {
        val port = mixer.devices().firstOrNull { it.device == device }?.port
        val pulses = Identify.pulses(port)
        usbRumble?.let { rumble ->
            if (isUsb(device)) return rumbleUsb(device, pulses, rumble, scope)
        }
        val d = InputDevice.getDevice(device) ?: return false
        val rumbled = rumble(d, pulses)
        val blinked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            blink(d, pulses, (port ?: 0) + 1, scope)
        return rumbled || blinked
    }

    /** A USB pad's rumble, pulsed as Android's waveform pulses the others. */
    private fun rumbleUsb(
        device: Int,
        pulses: Int,
        rumble: (Int, Float) -> Boolean,
        scope: CoroutineScope,
    ): Boolean {
        if (!rumble(device, 0f)) return false
        scope.launch {
            repeat(pulses) {
                rumble(device, 1f)
                delay(Identify.RUMBLE_MS)
                rumble(device, 0f)
                delay(Identify.RUMBLE_GAP_MS)
            }
        }
        return true
    }

    /** One of the app's own USB pads ([connectUsb]): device IDs Android never gives. */
    private fun isUsb(device: Int) = device < 0 && device != InputMixer.KEYBOARD_DEVICE

    private fun rumble(d: InputDevice, pulses: Int): Boolean {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            d.vibratorManager.defaultVibrator
        } else {
            @Suppress("DEPRECATION") // The only way to a controller's vibrator before Android 12.
            d.vibrator
        }
        if (!vibrator.hasVibrator()) return false
        vibrator.vibrate(VibrationEffect.createWaveform(Identify.rumble(pulses), -1))
        return true
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun blink(d: InputDevice, pulses: Int, player: Int, scope: CoroutineScope): Boolean {
        val lights = d.lightsManager.lights.filter {
            it.hasRgbControl() || it.type == Light.LIGHT_TYPE_PLAYER_ID ||
                it.type == Light.LIGHT_TYPE_INPUT
        }
        if (lights.isEmpty()) return false
        scope.launch {
            val session = d.lightsManager.openSession()
            try {
                repeat(pulses) {
                    session.requestLights(lightsRequest(lights, player))
                    delay(Identify.BLINK_MS)
                    session.requestLights(lightsRequest(lights, null))
                    delay(Identify.BLINK_MS)
                }
            } finally {
                // Closing hands the lights back to the system (its own colour, player number).
                session.close()
            }
        }
        return true
    }

    /** The lights lit (showing [player] where they can), or dark when [player] is null. */
    @RequiresApi(Build.VERSION_CODES.S)
    private fun lightsRequest(lights: List<Light>, player: Int?): LightsRequest =
        LightsRequest.Builder().apply {
            for (light in lights) {
                val state = LightState.Builder()
                if (light.hasRgbControl()) {
                    state.setColor(
                        if (player != null) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(),
                    )
                }
                if (light.type == Light.LIGHT_TYPE_PLAYER_ID) state.setPlayerId(player ?: 0)
                addLight(light, state.build())
            }
        }.build()

    /** Moves a device (or [InputMixer.KEYBOARD_DEVICE]) to another player, for this session. */
    fun assign(device: Int, port: Int) {
        mixer.assign(device, port)
        publish()
        wake()
    }

    /** The mappings in force ([InputMixer.setMappings]), sent to the game at once. */
    fun setMappings(inForce: List<ControllerMapping>) {
        mixer.setMappings(inForce)
        wake()
    }

    /**
     * Told (at most once per wait) whenever anything the game is sent changes: a key, a stick, a
     * trigger or a touch button, the player a device is on, the mappings, input going to the game
     * or not. The stream's pump sleeps until then or its next heartbeat, so every change must
     * say so ([wake]); one that did not would wait for the heartbeat.
     */
    val changes = Channel<Unit>(Channel.CONFLATED)

    /** Wakes the stream's pump to look at the input now. */
    fun wake() {
        changes.trySend(Unit)
    }

    /**
     * When the input event behind the last change happened, on [android.os.SystemClock]'s
     * uptime clock (`KeyEvent.eventTime`, the clock acks are measured on): the pump stamps the
     * change with it, so the round trip includes the hop from the event to the pump.
     */
    @Volatile var changedAtMs = 0L
        private set

    /** Select+Start is held (after mapping), as last read; its press opens the menu. */
    private var menuHeld = false
    private val menuCheck = InputMixer.Snapshot()

    /**
     * An input changed at [atMs]: Select+Start's press asks for the menu, and the pump wakes.
     * Checked on every change of [buttons] (each key, the hat, a trigger or a stick crossing its
     * line), as it happens, so no press is missed; a stick merely moving costs no read.
     */
    private fun changed(atMs: Long, buttons: Boolean = true) {
        changedAtMs = atMs
        if (buttons) {
            mixer.read(menuCheck)
            if (menuCheck.menu && !menuHeld) requestMenu()
            menuHeld = menuCheck.menu
        }
        wake()
    }

    /** A key from any device while playing. Returns true if the game took it. */
    fun onKey(event: KeyEvent): Boolean = key(event).also { if (it) changed(event.eventTime) }

    private fun key(event: KeyEvent): Boolean {
        val down = when (event.action) {
            KeyEvent.ACTION_DOWN -> true
            KeyEvent.ACTION_UP -> false
            else -> return false
        }
        val id = event.deviceId
        // A pad's Back is its Select while playing; anyone else's opens the menu.
        if (Keys.isPadBack(event.keyCode, event.flags, mixer.isPad(id))) {
            mixer.padBack(id, down)
            return true
        }
        if (padDevice(id, event.keyCode)) {
            // BACK, the guide button and anything else unnamed stay the system's.
            val input = Keys.padInput(event.keyCode) ?: return false
            mixer.pad(id, input, down)
            return true
        }
        val code = Keys.keyboardCode(event.keyCode) ?: return false
        // An unbound key (Escape, say) falls through: Escape then works as Back (the menu).
        if (!mixer.keyUsed(code)) return false
        val wasPresent = _devices.value.any { it.isKeyboard }
        mixer.key(code, down)
        if (!wasPresent) publish()
        return true
    }

    /**
     * Sticks, triggers and the hat from a joystick. Returns true if consumed. Where Android
     * batches joystick motion to the display's frame (before Android 11, Fire OS 7 included, or
     * without unbuffered dispatch), one event carries the samples since the last as its history:
     * each is fed in, oldest first, so a hat or trigger tapped inside one frame is still a press.
     */
    fun onMotion(event: MotionEvent): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK)) return false
        val id = event.deviceId
        if (!mixer.isPad(id)) {
            val d = InputDevice.getDevice(id) ?: return false
            if (!isPad(d)) return false
            connectPad(id, d)
            publish()
        }
        var buttons = false
        for (h in 0 until event.historySize) buttons = sample(id, event, h) or buttons
        buttons = sample(id, event, CURRENT) or buttons
        changed(event.eventTime, buttons)
        return true
    }

    /** One of [e]'s samples ([CURRENT], or a historical one) into the mixer: whether it pressed. */
    private fun sample(id: Int, e: MotionEvent, pos: Int): Boolean {
        val sx = e.axis(MotionEvent.AXIS_X, pos)
        val sy = e.axis(MotionEvent.AXIS_Y, pos)
        val analog = Protocol.Analog(
            lx = stick(sx),
            ly = stick(sy),
            rx = stick(e.axis(MotionEvent.AXIS_Z, pos)),
            ry = stick(e.axis(MotionEvent.AXIS_RZ, pos)),
            l2 = trigger(leftTrigger(e, pos)),
            r2 = trigger(rightTrigger(e, pos)),
        )
        return mixer.padAxes(id, axes(e, pos), sx, sy, analog)
    }

    private fun MotionEvent.axis(axis: Int, pos: Int) =
        if (pos == CURRENT) getAxisValue(axis) else getHistoricalAxisValue(axis, pos)

    private fun leftTrigger(e: MotionEvent, pos: Int = CURRENT) =
        maxOf(e.axis(MotionEvent.AXIS_LTRIGGER, pos), e.axis(MotionEvent.AXIS_BRAKE, pos))
    private fun rightTrigger(e: MotionEvent, pos: Int = CURRENT) =
        maxOf(e.axis(MotionEvent.AXIS_RTRIGGER, pos), e.axis(MotionEvent.AXIS_GAS, pos))

    /**
     * The hat as `up`/`down`/`left`/`right`, the analog triggers as `l2`/`r2`. Asked of each
     * motion event twice (the remap screen's capture keeps what is held, then the game), which
     * costs a few comparisons: nothing is made unless something is over the line.
     */
    private fun axes(e: MotionEvent, pos: Int = CURRENT): Set<String> = axisInputs(
        e.axis(MotionEvent.AXIS_HAT_X, pos),
        e.axis(MotionEvent.AXIS_HAT_Y, pos),
        leftTrigger(e, pos),
        rightTrigger(e, pos),
        e.axis(MotionEvent.AXIS_X, pos),
        e.axis(MotionEvent.AXIS_Y, pos),
        e.axis(MotionEvent.AXIS_Z, pos),
        e.axis(MotionEvent.AXIS_RZ, pos),
    )

    fun setTouch(button: Button, pressed: Boolean) {
        mixer.touch(button, pressed)
        changed(now())
    }

    /**
     * The app lost its window (a system overlay, a notification panel, another app): Android
     * stops sending it events, so a held button's release would never arrive.
     */
    fun lostFocus() {
        Log.w(TAG, "window lost focus: releasing held input")
        mixer.release()
        menuHeld = false
        wake()
    }

    /** Lets go of everything (leaving the game). */
    fun clear() {
        cancelCapture()
        cancelLatencyCheck()
        mixer.release()
        toGame = true
    }

    /**
     * The controllers' state, into the reader's own [into], for the input pump: with every press
     * since its last read, even one already let go ([InputMixer.read]'s presses).
     */
    fun read(into: InputMixer.Snapshot) = mixer.read(into, presses = true)

    private val _menuRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /**
     * Asks for the in-game menu: the guide/home button, the touch controller's menu button, or
     * Select+Start's press. With Back, the ways out of a game.
     */
    val menuRequests: SharedFlow<Unit> = _menuRequests.asSharedFlow()

    fun requestMenu() {
        _menuRequests.tryEmit(Unit)
    }

    // --- Capturing an input for the remap screen ---------------------------------------------

    private class Capture(
        val model: ControllerModel,
        val machine: RebindCapture,
        val onInput: (String) -> Unit,
        val onCancel: (timedOut: Boolean) -> Unit,
        val onRejected: (String) -> Unit,
    )

    @Volatile private var capture: Capture? = null

    /**
     * Every device's held keys and axis inputs, tracked always so a capture knows what was already
     * held.
     */
    private val heldKeys = HashMap<Int, MutableSet<Int>>()
    private val heldAxes = HashMap<Int, Set<String>>()

    /** Keys whose press a capture consumed: their release is consumed too. */
    private val swallow = HashSet<Int>()
    private val main = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (capture == null) return
            evaluate()
            if (capture != null) main.postDelayed(this, 50)
        }
    }

    val capturing: Boolean get() = capture != null

    /**
     * Waits for the input to bind on a device of [model] (any keyboard, for the keyboard), as
     * docs/CONTROLLERS.md's "Remapping" says ([RebindCapture]): a new input binds; a tap of Back
     * (the pad's B/east, Escape) cancels and holding it 1 s binds it; home/guide, the system Back
     * or 8 s without input cancel. Callbacks run on the main thread.
     */
    fun startCapture(
        model: ControllerModel,
        onInput: (String) -> Unit,
        onCancel: (timedOut: Boolean) -> Unit,
        onRejected: (String) -> Unit,
    ) {
        val back = RebindCapture.backInput(model.id)
        capture =
            Capture(model, RebindCapture(back, held(model), now()), onInput, onCancel, onRejected)
        main.removeCallbacks(tick)
        main.postDelayed(tick, 50)
    }

    fun cancelCapture() {
        capture = null
        main.removeCallbacks(tick)
    }

    private fun now() = android.os.SystemClock.uptimeMillis()

    /**
     * The inputs held now on devices of [model]: bindable keyboard codes, or a pad's positional
     * inputs.
     */
    private fun held(model: ControllerModel): Set<String> = buildSet {
        for ((id, codes) in heldKeys) {
            val pad = mixer.isPad(id)
            if (model.id == Controllers.KEYBOARD) {
                if (!pad) codes.mapNotNull(Keys::keyboardCode).filter(Keys::bindable).forEach(::add)
            } else if (mixer.model(id)?.id == model.id) {
                codes.mapNotNull(Keys::padInput).forEach(::add)
            }
        }
        if (model.id != Controllers.KEYBOARD) {
            for ((id, axes) in heldAxes) if (mixer.model(id)?.id == model.id) addAll(axes)
        }
    }

    private fun evaluate(guide: Boolean = false) {
        val c = capture ?: return
        when (val outcome = c.machine.update(held(c.model), now(), guide)) {
            is RebindCapture.Outcome.Bind -> {
                cancelCapture()
                c.onInput(outcome.input)
            }

            is RebindCapture.Outcome.Cancel -> {
                cancelCapture()
                c.onCancel(outcome.timedOut)
            }

            RebindCapture.Outcome.Waiting -> {}
        }
    }

    /** Called first for every key event. Returns true if a capture (or its aftermath) took it. */
    fun captureKey(event: KeyEvent): Boolean {
        val id = event.deviceId
        when (event.action) {
            KeyEvent.ACTION_DOWN -> heldKeys.getOrPut(id) { HashSet() } += event.keyCode
            KeyEvent.ACTION_UP -> heldKeys[id]?.remove(event.keyCode)
        }
        val c = capture
        if (event.action == KeyEvent.ACTION_UP && swallow.remove(event.keyCode)) {
            if (c != null) evaluate()
            return true
        }
        if (c == null) return false
        if (event.action != KeyEvent.ACTION_DOWN) return true
        swallow += event.keyCode
        if (event.repeatCount > 0) return true
        // The system's own Back (a phone's gesture or a pad's Back button) always cancels.
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            cancelCapture()
            c.onCancel(false)
            return true
        }
        val keyboard = c.model.id == Controllers.KEYBOARD
        val pad = mixer.isPad(id) || KeyEvent.isGamepadButton(event.keyCode)
        if (keyboard && !pad) {
            val code = Keys.keyboardCode(event.keyCode)
            when {
                code == null -> c.onRejected("That key can't be bound")

                !Keys.bindable(
                    code,
                ) -> c.onRejected(
                    "$code is the " +
                        "${if (code == Keys.FAST_FORWARD) "fast-forward" else "rewind"} key",
                )
            }
        }
        val guide =
            !keyboard && event.keyCode == KeyEvent.KEYCODE_BUTTON_MODE &&
                mixer.model(id)?.id == c.model.id
        evaluate(guide)
        return true
    }

    /**
     * Called first for every motion event: a pad's trigger or hat can be captured too, and a
     * controller being checked ([startLatencyCheck]) gives its reports to the check alone.
     */
    fun captureMotion(event: MotionEvent): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK)) return false
        latency?.let { run ->
            if (event.deviceId == run.device) {
                // Android batches a joystick's reports into one event: each keeps its own time.
                for (i in 0 until event.historySize) run.check.add(event.getHistoricalEventTime(i))
                run.check.add(event.eventTime, now() - event.eventTime)
                return true
            }
        }
        heldAxes[event.deviceId] = axes(event)
        if (capture == null) return false
        evaluate()
        return true
    }

    // --- Checking a controller's report rate ---------------------------------------------------

    private class LatencyRun(
        val device: Int,
        val startedMs: Long,
        val onDone: (LatencyCheck.Result?) -> Unit,
    ) {
        val check = LatencyCheck()
    }

    @Volatile private var latency: LatencyRun? = null
    private val latencyTick = object : Runnable {
        override fun run() {
            val run = latency ?: return
            val now = now()
            val waitedTooLong = run.check.startedAtMs == null &&
                now - run.startedMs >= LatencyCheckDefaults.START_TIMEOUT_MS
            if (run.check.done(now) || waitedTooLong) {
                latency = null
                run.onDone(run.check.result())
            } else {
                main.postDelayed(this, LATENCY_TICK_MS)
            }
        }
    }

    /**
     * Whether [device] has an analog stick or trigger: only those report continuously while
     * moved, which is what [startLatencyCheck] times.
     */
    fun hasAnalog(device: Int): Boolean {
        // Every pad the app reads over USB has two sticks.
        if (isUsb(device)) return true
        val d = InputDevice.getDevice(device) ?: return false
        return ANALOG_AXES.any { d.getMotionRange(it, InputDevice.SOURCE_JOYSTICK) != null }
    }

    /**
     * Times how often [device] reports while its stick is moved ([LatencyCheck]): its motion
     * events go to the check alone until it ends, 3 s after the first or after 10 s without one.
     * [onDone] runs on the main thread, with null when there was too little movement to tell.
     */
    fun startLatencyCheck(device: Int, onDone: (LatencyCheck.Result?) -> Unit) {
        latency = LatencyRun(device, now(), onDone)
        main.removeCallbacks(latencyTick)
        main.postDelayed(latencyTick, LATENCY_TICK_MS)
    }

    fun cancelLatencyCheck() {
        latency = null
        main.removeCallbacks(latencyTick)
    }

    companion object {
        private const val TAG = "SovEmu.Input"
        private const val LATENCY_TICK_MS = 100L

        /** A motion event's current sample, as against one of its historical ones. */
        private const val CURRENT = -1

        /** The axes of sticks and analog triggers (not the hat, which is the D-pad). */
        private val ANALOG_AXES = intArrayOf(
            MotionEvent.AXIS_X,
            MotionEvent.AXIS_Y,
            MotionEvent.AXIS_Z,
            MotionEvent.AXIS_RZ,
            MotionEvent.AXIS_LTRIGGER,
            MotionEvent.AXIS_RTRIGGER,
            MotionEvent.AXIS_GAS,
            MotionEvent.AXIS_BRAKE,
        )
        private const val DEADZONE = 0.15f

        /** A stick axis (−1..1) in libretro's range, with the dead zone taken out. */
        fun stick(v: Float): Int {
            val m = abs(v)
            if (m < DEADZONE) return 0
            val scaled = ((m - DEADZONE) / (1 - DEADZONE)).coerceAtMost(1f)
            return (sign(v) * scaled * 32767).roundToInt()
        }

        fun trigger(v: Float): Int = (v.coerceIn(0f, 1f) * 32767).roundToInt()
    }
}
