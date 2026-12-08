package com.tvremote

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import java.util.concurrent.Executors

/**
 * Membuat HP berpura-pura menjadi perangkat Bluetooth HID (mouse + keyboard + tombol media).
 * Dengan begitu TV yang mendukung mouse/keyboard Bluetooth bisa dikendalikan tanpa tahu merknya.
 */
@SuppressLint("MissingPermission") // izin BLUETOOTH_CONNECT diminta di MainActivity sebelum kelas ini dipakai
class HidController(
    private val context: Context,
    private val onState: (registered: Boolean, connected: BluetoothDevice?) -> Unit,
) {
    companion object {
        const val ID_MOUSE = 1
        const val ID_KEYBOARD = 2
        const val ID_CONSUMER = 3

        // Usage Keyboard (HID Usage Tables, halaman 0x07)
        const val KEY_ENTER = 0x28
        const val KEY_ESC = 0x29
        const val KEY_BACKSPACE = 0x2A
        const val KEY_TAB = 0x2B
        const val KEY_SPACE = 0x2C
        const val KEY_RIGHT = 0x4F
        const val KEY_LEFT = 0x50
        const val KEY_DOWN = 0x51
        const val KEY_UP = 0x52

        // Usage Consumer (halaman 0x0C)
        const val C_VOL_UP = 0xE9
        const val C_VOL_DOWN = 0xEA
        const val C_MUTE = 0xE2
        const val C_PLAY_PAUSE = 0xCD
        const val C_HOME = 0x223
        const val C_BACK = 0x224

        private val DESCRIPTOR = intArrayOf(
            // Mouse (report 1): 3 tombol, X, Y, roda
            0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, ID_MOUSE,
            0x09, 0x01, 0xA1, 0x00,
            0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01, 0x81, 0x02,
            0x95, 0x01, 0x75, 0x05, 0x81, 0x03,
            0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06,
            0xC0, 0xC0,
            // Keyboard (report 2): modifier, reserved, 6 tombol
            0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, ID_KEYBOARD,
            0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
            0x95, 0x01, 0x75, 0x08, 0x81, 0x01,
            0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00,
            0xC0,
            // Consumer control (report 3): satu usage 16-bit
            0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x85, ID_CONSUMER,
            0x15, 0x00, 0x26, 0xFF, 0x03, 0x19, 0x00, 0x2A, 0xFF, 0x03, 0x75, 0x10, 0x95, 0x01, 0x81, 0x00,
            0xC0,
        ).map { it.toByte() }.toByteArray()
    }

    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    private val io = Executors.newSingleThreadExecutor()
    private var hid: BluetoothHidDevice? = null
    private var registered = false

    @Volatile
    var connected: BluetoothDevice? = null
        private set

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            this@HidController.registered = registered
            onState(registered, connected)
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            connected = if (state == BluetoothProfile.STATE_CONNECTED) device
            else if (connected?.address == device.address) null else connected
            onState(registered, connected)
        }
    }

    fun start() {
        val a = adapter ?: return
        a.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                val h = proxy as BluetoothHidDevice
                hid = h
                val sdp = BluetoothHidDeviceAppSdpSettings(
                    "TV Remote", "HP sebagai remote TV", "TvRemote",
                    BluetoothHidDevice.SUBCLASS1_COMBO, DESCRIPTOR,
                )
                h.registerApp(sdp, null, null, io, callback)
            }

            override fun onServiceDisconnected(profile: Int) {
                hid = null
                registered = false
                connected = null
                onState(false, null)
            }
        }, BluetoothProfile.HID_DEVICE)
    }

    fun stop() {
        hid?.let {
            it.unregisterApp()
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, it)
        }
        hid = null
        io.shutdown()
    }

    fun pairedDevices(): List<BluetoothDevice> = adapter?.bondedDevices?.toList().orEmpty()

    fun connect(device: BluetoothDevice) {
        hid?.connect(device)
    }

    fun disconnect() {
        connected?.let { hid?.disconnect(it) }
    }

    private fun send(id: Int, data: ByteArray) {
        val d = connected ?: return
        val h = hid ?: return
        io.execute { h.sendReport(d, id, data) }
    }

    // ---- Mouse ----
    fun mouseMove(dx: Int, dy: Int, wheel: Int = 0, buttons: Int = 0) {
        send(ID_MOUSE, byteArrayOf(buttons.toByte(), dx.coerceIn(-127, 127).toByte(), dy.coerceIn(-127, 127).toByte(), wheel.coerceIn(-127, 127).toByte()))
    }

    fun click(button: Int = 1) {
        send(ID_MOUSE, byteArrayOf(button.toByte(), 0, 0, 0))
        send(ID_MOUSE, byteArrayOf(0, 0, 0, 0))
    }

    // ---- Keyboard ----
    fun key(code: Int, modifier: Int = 0) {
        send(ID_KEYBOARD, byteArrayOf(modifier.toByte(), 0, code.toByte(), 0, 0, 0, 0, 0))
        send(ID_KEYBOARD, ByteArray(8))
    }

    fun type(text: String) {
        for (ch in text) {
            val (mod, code) = asciiToHid(ch) ?: continue
            key(code, mod)
        }
    }

    // ---- Consumer (volume, media, home, back) ----
    fun consumer(usage: Int) {
        send(ID_CONSUMER, byteArrayOf((usage and 0xFF).toByte(), (usage shr 8).toByte()))
        send(ID_CONSUMER, byteArrayOf(0, 0))
    }

    private fun asciiToHid(c: Char): Pair<Int, Int>? {
        val shift = 0x02
        return when (c) {
            in 'a'..'z' -> 0 to (0x04 + (c - 'a'))
            in 'A'..'Z' -> shift to (0x04 + (c - 'A'))
            in '1'..'9' -> 0 to (0x1E + (c - '1'))
            '0' -> 0 to 0x27
            ' ' -> 0 to KEY_SPACE
            '\n' -> 0 to KEY_ENTER
            '-' -> 0 to 0x2D
            '_' -> shift to 0x2D
            '=' -> 0 to 0x2E
            '+' -> shift to 0x2E
            '.' -> 0 to 0x37
            ',' -> 0 to 0x36
            '/' -> 0 to 0x38
            '?' -> shift to 0x38
            ':' -> shift to 0x33
            ';' -> 0 to 0x33
            '\'' -> 0 to 0x34
            '"' -> shift to 0x34
            '!' -> shift to 0x1E
            '@' -> shift to 0x1F
            '#' -> shift to 0x20
            else -> null
        }
    }
}
