package media.sovereign.sovemu

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import androidx.core.content.ContextCompat
import media.sovereign.sovemu.core.UsbInterfaceId
import media.sovereign.sovemu.core.UsbPadKind
import media.sovereign.sovemu.core.UsbPadState
import media.sovereign.sovemu.core.UsbPads

/**
 * Wired controllers the app reads itself over USB ([UsbPads]): an Xbox 360 pad or a copy of
 * one, an Xbox One or Series pad, a Switch Pro Controller. Fire OS has no driver for them (its
 * kernel is built without joystick support), so it sees them on USB and never makes them input
 * devices. Each one found, attached now or already, is asked permission for (Android's dialog,
 * once per device, or never again once *Always* is ticked on the dialog its attaching opens),
 * claimed, started, and read on a thread of its own. Its state goes to [sink] on the main thread,
 * under a device ID of its own, negative so it is never one of Android's.
 */
class UsbControllers(private val context: Context, private val sink: Sink) {
    interface Sink {
        fun connected(id: Int, name: String, kind: UsbPadKind)

        /** [atMs]: when its report was read off USB, on the uptime clock (an event's time). */
        fun changed(id: Int, state: UsbPadState, atMs: Long)
        fun disconnected(id: Int)
    }

    private val usb = context.getSystemService(UsbManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val open = HashMap<Int, Reader>()
    private var started = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = intent.usbDevice() ?: return
            when (intent.action) {
                // After a moment: the kernel's own driver, if it has one, makes it an input
                // device first, and then it is the system's.
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> main.postDelayed({
                    consider(device)
                }, SETTLE_MS)

                UsbManager.ACTION_USB_DEVICE_DETACHED -> close(device)

                PERMISSION -> if (intent.getBooleanExtra(
                        UsbManager.EXTRA_PERMISSION_GRANTED,
                        false,
                    )
                ) {
                    consider(device)
                } else {
                    Log.i(TAG, "USB controller ${device.productName}: permission refused")
                }
            }
        }
    }

    fun start() {
        if (usb == null || started) return
        started = true
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(PERMISSION)
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        for (device in usb.deviceList.values) consider(device)
    }

    fun stop() {
        if (!started) return
        started = false
        context.unregisterReceiver(receiver)
        for (reader in open.values.toList()) reader.close()
        open.clear()
    }

    /** Rumbles pad [id] at [strength] (0 stops it); false if it has no rumble here. */
    fun rumble(id: Int, strength: Float): Boolean = open[id]?.rumble(strength) ?: false

    /** Whether [id] is one of these pads. */
    fun owns(id: Int): Boolean = id in open

    /**
     * A device that is a pad here: opened if it may be, else asked for. Not one the system
     * already reads (an input device of its IDs): a phone's kernel has the Xbox driver, a Fire
     * TV's has Nintendo's, and their own is the better for it (their rumble, their lights).
     */
    private fun consider(device: UsbDevice) {
        val usb = usb ?: return
        val kind = kindOf(device) ?: return
        if (idOf(device) in open || !started) return
        if (systemReads(device)) {
            Log.i(TAG, "USB controller ${device.productName}: the system reads it")
            return
        }
        if (!usb.hasPermission(device)) {
            val intent = Intent(PERMISSION).setPackage(context.packageName)
            val flags = if (Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.S
            ) {
                PendingIntent.FLAG_MUTABLE
            } else {
                0
            }
            usb.requestPermission(
                device,
                PendingIntent.getBroadcast(context, device.deviceId, intent, flags),
            )
            return
        }
        val reader = Reader.open(usb, device, kind) ?: return
        val id = idOf(device)
        open[id] = reader
        val name = device.productName?.takeIf { it.isNotBlank() } ?: kind.title
        Log.i(TAG, "USB controller $name (${kind.name}) opened as $id")
        sink.connected(id, name, kind)
        reader.start { state, at ->
            main.post {
                if (open[id] ===
                    reader
                ) {
                    sink.changed(id, state, at)
                }
            }
        }
    }

    private fun systemReads(device: UsbDevice): Boolean = InputDevice.getDeviceIds().any { id ->
        val d = InputDevice.getDevice(id) ?: return@any false
        !d.isVirtual && d.vendorId == device.vendorId && d.productId == device.productId &&
            (
                d.supportsSource(InputDevice.SOURCE_GAMEPAD) ||
                    d.supportsSource(InputDevice.SOURCE_JOYSTICK)
                )
    }

    private fun close(device: UsbDevice) {
        val id = idOf(device)
        val reader = open.remove(id) ?: return
        reader.close()
        sink.disconnected(id)
    }

    /** One pad: its connection, the interface claimed and its two endpoints. */
    private class Reader(
        private val connection: UsbDeviceConnection,
        private val iface: UsbInterface,
        private val input: UsbEndpoint,
        private val output: UsbEndpoint?,
        private val kind: UsbPadKind,
    ) {
        @Volatile private var running = true
        private var thread: Thread? = null
        private var sequence = 2

        fun start(onState: (UsbPadState, Long) -> Unit) {
            thread = Thread({ run(onState) }, "usb-pad").apply {
                priority = Thread.MAX_PRIORITY
                start()
            }
        }

        private fun run(onState: (UsbPadState, Long) -> Unit) {
            for (packet in UsbPads.start(kind)) {
                send(packet)
                // A Switch Pro pad answers each step of its handshake before it takes the next.
                Thread.sleep(START_GAP_MS)
            }
            val buffer = ByteArray(maxOf(64, input.maxPacketSize))
            var state = UsbPadState()
            while (running) {
                val n = connection.bulkTransfer(input, buffer, buffer.size, READ_TIMEOUT_MS)
                // The report's own time, as Android stamps a real pad's events as they arrive.
                val at = SystemClock.uptimeMillis()
                if (n < 0) {
                    // A timeout, or a pad just pulled out (each read then fails at once, until
                    // its detaching closes this): not a spin either way.
                    Thread.sleep(ERROR_PAUSE_MS)
                    continue
                }
                if (n == 0) continue
                if (kind == UsbPadKind.XBOX_ONE && UsbPads.gipNeedsAck(buffer, n)) {
                    send(UsbPads.gipAck(buffer))
                }
                val next = UsbPads.read(kind, buffer, n, state) ?: continue
                if (next != state) {
                    state = next
                    onState(next, at)
                }
            }
        }

        fun rumble(strength: Float): Boolean {
            val packet = UsbPads.rumble(kind, strength, sequence++) ?: return false
            return send(packet)
        }

        private fun send(packet: ByteArray): Boolean {
            val out = output ?: return false
            return connection.bulkTransfer(out, packet, packet.size, WRITE_TIMEOUT_MS) >= 0
        }

        fun close() {
            running = false
            thread?.join(READ_TIMEOUT_MS * 2L)
            connection.releaseInterface(iface)
            connection.close()
        }

        companion object {
            fun open(usb: UsbManager, device: UsbDevice, kind: UsbPadKind): Reader? {
                val iface = (0 until device.interfaceCount).map(device::getInterface)
                    .firstOrNull { UsbPads.isPadInterface(kind, it.id()) } ?: return null
                val endpoints = (0 until iface.endpointCount).map(iface::getEndpoint)
                    .filter { it.type == UsbConstants.USB_ENDPOINT_XFER_INT }
                val input =
                    endpoints.firstOrNull { it.direction == UsbConstants.USB_DIR_IN } ?: return null
                val output = endpoints.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }
                val connection = usb.openDevice(device) ?: return null
                // Forced: a Switch Pro pad's HID interface is the kernel's until it is taken.
                if (!connection.claimInterface(iface, true)) {
                    connection.close()
                    Log.w(
                        TAG,
                        "USB controller ${device.productName}: could not claim its interface",
                    )
                    return null
                }
                return Reader(connection, iface, input, output, kind)
            }
        }
    }

    private companion object {
        const val TAG = "UsbControllers"
        const val PERMISSION = "media.sovereign.sovemu.USB_CONTROLLER_PERMISSION"
        const val READ_TIMEOUT_MS = 250
        const val WRITE_TIMEOUT_MS = 100
        const val START_GAP_MS = 30L
        const val SETTLE_MS = 1500L
        const val ERROR_PAUSE_MS = 10L

        /** A device ID never one of Android's (which are not negative), nor the keyboard's. */
        fun idOf(device: UsbDevice) = -1000 - device.deviceId

        fun kindOf(device: UsbDevice): UsbPadKind? = UsbPads.kind(
            device.vendorId,
            device.productId,
            (0 until device.interfaceCount).map { device.getInterface(it).id() },
        )

        fun UsbInterface.id() = UsbInterfaceId(interfaceClass, interfaceSubclass, interfaceProtocol)

        fun Intent.usbDevice(): UsbDevice? = if (Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.TIRAMISU
        ) {
            getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }
}
