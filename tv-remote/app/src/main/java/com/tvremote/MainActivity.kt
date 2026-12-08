package com.tvremote

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

@SuppressLint("MissingPermission") // izin dicek lewat ensurePermissions() sebelum Bluetooth dipakai
class MainActivity : Activity() {
    private var hid: HidController? = null
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(buildUi())

        if (BluetoothAdapter.getDefaultAdapter() == null) {
            status.text = "HP ini tidak punya Bluetooth"
            return
        }
        ensurePermissions()
    }

    override fun onDestroy() {
        hid?.stop()
        super.onDestroy()
    }

    // ---------- Izin & mulai ----------
    private fun ensurePermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            val need = listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
                .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (need.isNotEmpty()) {
                requestPermissions(need.toTypedArray(), 1)
                return
            }
        }
        startHid()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) startHid()
        else status.text = "Izin Bluetooth ditolak. Aktifkan lewat Pengaturan > Aplikasi > TV Remote."
    }

    private fun startHid() {
        if (BluetoothAdapter.getDefaultAdapter()?.isEnabled != true) {
            status.text = "Nyalakan Bluetooth dulu, lalu buka ulang aplikasi."
            return
        }
        val c = HidController(this) { registered, device ->
            runOnUiThread {
                status.text = when {
                    device != null -> "Tersambung ke ${device.name ?: device.address}"
                    registered -> "Siap. Tekan \"Sambungkan\" dan pilih TV."
                    else -> "Menyiapkan Bluetooth…"
                }
            }
        }
        hid = c
        c.start()
        // Tambahkan trackpad setelah HID siap
        trackpadHolder.addView(TrackpadView(this, c), LinearLayout.LayoutParams(-1, -1))
    }

    // ---------- Pairing / koneksi ----------
    private fun showDevices() {
        val c = hid ?: return
        val devices = c.pairedDevices()
        if (devices.isEmpty()) {
            AlertDialog.Builder(this)
                .setMessage("Belum ada perangkat yang dipasangkan. Tekan \"Pairing\", lalu cari HP ini dari menu Bluetooth di TV.")
                .setPositiveButton("OK", null).show()
            return
        }
        val names = devices.map { it.name ?: it.address }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Pilih TV")
            .setItems(names) { _, i -> c.connect(devices[i]) }
            .show()
    }

    private fun makeDiscoverable() {
        val i = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
            .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
        startActivity(i)
        Toast.makeText(this, "Di TV: Pengaturan > Bluetooth > cari perangkat, pilih HP ini", Toast.LENGTH_LONG).show()
    }

    // ---------- UI (dibuat lewat kode, tanpa XML) ----------
    private lateinit var trackpadHolder: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun btn(label: String, weight: Float = 1f, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            minWidth = 0
            minimumWidth = 0
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(0, dp(48), weight).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
        }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        views.forEach { addView(it) }
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(dp(8), dp(12), dp(8), dp(8))
        }

        status = TextView(this).apply {
            text = "Menyiapkan…"
            textSize = 14f
            setTextColor(Color.parseColor("#2B3445"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(4))
        }
        root.addView(status)

        root.addView(row(
            btn("1. Pairing") { makeDiscoverable() },
            btn("2. Sambungkan") { showDevices() },
            btn("Putus") { hid?.disconnect() },
        ))

        trackpadHolder = LinearLayout(this)
        root.addView(trackpadHolder, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(0, dp(6), 0, dp(6)) })

        fun key(code: Int) = { hid?.key(code); Unit }
        fun media(usage: Int) = { hid?.consumer(usage); Unit }

        root.addView(row(
            btn("◀", 1f, key(HidController.KEY_LEFT)),
            btn("▲", 1f, key(HidController.KEY_UP)),
            btn("▼", 1f, key(HidController.KEY_DOWN)),
            btn("▶", 1f, key(HidController.KEY_RIGHT)),
            btn("OK", 1.4f, key(HidController.KEY_ENTER)),
        ))
        root.addView(row(
            btn("Back", 1f, media(HidController.C_BACK)),
            btn("Home", 1f, media(HidController.C_HOME)),
            btn("Vol −", 1f, media(HidController.C_VOL_DOWN)),
            btn("Vol +", 1f, media(HidController.C_VOL_UP)),
            btn("Mute", 1f, media(HidController.C_MUTE)),
            btn("⏯", 1f, media(HidController.C_PLAY_PAUSE)),
        ))

        val input = EditText(this).apply {
            hint = "Ketik di TV…"
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEND
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
        }
        val send = {
            val t = input.text.toString()
            if (t.isNotEmpty()) {
                hid?.type(t)
                input.setText("")
            }
        }
        input.setOnEditorActionListener { _, id, ev ->
            if (id == EditorInfo.IME_ACTION_SEND || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { send(); true } else false
        }
        root.addView(row(
            input,
            btn("Kirim", 0.5f) { send() },
            btn("⌫", 0.35f, key(HidController.KEY_BACKSPACE)),
        ))
        return root
    }
}
