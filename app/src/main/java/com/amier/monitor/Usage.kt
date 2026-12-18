package com.amier.monitor

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.Process
import android.os.SystemClock
import java.time.LocalDate
import java.time.ZoneId

data class Usage(val mobile: Long, val wifi: Long) {
    val total: Long get() = mobile + wifi
}

data class Snapshot(val today: Usage, val cycle: Usage, val cycleFrom: LocalDate)

/** Pemakaian data resmi perangkat dari NetworkStatsManager (sumber yang sama dengan Setelan HP). */
class UsageReader(private val ctx: Context) {
    private val nsm = ctx.getSystemService(NetworkStatsManager::class.java)

    /** Izin "Akses penggunaan" (PACKAGE_USAGE_STATS) sudah diberikan user? */
    fun hasAccess(): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return if (mode == AppOpsManager.MODE_DEFAULT) {
            ctx.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
        } else mode == AppOpsManager.MODE_ALLOWED
    }

    @Suppress("DEPRECATION") // TYPE_MOBILE/TYPE_WIFI tetap jenis jaringan yang dipakai NetworkStatsManager.
    private fun bytes(type: Int, from: Long, to: Long): Long = try {
        // subscriberId null untuk seluler = semua jaringan seluler (Android 10+).
        val b = nsm.querySummaryForDevice(type, null, from, to)
        b.rxBytes + b.txBytes
    } catch (e: Exception) {
        0L
    }

    @Suppress("DEPRECATION")
    private fun usage(from: Long, to: Long) =
        Usage(bytes(ConnectivityManager.TYPE_MOBILE, from, to), bytes(ConnectivityManager.TYPE_WIFI, from, to))

    /** Dipanggil dari thread latar (query bisa lambat). */
    fun read(cycleDay: Int): Snapshot {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val now = System.currentTimeMillis()
        val from = cycleStart(today, cycleDay)
        return Snapshot(
            today = usage(today.atStartOfDay(zone).toInstant().toEpochMilli(), now),
            cycle = usage(from.atStartOfDay(zone).toInstant().toEpochMilli(), now),
            cycleFrom = from,
        )
    }
}

data class Speed(val down: Long, val up: Long) {
    val total: Long get() = down + up
}

/**
 * Kecepatan live dari selisih penghitung TrafficStats per detik.
 * Saat jaringan aktif seluler, dipakai penghitung seluler saja: dengan VPN aktif, penghitung total ikut
 * menghitung antarmuka VPN (tun) sehingga trafik terhitung dua kali.
 */
class SpeedMeter(ctx: Context) {
    private val cm = ctx.getSystemService(ConnectivityManager::class.java)
    private var lastRx = -1L
    private var lastTx = -1L
    private var lastT = 0L
    private var lastMobile: Boolean? = null

    private fun onCellular(): Boolean {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    fun sample(): Speed {
        val mobile = onCellular()
        val rx = if (mobile) TrafficStats.getMobileRxBytes() else TrafficStats.getTotalRxBytes()
        val tx = if (mobile) TrafficStats.getMobileTxBytes() else TrafficStats.getTotalTxBytes()
        val t = SystemClock.elapsedRealtime()
        val valid = rx >= 0 && tx >= 0 && lastRx >= 0 && lastMobile == mobile && t > lastT
        val speed = if (valid) {
            val sec = (t - lastT) / 1000.0
            Speed(((rx - lastRx).coerceAtLeast(0) / sec).toLong(), ((tx - lastTx).coerceAtLeast(0) / sec).toLong())
        } else Speed(0, 0)
        lastRx = rx; lastTx = tx; lastT = t; lastMobile = mobile
        return speed
    }
}

/** Setelan sederhana (SharedPreferences). */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var monitorOn: Boolean
        get() = sp.getBoolean("monitor_on", true)
        set(v) = sp.edit().putBoolean("monitor_on", v).apply()

    /** Tanggal mulai siklus tagihan (1–31). */
    var cycleDay: Int
        get() = sp.getInt("cycle_day", 1).coerceIn(1, 31)
        set(v) = sp.edit().putInt("cycle_day", v.coerceIn(1, 31)).apply()

    /** Tata letak beranda: LAYOUT_COLUMNS (bawaan), LAYOUT_TABS, LAYOUT_RING. */
    var layout: String
        get() = sp.getString("layout", LAYOUT_COLUMNS) ?: LAYOUT_COLUMNS
        set(v) = sp.edit().putString("layout", v).apply()

    /** Mode warna: THEME_SYSTEM (bawaan), THEME_LIGHT, THEME_DARK. */
    var themeMode: String
        get() = sp.getString("theme", THEME_SYSTEM) ?: THEME_SYSTEM
        set(v) = sp.edit().putString("theme", v).apply()

    companion object {
        const val LAYOUT_COLUMNS = "kolom"
        const val LAYOUT_TABS = "tab"
        const val LAYOUT_RING = "cincin"
        const val THEME_SYSTEM = "sistem"
        const val THEME_LIGHT = "terang"
        const val THEME_DARK = "gelap"
    }
}
