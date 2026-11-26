package com.ringtally

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import java.util.UUID

/** Keeps the link to the ring alive in the background and feeds every count packet into Store. */
@SuppressLint("MissingPermission")
class BleService : Service() {

    companion object {
        const val ACTION_STOP = "com.ringtally.STOP"
        private const val CHANNEL = "ring"
        private const val NOTIF_ID = 1
        val SERVICE_UUID: UUID = UUID.fromString("0000ae30-0000-1000-8000-00805f9b34fb")
        val NOTIFY_UUID: UUID = UUID.fromString("0000ae02-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }

    private var gatt: BluetoothGatt? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Store.setEnabled(this, false)
            shutdown("Not counting")
            stopSelf()
            return START_NOT_STICKY
        }
        Store.setEnabled(this, true)
        startForegroundNow()
        if (gatt == null) connect()
        return START_STICKY
    }

    private fun startForegroundNow() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Ring connection", NotificationManager.IMPORTANCE_LOW))
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            ServiceCompat.startForeground(this, NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Total ${Store.total(this)}")
            .setContentText(Store.status(this))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    private fun refresh() {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
        CountWidget.updateAll(this)
        Bus.listener?.invoke()
    }

    private fun setStatus(s: String) {
        Store.setStatus(this, s)
        refresh()
    }

    private fun connect() {
        handler.removeCallbacksAndMessages(null)
        val addr = Store.address(this)
        if (addr == null) { setStatus("No ring chosen"); return }
        val adapter = getSystemService(BluetoothManager::class.java).adapter
        if (adapter == null || !adapter.isEnabled) {
            setStatus("Bluetooth is off")
            handler.postDelayed({ if (Store.enabled(this)) connect() }, 5000)
            return
        }
        try {
            gatt?.close()
            gatt = null
            setStatus("Connecting")
            gatt = adapter.getRemoteDevice(addr).connectGatt(this, false, callback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: Exception) {
            setStatus("Connection error")
            handler.postDelayed({ if (Store.enabled(this)) connect() }, 5000)
        }
    }

    private fun shutdown(finalStatus: String) {
        handler.removeCallbacksAndMessages(null)
        try { gatt?.disconnect() } catch (e: Exception) {}
        try { gatt?.close() } catch (e: Exception) {}
        gatt = null
        Store.setStatus(this, finalStatus)
        CountWidget.updateAll(this)
        Bus.listener?.invoke()
    }

    private fun handlePacket(b: ByteArray?) {
        if (b == null || b.size < 4) return
        // Count packet: AA 03 hi lo
        if (b[0] != 0xAA.toByte() || b[1] != 0x03.toByte()) return
        val r = ((b[2].toInt() and 0xFF) shl 8) or (b[3].toInt() and 0xFF)
        Store.applyRing(this, r)
        handler.post { refresh() }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                try { g.close() } catch (e: Exception) {}
                if (gatt === g) gatt = null
                handler.post {
                    if (Store.enabled(this@BleService)) {
                        setStatus("Reconnecting")
                        handler.postDelayed({ if (Store.enabled(this@BleService) && gatt == null) connect() }, 3000)
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val ch = g.getService(SERVICE_UUID)?.getCharacteristic(NOTIFY_UUID)
            if (ch == null) {
                handler.post { setStatus("Ring not recognised") }
                return
            }
            g.setCharacteristicNotification(ch, true)
            val d = ch.getDescriptor(CCCD_UUID)
            if (d == null) {
                handler.post { setStatus("Connected") }
                return
            }
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            } else {
                @Suppress("DEPRECATION")
                d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                g.writeDescriptor(d)
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            handler.post { setStatus("Connected") }
        }

        // Android 13 and newer
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            handlePacket(value)
        }

        // Android 12 and older
        @Suppress("DEPRECATION")
        @Deprecated("Used on Android 12 and older")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) handlePacket(c.value)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { gatt?.close() } catch (e: Exception) {}
        gatt = null
        super.onDestroy()
    }
}
