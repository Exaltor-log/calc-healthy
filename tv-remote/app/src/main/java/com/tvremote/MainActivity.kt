package com.tvremote

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

@SuppressLint("MissingPermission") // izin dicek lewat ensurePermissions() sebelum Bluetooth dipakai
class MainActivity : Activity() {
    private var hid: HidController? = null
    private lateinit var status: TextView
    private lateinit var info: TextView
    private lateinit var trackpadHolder: LinearLayout
    private val btAdapter: BluetoothAdapter? get() = BluetoothAdapter.getDefaultAdapter()

    // pencarian dari sisi HP
    private val foundDevices = mutableListOf<BluetoothDevice>()
    private val foundLabels = mutableListOf<String>()
    private var foundAdapter: ArrayAdapter<String>? = null
    private var scanDialog: AlertDialog? = null
    private var pendingBond: BluetoothDevice? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                BluetoothAdapter.ACTION_SCAN_MODE_CHANGED -> refreshInfo()
                BluetoothDevice.ACTION_FOUND -> deviceOf(i)?.let { addFound(it) }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val d = deviceOf(i) ?: return
                    if (d.address != pendingBond?.address) return
                    when (i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
                        BluetoothDevice.BOND_BONDED -> {
                            pendingBond = null
                            toast("Berhasil dipasangkan, menyambung…")
                            hid?.connect(d)
                        }
                        BluetoothDevice.BOND_NONE -> {
                            pendingBond = null
                            toast("Pairing gagal atau ditolak di TV")
                        }
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(buildUi())

        if (btAdapter == null) {
            status.text = "HP ini tidak punya Bluetooth"
            return
        }
        val f = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_SCAN_MODE_CHANGED)
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, f, Context.RECEIVER_EXPORTED)
        else registerReceiver(receiver, f)
        ensurePermissions()
    }

    override fun onResume() {
        super.onResume()
        refreshInfo()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(receiver) }
        if (hasPermissions()) btAdapter?.cancelDiscovery()
        hid?.stop()
        super.onDestroy()
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    @Suppress("DEPRECATION")
    private fun deviceOf(i: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        else i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)

    // ---------- Izin & mulai ----------
    private fun neededPermissions(): List<String> =
        if (Build.VERSION.SDK_INT >= 31)
            listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_SCAN)
        else listOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun hasPermissions() = neededPermissions().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun ensurePermissions() {
        val missing = neededPermissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), 1)
            return
        }
        startHid()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (hasPermissions()) startHid()
        else status.text = "Izin Bluetooth ditolak. Aktifkan lewat Pengaturan > Aplikasi > TV Remote > Izin."
    }

    private fun startHid() {
        if (btAdapter?.isEnabled != true) {
            status.text = "Nyalakan Bluetooth dulu, lalu buka ulang aplikasi."
            return
        }
        if (hid != null) return
        val c = HidController(this) { registered, device ->
            runOnUiThread {
                status.text = when {
                    device != null -> "TERSAMBUNG ke ${device.name ?: device.address}"
                    registered -> "Bluetooth HID siap. Lanjut ke langkah 1."
                    else -> "Bluetooth HID belum aktif (menunggu sistem HP)…"
                }
            }
        }
        hid = c
        c.start()
        trackpadHolder.addView(TrackpadView(this, c), LinearLayout.LayoutParams(-1, -1))
        refreshInfo()
    }

    private fun refreshInfo() {
        val a = btAdapter
        if (a == null || !hasPermissions()) return
        val disc = a.scanMode == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE
        info.text = "Nama HP di TV: ${a.name}\nTerlihat oleh TV: ${if (disc) "YA" else "TIDAK (tekan tombol 1)"}"
        info.setTextColor(if (disc) Color.parseColor("#1B7F3B") else Color.parseColor("#B42318"))
    }

    // ---------- Pairing / koneksi ----------
    private fun makeDiscoverable() {
        if (hid == null) { toast("Tunggu dulu sampai Bluetooth HID aktif"); return }
        startActivity(
            Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300)
        )
        toast("Pilih \"Izinkan\". Lalu di TV buka Tambah aksesori dan cari nama HP ini.")
    }

    private fun showDevices() {
        val c = hid ?: return
        val devices = c.pairedDevices()
        if (devices.isEmpty()) {
            AlertDialog.Builder(this)
                .setMessage("Belum ada perangkat yang dipasangkan. Lakukan langkah 1, atau coba tombol \"Cari TV\".")
                .setPositiveButton("OK", null).show()
            return
        }
        val names = devices.map { it.name ?: it.address }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Pilih TV")
            .setItems(names) { _, i -> c.connect(devices[i]) }
            .show()
    }

    private fun addFound(d: BluetoothDevice) {
        if (foundDevices.any { it.address == d.address }) return
        foundDevices.add(d)
        foundLabels.add("${d.name ?: "(tanpa nama)"}  ·  ${d.address}")
        foundAdapter?.notifyDataSetChanged()
    }

    /** Pairing dari sisi HP: HP mencari TV, bukan sebaliknya. */
    private fun scanForTv() {
        val a = btAdapter ?: return
        if (hid == null) { toast("Tunggu dulu sampai Bluetooth HID aktif"); return }
        foundDevices.clear(); foundLabels.clear()
        foundAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, foundLabels)
        a.cancelDiscovery()
        val started = a.startDiscovery()
        scanDialog = AlertDialog.Builder(this)
            .setTitle(if (started) "Mencari perangkat… pilih TV" else "Pencarian gagal dimulai")
            .setMessage(if (started) null else "Pastikan Bluetooth menyala (dan di Android 10 ke bawah, Lokasi juga menyala).")
            .setAdapter(foundAdapter) { _, i -> pickFound(foundDevices[i]) }
            .setNegativeButton("Tutup", null)
            .setOnDismissListener { a.cancelDiscovery() }
            .show()
    }

    private fun pickFound(d: BluetoothDevice) {
        btAdapter?.cancelDiscovery()
        if (d.bondState == BluetoothDevice.BOND_BONDED) {
            hid?.connect(d)
        } else {
            pendingBond = d
            toast("Memasangkan dengan ${d.name ?: d.address}… cek layar TV dan setujui jika diminta.")
            d.createBond()
        }
    }

    // ---------- UI (dibuat lewat kode, tanpa XML) ----------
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
        }
        info = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(4))
        }
        root.addView(status)
        root.addView(info)

        root.addView(row(
            btn("1. Jadikan HP terlihat", 1.3f) { makeDiscoverable() },
            btn("Cari TV (dari HP)", 1f) { scanForTv() },
        ))
        root.addView(row(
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
