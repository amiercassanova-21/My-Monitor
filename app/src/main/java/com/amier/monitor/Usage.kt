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

/** [pkg] null untuk UID khusus (sistem, tethering, aplikasi terhapus). [bg] = byte latar belakang (STATE_DEFAULT). */
data class AppUsage(val uid: Int, val name: String, val pkg: String?, val usage: Usage, val bg: Long = 0L)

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
    fun perApp(from: LocalDate, to: LocalDate, backgroundOnly: Boolean = false): List<AppUsage> {
        val zone = ZoneId.systemDefault()
        val start = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = minOf(to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), System.currentTimeMillis())
        if (start >= end) return emptyList()
        val byUid = HashMap<Int, LongArray>()
        fun collect(type: Int, idx: Int) {
            try {
                val stats = nsm.querySummary(type, null, start, end) ?: return
                try {
                    val b = NetworkStats.Bucket()
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(b)
                        val isBg = b.state == NetworkStats.Bucket.STATE_DEFAULT
                        // STATE_DEFAULT = pemakaian saat aplikasi tidak di layar (latar belakang).
                        if (backgroundOnly && !isBg) continue
                        val arr = byUid.getOrPut(b.uid) { LongArray(3) }
                        val total = b.rxBytes + b.txBytes
                        arr[idx] += total
                        if (isBg) arr[2] += total
                    }
                } finally {
                    stats.close()
                }
            } catch (e: Exception) {
                // Izin belum ada / gagal baca: daftar kosong.
            }
        }
        collect(ConnectivityManager.TYPE_MOBILE, 0)
        collect(ConnectivityManager.TYPE_WIFI, 1)
        return byUid.map { (uid, v) ->
            val (name, pkg) = appName(uid)
            AppUsage(uid, name, pkg, Usage(v[0], v[1]), v[2])
        }.filter { it.usage.total > 0 }.sortedByDescending { it.usage.total }
    }

    /** Pemakaian per hari untuk satu aplikasi (UID), dari [from] sampai [to] (inklusif). Dipanggil dari thread latar. */
    @Suppress("DEPRECATION")
    fun dailyForApp(uid: Int, from: LocalDate, to: LocalDate): List<DayUsage> {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val days = ArrayList<DayUsage>()
        fun sumType(type: Int, start: Long, end: Long): Long = try {
            val stats = nsm.querySummary(type, null, start, end) ?: return 0L
            try {
                var sum = 0L
                val b = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(b)
                    if (b.uid == uid) sum += b.rxBytes + b.txBytes
                }
                sum
            } finally {
                stats.close()
            }
        } catch (_: Exception) {
            0L
        }
        var d = from
        while (!d.isAfter(to)) {
            val start = d.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = minOf(d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), now)
            val u = if (start < end) {
                Usage(sumType(ConnectivityManager.TYPE_MOBILE, start, end), sumType(ConnectivityManager.TYPE_WIFI, start, end))
            } else Usage(0, 0)
            days += DayUsage(d, u)
            d = d.plusDays(1)
        }
        return days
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
            val totalRx = TrafficStats.getTotalRxBytes()
            val totalTx = TrafficStats.getTotalTxBytes()
            val tunRx = TrafficStats.getRxBytes(iface)
            val tunTx = TrafficStats.getTxBytes(iface)
            if (totalRx < 0 || totalTx < 0 || tunRx < 0 || tunTx < 0) -1L to -1L
            else (totalRx - tunRx) to (totalTx - tunTx)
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

