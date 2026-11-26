package com.ringtally

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import java.text.DateFormat
import java.util.Date

@SuppressLint("MissingPermission")
class MainActivity : Activity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvCount: TextView
    private lateinit var tvInfo: TextView
    private lateinit var btnToggle: Button
    private lateinit var btnPin: Button
    private var pending: (() -> Unit)? = null

    private class Found(val addr: String, var name: String, var rssi: Int, var ours: Boolean) {
        override fun toString(): String =
            (if (ours) "★ " else "") + name + "\n" + addr + "   " + rssi + " dBm"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        tvStatus = findViewById(R.id.tv_status)
        tvCount = findViewById(R.id.tv_count)
        tvInfo = findViewById(R.id.tv_info)
        btnToggle = findViewById(R.id.btn_toggle)
        btnPin = findViewById(R.id.btn_pin)

        btnToggle.setOnClickListener { toggle() }
        findViewById<Button>(R.id.btn_ring).setOnClickListener { withPermissions { pickRing() } }
        findViewById<Button>(R.id.btn_reset).setOnClickListener { needPin { askReset() } }
        findViewById<Button>(R.id.btn_set).setOnClickListener { needPin { askSetTotal() } }
        btnPin.setOnClickListener { askPin() }
    }

    override fun onResume() {
        super.onResume()
        Bus.listener = { runOnUiThread { refresh() } }
        // Bring the background link back if it was on and the system stopped it.
        if (Store.enabled(this) && Store.address(this) != null && hasPermissions()) startCounting()
        refresh()
    }

    override fun onPause() {
        Bus.listener = null
        super.onPause()
    }

    private fun refresh() {
        tvCount.text = Store.total(this).toString()
        tvStatus.text = if (Store.enabled(this)) Store.status(this) else "Not counting"
        val df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        val ring = Store.lastRing(this)
        val press = Store.lastPress(this)
        val dev = Store.deviceName(this).ifEmpty { Store.address(this) ?: "no ring chosen" }
        tvInfo.text = "Counting since " + df.format(Date(Store.since(this))) +
            "\nRing: " + dev +
            "\nRing display: " + (if (ring < 0) "-" else ring.toString()) +
            "\nLast press: " + (if (press == 0L) "-" else df.format(Date(press)))
        btnToggle.text = if (Store.enabled(this)) "Stop counting" else "Start counting"
        btnPin.text = if (Store.hasPin(this)) "Change PIN" else "Set PIN"
    }

    // ---------- permissions ----------
    private fun neededPermissions(): List<String> {
        val l = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            l.add(Manifest.permission.BLUETOOTH_SCAN)
            l.add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            l.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        return l
    }

    private fun hasPermissions(): Boolean = neededPermissions().all {
        // Notifications are nice to have, the rest are required.
        it == Manifest.permission.POST_NOTIFICATIONS ||
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun withPermissions(action: () -> Unit) {
        if (hasPermissions()) { action(); return }
        pending = action
        requestPermissions(neededPermissions().toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        val a = pending
        pending = null
        if (hasPermissions()) a?.invoke()
        else toast("Allow Nearby devices (Bluetooth) so the app can reach the ring.")
    }

    // ---------- counting ----------
    private fun startCounting() {
        ContextCompat.startForegroundService(this, Intent(this, BleService::class.java))
    }

    private fun toggle() {
        if (Store.enabled(this)) {
            startService(Intent(this, BleService::class.java).setAction(BleService.ACTION_STOP))
        } else {
            if (Store.address(this) == null) { withPermissions { pickRing() }; return }
            withPermissions { startCounting() }
        }
        refresh()
    }

    private fun pickRing() {
        val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter == null || !adapter.isEnabled) { toast("Turn Bluetooth on first."); return }
        val scanner = adapter.bluetoothLeScanner
        val rows = ArrayList<Found>()
        val list = ArrayAdapter(this, android.R.layout.simple_list_item_1, rows)

        val cb = object : ScanCallback() {
            override fun onScanResult(type: Int, r: ScanResult) {
                val addr = r.device.address
                val name = r.device.name ?: r.scanRecord?.deviceName ?: "Unknown device"
                val ours = r.scanRecord?.serviceUuids?.any { it.uuid == BleService.SERVICE_UUID } == true
                val existing = rows.firstOrNull { it.addr == addr }
                if (existing == null) rows.add(Found(addr, name, r.rssi, ours))
                else {
                    existing.rssi = r.rssi
                    if (name != "Unknown device") existing.name = name
                    if (ours) existing.ours = true
                }
                rows.sortWith(compareByDescending<Found> { it.ours }.thenByDescending { it.rssi })
                list.notifyDataSetChanged()
            }
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Wake the ring, then pick it")
            .setAdapter(list) { _, which ->
                val f = rows[which]
                Store.setDevice(this, f.addr, if (f.name == "Unknown device") "" else f.name)
                startCounting()
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnDismissListener { try { scanner.stopScan(cb) } catch (e: Exception) {} }
        dialog.show()
        scanner.startScan(cb)
        toast("Close BST Life first. Press the ring button if it is missing.")
    }

    // ---------- PIN ----------
    private fun needPin(action: () -> Unit) {
        if (Store.hasPin(this)) action() else askPin()
    }

    private fun checkOrError(pin: String): String? = when (Store.checkPin(this, pin)) {
        0 -> null
        2 -> "Too many wrong PINs. Wait 30 seconds."
        else -> "Wrong PIN."
    }

    private fun askReset() {
        form("Reset total to 0", listOf(Field("PIN", true))) { v ->
            checkOrError(v[0]) ?: run { Store.resetTotal(this); refresh(); CountWidget.updateAll(this); null }
        }
    }

    private fun askSetTotal() {
        form("Set total", listOf(Field("PIN", true), Field("New total", false))) { v ->
            val n = v[1].toLongOrNull()
            checkOrError(v[0]) ?: if (n == null || n < 0) "Enter a number, 0 or more."
            else { Store.setTotal(this, n); refresh(); CountWidget.updateAll(this); null }
        }
    }

    private fun askPin() {
        if (!Store.hasPin(this)) {
            form("Set a PIN (4 to 8 digits)", listOf(Field("New PIN", true))) { v ->
                if (!Regex("[0-9]{4,8}").matches(v[0])) "Use 4 to 8 digits."
                else { Store.setPin(this, v[0]); refresh(); null }
            }
        } else {
            form("Change PIN", listOf(Field("Current PIN", true), Field("New PIN (4 to 8 digits)", true))) { v ->
                checkOrError(v[0]) ?: if (!Regex("[0-9]{4,8}").matches(v[1])) "Use 4 to 8 digits for the new PIN."
                else { Store.setPin(this, v[1]); refresh(); null }
            }
        }
    }

    private class Field(val hint: String, val secret: Boolean)

    /** Shows labelled inputs. onOk returns an error text to keep the dialog open, or null to close it. */
    private fun form(title: String, fields: List<Field>, onOk: (List<String>) -> String?) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val pad = (20 * resources.displayMetrics.density).toInt()
        box.setPadding(pad, pad / 2, pad, 0)
        val inputs = fields.map { f ->
            EditText(this).apply {
                hint = f.hint
                inputType = InputType.TYPE_CLASS_NUMBER or
                    (if (f.secret) InputType.TYPE_NUMBER_VARIATION_PASSWORD else 0)
                box.addView(this)
            }
        }
        val err = TextView(this)
        err.setTextColor(0xFFFF8A80.toInt())
        box.addView(err)

        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("Confirm", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val msg = onOk(inputs.map { it.text.toString() })
            if (msg == null) dialog.dismiss() else { err.text = msg; err.visibility = View.VISIBLE }
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
