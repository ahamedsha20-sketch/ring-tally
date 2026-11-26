package com.ringtally

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import java.util.UUID

/** Everything the app remembers. The total only ever drops through the PIN-protected functions below. */
object Store {
    private fun p(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences("ringtally", Context.MODE_PRIVATE)

    fun total(c: Context): Long = p(c).getLong("total", 0L)
    fun lastRing(c: Context): Int = p(c).getInt("lastRing", -1)
    fun lastPress(c: Context): Long = p(c).getLong("lastPress", 0L)

    fun since(c: Context): Long {
        val s = p(c).getLong("since", 0L)
        if (s != 0L) return s
        val now = System.currentTimeMillis()
        p(c).edit().putLong("since", now).apply()
        return now
    }

    fun address(c: Context): String? = p(c).getString("addr", null)
    fun deviceName(c: Context): String = p(c).getString("devName", "") ?: ""
    fun setDevice(c: Context, addr: String, name: String) {
        p(c).edit().putString("addr", addr).putString("devName", name).putInt("lastRing", -1).apply()
    }

    fun enabled(c: Context): Boolean = p(c).getBoolean("enabled", false)
    fun setEnabled(c: Context, on: Boolean) = p(c).edit().putBoolean("enabled", on).apply()

    fun status(c: Context): String = p(c).getString("status", "Not connected") ?: "Not connected"
    fun setStatus(c: Context, s: String) = p(c).edit().putString("status", s).apply()

    /**
     * The ring sends its own count. Up means that many new presses. Down means the ring was
     * reset on the device, so whatever it shows now is new presses. The first value ever seen
     * only sets the baseline.
     */
    @Synchronized
    fun applyRing(c: Context, r: Int): Int {
        val sp = p(c)
        val last = sp.getInt("lastRing", -1)
        var gained = 0
        if (last >= 0) {
            gained = if (r > last) r - last else if (r < last) r else 0
        }
        val e = sp.edit().putInt("lastRing", r)
        if (gained > 0) {
            e.putLong("total", sp.getLong("total", 0L) + gained)
            e.putLong("lastPress", System.currentTimeMillis())
        }
        e.apply()
        return gained
    }

    // ---- PIN ----
    fun hasPin(c: Context): Boolean = p(c).getString("pinHash", null) != null

    private fun hash(pin: String, salt: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray())
        return d.joinToString("") { "%02x".format(it) }
    }

    fun setPin(c: Context, pin: String) {
        val salt = UUID.randomUUID().toString()
        p(c).edit().putString("salt", salt).putString("pinHash", hash(pin, salt)).apply()
    }

    private var fails = 0
    private var lockUntil = 0L

    /** 0 = correct, 1 = wrong, 2 = locked out for 30 seconds after 5 wrong tries. */
    @Synchronized
    fun checkPin(c: Context, pin: String): Int {
        if (System.currentTimeMillis() < lockUntil) return 2
        val sp = p(c)
        val ok = hash(pin, sp.getString("salt", "") ?: "") == sp.getString("pinHash", null)
        if (ok) { fails = 0; return 0 }
        fails++
        if (fails >= 5) { lockUntil = System.currentTimeMillis() + 30_000L; fails = 0 }
        return 1
    }

    // ---- Changes that need the PIN (the caller checks it first) ----
    fun resetTotal(c: Context) {
        p(c).edit().putLong("total", 0L).putLong("since", System.currentTimeMillis()).putLong("lastPress", 0L).apply()
    }

    fun setTotal(c: Context, n: Long) = p(c).edit().putLong("total", n).apply()
}

/** Lets the running service tell the open screen to redraw. */
object Bus {
    @Volatile
    var listener: (() -> Unit)? = null
}