/** Setelan sederhana (SharedPreferences). Notifikasi & kecepatan di status bar selalu aktif; fitur lain punya sakelar. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun bool(key: String, def: Boolean) = sp.getBoolean(key, def)
    private fun setBool(key: String, v: Boolean) = sp.edit().putBoolean(key, v).apply()

    /** Tanggal mulai siklus tagihan (1–31). */
    var cycleDay: Int
        get() = sp.getInt("cycle_day", 1).coerceIn(1, 31)
        set(v) = sp.edit().putInt("cycle_day", v.coerceIn(1, 31)).apply()

    /** Mode warna: THEME_SYSTEM (bawaan), THEME_LIGHT, THEME_DARK. */
    var themeMode: String
        get() = sp.getString("theme", THEME_SYSTEM) ?: THEME_SYSTEM
        set(v) = sp.edit().putString("theme", v).apply()

    /** Kuota paket seluler dalam GB; 0 = belum diisi. */
    var quotaGb: Float
        get() = sp.getFloat("quota_gb", 0f)
        set(v) = sp.edit().putFloat("quota_gb", v.coerceAtLeast(0f)).putInt("alerted_level", 0).apply()

    var quotaAlertOn: Boolean get() = bool("quota_alert_on", true); set(v) = setBool("quota_alert_on", v)

    /** Ambang peringatan tertinggi yang sudah dikirim, untuk siklus [alertCycle]. */
    var alertedLevel: Int
        get() = sp.getInt("alerted_level", 0)
        set(v) = sp.edit().putInt("alerted_level", v).apply()

    var alertCycle: String
        get() = sp.getString("alert_cycle", "") ?: ""
        set(v) = sp.edit().putString("alert_cycle", v).apply()

    /** Ping live di notifikasi & tab Jaringan. */
    var pingOn: Boolean get() = bool("ping_on", true); set(v) = setBool("ping_on", v)

    /** Server ping, "host" atau "host:port" (port bawaan 443). */
    var pingHost: String
        get() = sp.getString("ping_host", DEFAULT_PING_HOST) ?: DEFAULT_PING_HOST
        set(v) = sp.edit().putString("ping_host", v.trim().ifEmpty { DEFAULT_PING_HOST }).apply()

    var floatOn: Boolean get() = bool("float_on", false); set(v) = setBool("float_on", v)
    var floatX: Int get() = sp.getInt("float_x", 24); set(v) = sp.edit().putInt("float_x", v).apply()
    var floatY: Int get() = sp.getInt("float_y", 160); set(v) = sp.edit().putInt("float_y", v).apply()
    var floatCompact: Boolean get() = bool("float_compact", false); set(v) = setBool("float_compact", v)
    var floatPing: Boolean get() = bool("float_ping", true); set(v) = setBool("float_ping", v)
    var floatAutoHide: Boolean get() = bool("float_autohide", false); set(v) = setBool("float_autohide", v)

    var speedTestOn: Boolean get() = bool("speedtest_on", true); set(v) = setBool("speedtest_on", v)
    var shareOn: Boolean get() = bool("share_on", true); set(v) = setBool("share_on", v)
    var publicIpOn: Boolean get() = bool("public_ip_on", true); set(v) = setBool("public_ip_on", v)

    /** Peringatan aplikasi boros di latar belakang (per hari). */
    var bgAlertOn: Boolean get() = bool("bg_alert_on", true); set(v) = setBool("bg_alert_on", v)
    var bgAlertMb: Int
        get() = sp.getInt("bg_alert_mb", 500).coerceAtLeast(1)
        set(v) = sp.edit().putInt("bg_alert_mb", v.coerceAtLeast(1)).apply()

    /** Paket aplikasi yang diabaikan dari peringatan latar belakang (whitelist). */
    var bgAlertIgnore: Set<String>
        get() = (sp.getString("bg_alert_ignore", "") ?: "").split(",").filter { it.isNotBlank() }.toSet()
        set(v) = sp.edit().putString("bg_alert_ignore", v.filter { it.isNotBlank() }.sorted().joinToString(",")).apply()

    /** "tanggal:uid,uid" aplikasi yang sudah diperingatkan hari itu. */
    var bgAlerted: String
        get() = sp.getString("bg_alerted", "") ?: ""
        set(v) = sp.edit().putString("bg_alerted", v).apply()

    /** Jam hening notifikasi peringatan (bawaan 22.00–06.00). */
    var quietOn: Boolean get() = bool("quiet_on", false); set(v) = setBool("quiet_on", v)
    var quietStart: Int
        get() = sp.getInt("quiet_start", 22).coerceIn(0, 23)
        set(v) = sp.edit().putInt("quiet_start", v.coerceIn(0, 23)).apply()
    var quietEnd: Int
        get() = sp.getInt("quiet_end", 6).coerceIn(0, 23)
        set(v) = sp.edit().putInt("quiet_end", v.coerceIn(0, 23)).apply()

    /** Ringkasan mingguan (Minggu pukul 20.00). */
    var weeklyOn: Boolean get() = bool("weekly_on", true); set(v) = setBool("weekly_on", v)
    var weeklySent: String
        get() = sp.getString("weekly_sent", "") ?: ""
        set(v) = sp.edit().putString("weekly_sent", v).apply()

    /** Grafik kecepatan live 60 detik di tab Jaringan. */
    var speedGraphOn: Boolean get() = bool("speed_graph_on", true); set(v) = setBool("speed_graph_on", v)

    /** Riwayat sinyal per jam (dicatat service tiap menit). */
    var signalLogOn: Boolean get() = bool("signal_log_on", true); set(v) = setBool("signal_log_on", v)
    var bandOn: Boolean get() = bool("band_on", true); set(v) = setBool("band_on", v)

    /** Notifikasi kecepatan selalu di urutan atas (kanal prioritas Default tanpa suara + notifikasi berwarna). */
    var notifTopOn: Boolean get() = bool("notif_top_on", true); set(v) = setBool("notif_top_on", v)

    /** Pilihan band terakhir yang dikunci user, mis. "4:3,5:1" (lihat encodeBands). */
    var lockedBands: String
        get() = sp.getString("locked_bands", "") ?: ""
        set(v) = sp.edit().putString("locked_bands", v).apply()
    var lockedAt: Long
        get() = sp.getLong("locked_at", 0L)
        set(v) = sp.edit().putLong("locked_at", v).apply()

    /** Band aktif terakhir untuk widget, mis. "5G n40 · 4G B3". */
    var lastBands: String
        get() = sp.getString("last_bands", "") ?: ""
        set(v) = sp.edit().putString("last_bands", v).apply()
    var lastBandsAt: Long
        get() = sp.getLong("last_bands_at", 0L)
        set(v) = sp.edit().putLong("last_bands_at", v).apply()

    /** Log perpindahan band aktif (terbaru di depan). */
    var bandLog: List<BandChange>
        get() = (sp.getString("band_log", "") ?: "").split(";").mapNotNull(BandChange::decode)
        set(v) = sp.edit().putString("band_log", v.take(20).joinToString(";") { it.encode() }).apply()
    var simsOn: Boolean get() = bool("sims_on", true); set(v) = setBool("sims_on", v)
    var signalLog: List<SignalHour>
        get() = (sp.getString("signal_log", "") ?: "").split(";").mapNotNull(SignalHour::decode)
        set(v) = sp.edit().putString("signal_log", v.joinToString(";") { it.encode() }).apply()

    /** Riwayat tes kecepatan, terbaru di depan (lihat [SpeedResult.encode]). */
    var speedTests: List<SpeedResult>
        get() = (sp.getString("speed_tests", "") ?: "").split(";").mapNotNull(SpeedResult::decode)
        set(v) = sp.edit().putString("speed_tests", v.take(20).joinToString(";") { it.encode() }).apply()

    /** Waktu terakhir cek update (epoch ms). */
    var lastUpdateCheck: Long
        get() = sp.getLong("last_update_check", 0L)
        set(v) = sp.edit().putLong("last_update_check", v).apply()

    /** Ekspor seluruh setelan & log ke JSON (untuk cadangan lokal). */
    fun exportBackup(): String {
        val o = org.json.JSONObject()
        o.put("version", 1)
        o.put("cycle_day", cycleDay)
        o.put("theme", themeMode)
        o.put("quota_gb", quotaGb.toDouble())
        o.put("quota_alert_on", quotaAlertOn)
        o.put("ping_on", pingOn)
        o.put("ping_host", pingHost)
        o.put("float_on", floatOn)
        o.put("float_compact", floatCompact)
        o.put("float_ping", floatPing)
        o.put("float_autohide", floatAutoHide)
        o.put("speedtest_on", speedTestOn)
        o.put("share_on", shareOn)
        o.put("public_ip_on", publicIpOn)
        o.put("bg_alert_on", bgAlertOn)
        o.put("bg_alert_mb", bgAlertMb)
        o.put("bg_alert_ignore", org.json.JSONArray(bgAlertIgnore.toList()))
        o.put("quiet_on", quietOn)
        o.put("quiet_start", quietStart)
        o.put("quiet_end", quietEnd)
        o.put("weekly_on", weeklyOn)
        o.put("speed_graph_on", speedGraphOn)
        o.put("signal_log_on", signalLogOn)
        o.put("band_on", bandOn)
        o.put("notif_top_on", notifTopOn)
        o.put("sims_on", simsOn)
        o.put("locked_bands", lockedBands)
        o.put("locked_at", lockedAt)
        o.put("band_log", sp.getString("band_log", "") ?: "")
        o.put("signal_log", sp.getString("signal_log", "") ?: "")
        o.put("speed_tests", sp.getString("speed_tests", "") ?: "")
        return o.toString(2)
    }

    /** Pulihkan setelan & log dari JSON hasil [exportBackup]. */
    fun importBackup(json: String): Boolean = try {
        val o = org.json.JSONObject(json)
        val e = sp.edit()
        if (o.has("cycle_day")) e.putInt("cycle_day", o.optInt("cycle_day", 1).coerceIn(1, 31))
        if (o.has("theme")) e.putString("theme", o.optString("theme", THEME_SYSTEM))
        if (o.has("quota_gb")) e.putFloat("quota_gb", o.optDouble("quota_gb", 0.0).toFloat().coerceAtLeast(0f))
        listOf(
            "quota_alert_on", "ping_on", "float_on", "float_compact", "float_ping", "float_autohide",
            "speedtest_on", "share_on", "public_ip_on", "bg_alert_on", "quiet_on", "weekly_on",
            "speed_graph_on", "signal_log_on", "band_on", "notif_top_on", "sims_on",
        ).forEach { k -> if (o.has(k)) e.putBoolean(k, o.optBoolean(k)) }
        if (o.has("ping_host")) e.putString("ping_host", o.optString("ping_host").trim().ifEmpty { DEFAULT_PING_HOST })
        if (o.has("bg_alert_mb")) e.putInt("bg_alert_mb", o.optInt("bg_alert_mb", 500).coerceAtLeast(1))
        if (o.has("bg_alert_ignore")) {
            val arr = o.optJSONArray("bg_alert_ignore")
            val pkgs = if (arr != null) (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() } else emptyList()
            e.putString("bg_alert_ignore", pkgs.sorted().joinToString(","))
        }
        if (o.has("quiet_start")) e.putInt("quiet_start", o.optInt("quiet_start", 22).coerceIn(0, 23))
        if (o.has("quiet_end")) e.putInt("quiet_end", o.optInt("quiet_end", 6).coerceIn(0, 23))
        if (o.has("locked_bands")) e.putString("locked_bands", o.optString("locked_bands", ""))
        if (o.has("locked_at")) e.putLong("locked_at", o.optLong("locked_at", 0L))
        if (o.has("band_log")) e.putString("band_log", o.optString("band_log", ""))
        if (o.has("signal_log")) e.putString("signal_log", o.optString("signal_log", ""))
        if (o.has("speed_tests")) e.putString("speed_tests", o.optString("speed_tests", ""))
        e.apply()
        true
    } catch (_: Exception) {
        false
    }

    companion object {
        const val THEME_SYSTEM = "sistem"
        const val THEME_LIGHT = "terang"
        const val THEME_DARK = "gelap"
        const val DEFAULT_PING_HOST = "1.1.1.1"
    }
}
