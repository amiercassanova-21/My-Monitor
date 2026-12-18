package com.amier.monitor

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.Build
import android.os.Process
import android.os.SystemClock
import java.time.LocalDate
import java.time.ZoneId

data class Usage(val mobile: Long, val wifi: Long) {
    val total: Long get() = mobile + wifi
}

data class Snapshot(val today: Usage, val cycle: Usage, val cycleFrom: LocalDate)

data class DayUsage(val date: LocalDate, val usage: Usage)

/** [pkg] null untuk UID khusus (sistem, tethering, aplikasi terhapus). */
data class AppUsage(val uid: Int, val name: String, val pkg: String?, val usage: Usage)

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

    /** Pemakaian per hari, dari [from] sampai [to] (inklusif). Dipanggil dari thread latar. */
    fun daily(from: LocalDate, to: LocalDate): List<DayUsage> {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val days = ArrayList<DayUsage>()
        var d = from
        while (!d.isAfter(to)) {
            val start = d.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = minOf(d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), now)
            days += DayUsage(d, if (start < end) usage(start, end) else Usage(0, 0))
            d = d.plusDays(1)
        }
        return days
    }

    /** Pemakaian per aplikasi (diurutkan terboros) dari [from] sampai [to] (inklusif). Dipanggil dari thread latar. */
    @Suppress("DEPRECATION")
    fun perApp(from: LocalDate, to: LocalDate): List<AppUsage> {
        val zone = ZoneId.systemDefault()
        val start = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = minOf(to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), System.currentTimeMillis())
        val byUid = HashMap<Int, LongArray>()
        fun collect(type: Int, idx: Int) {
            try {
                val stats = nsm.querySummary(type, null, start, end)
                val b = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(b)
                    byUid.getOrPut(b.uid) { LongArray(2) }[idx] += b.rxBytes + b.txBytes
                }
                stats.close()
            } catch (e: Exception) {
                // Izin belum ada / gagal baca: daftar kosong.
            }
        }
        collect(ConnectivityManager.TYPE_MOBILE, 0)
        collect(ConnectivityManager.TYPE_WIFI, 1)
        return byUid.map { (uid, v) ->
            val (name, pkg) = appName(uid)
            AppUsage(uid, name, pkg, Usage(v[0], v[1]))
        }.filter { it.usage.total > 0 }.sortedByDescending { it.usage.total }
    }

    @Suppress("DEPRECATION")
    private fun appName(uid: Int): Pair<String, String?> {
        when (uid) {
            NetworkStats.Bucket.UID_REMOVED -> return "Aplikasi yang sudah dihapus" to null
            NetworkStats.Bucket.UID_TETHERING -> return "Hotspot & tethering" to null
            Process.SYSTEM_UID -> return "Sistem Android" to null
            0 -> return "Sistem (root)" to null
        }
        val pm = ctx.packageManager
        val pkgs = pm.getPackagesForUid(uid)
        val pkg = pkgs?.firstOrNull() ?: return "Aplikasi (UID $uid)" to null
        val label = try {
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg
        }
        return (if (pkgs.size > 1) "$label +${pkgs.size - 1}" else label) to pkg
    }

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
 * - Jaringan seluler: penghitung seluler saja (antarmuka fisik, VPN tidak terhitung dobel).
 * - Selain itu dengan VPN aktif (Android 12+): total dikurangi antarmuka VPN (tun), karena total
 *   menghitung trafik yang sama dua kali (di tun dan di WiFi).
 */
class SpeedMeter(ctx: Context) {
    private val cm = ctx.getSystemService(ConnectivityManager::class.java)
    private var lastRx = -1L
    private var lastTx = -1L
    private var lastT = 0L
    private var lastMode: String? = null

    /** Mode penghitung: "mobile", "vpn:<antarmuka>", atau "total". */
    private fun mode(): String {
        val net = cm.activeNetwork ?: return "total"
        val caps = cm.getNetworkCapabilities(net) ?: return "total"
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            return "mobile"
        }
        if (Build.VERSION.SDK_INT >= 31 && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            val iface = cm.getLinkProperties(net)?.interfaceName
            if (iface != null) return "vpn:$iface"
        }
        return "total"
    }

    private fun counters(mode: String): Pair<Long, Long> = when {
        mode == "mobile" -> TrafficStats.getMobileRxBytes() to TrafficStats.getMobileTxBytes()
        mode.startsWith("vpn:") && Build.VERSION.SDK_INT >= 31 -> {
            val iface = mode.removePrefix("vpn:")
            (TrafficStats.getTotalRxBytes() - TrafficStats.getRxBytes(iface)) to
                (TrafficStats.getTotalTxBytes() - TrafficStats.getTxBytes(iface))
        }
        else -> TrafficStats.getTotalRxBytes() to TrafficStats.getTotalTxBytes()
    }

    fun sample(): Speed {
        val mode = mode()
        val (rx, tx) = counters(mode)
        val t = SystemClock.elapsedRealtime()
        val valid = rx >= 0 && tx >= 0 && lastRx >= 0 && lastMode == mode && t > lastT
        val speed = if (valid) {
            val sec = (t - lastT) / 1000.0
            Speed(((rx - lastRx).coerceAtLeast(0) / sec).toLong(), ((tx - lastTx).coerceAtLeast(0) / sec).toLong())
        } else Speed(0, 0)
        lastRx = rx; lastTx = tx; lastT = t; lastMode = mode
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

    /** Mode warna: THEME_SYSTEM (bawaan), THEME_LIGHT, THEME_DARK. */
    var themeMode: String
        get() = sp.getString("theme", THEME_SYSTEM) ?: THEME_SYSTEM
        set(v) = sp.edit().putString("theme", v).apply()

    /** Kuota paket seluler dalam GB; 0 = fitur batas & peringatan mati. */
    var quotaGb: Float
        get() = sp.getFloat("quota_gb", 0f)
        set(v) = sp.edit().putFloat("quota_gb", v.coerceAtLeast(0f)).putInt("alerted_level", 0).apply()

    /** Ambang peringatan tertinggi yang sudah dikirim, untuk siklus [alertCycle]. */
    var alertedLevel: Int
        get() = sp.getInt("alerted_level", 0)
        set(v) = sp.edit().putInt("alerted_level", v).apply()

    var alertCycle: String
        get() = sp.getString("alert_cycle", "") ?: ""
        set(v) = sp.edit().putString("alert_cycle", v).apply()

    /** Waktu terakhir cek update (epoch ms). */
    var lastUpdateCheck: Long
        get() = sp.getLong("last_update_check", 0L)
        set(v) = sp.edit().putLong("last_update_check", v).apply()

    companion object {
        const val THEME_SYSTEM = "sistem"
        const val THEME_LIGHT = "terang"
        const val THEME_DARK = "gelap"
    }
}
