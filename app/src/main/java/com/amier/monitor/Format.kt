package com.amier.monitor

import java.time.LocalDate
import java.util.Locale

private val ID = Locale.forLanguageTag("id-ID")

/** Awal siklus tagihan yang sedang berjalan. [startDay] 1–31; bulan yang lebih pendek memakai hari terakhirnya. */
fun cycleStart(today: LocalDate, startDay: Int): LocalDate {
    val thisMonth = today.withDayOfMonth(minOf(startDay, today.lengthOfMonth()))
    if (!today.isBefore(thisMonth)) return thisMonth
    val prev = today.minusMonths(1)
    return prev.withDayOfMonth(minOf(startDay, prev.lengthOfMonth()))
}

// Satuan 1000 (KB = 1000 B), sama seperti Setelan → Penggunaan data di Android.
private fun scaled(bytes: Long, units: List<String>): Pair<Double, String> {
    var v = bytes.coerceAtLeast(0).toDouble()
    var i = 0
    while (v >= 1000 && i < units.lastIndex) { v /= 1000; i++ }
    return v to units[i]
}

private fun num(v: Double, isWhole: Boolean): String = when {
    isWhole -> String.format(ID, "%.0f", v)
    v < 10 -> String.format(ID, "%.2f", v)
    v < 100 -> String.format(ID, "%.1f", v)
    else -> String.format(ID, "%.0f", v)
}

/** Contoh: 0 B, 950 KB, 1,24 GB. */
fun formatBytes(bytes: Long): String {
    val (v, u) = scaled(bytes, listOf("B", "KB", "MB", "GB", "TB"))
    return "${num(v, u == "B")} $u"
}

/** Kecepatan (byte/detik), contoh: 0 KB/s, 512 KB/s, 2,4 MB/s. Di bawah 1 KB ditampilkan 0 KB/s. */
fun formatSpeed(bytesPerSec: Long): String {
    val (v, u) = speedParts(bytesPerSec)
    return "$v $u/s"
}

/** Angka & satuan kecepatan yang pendek (tanpa "/s") untuk ikon status bar, contoh: "2,4" & "MB". */
fun speedParts(bytesPerSec: Long): Pair<String, String> {
    if (bytesPerSec < 1000) return "0" to "KB"
    val (v, u) = scaled(bytesPerSec, listOf("B", "KB", "MB", "GB"))
    val text = if (v < 10) String.format(ID, "%.1f", v) else String.format(ID, "%.0f", v)
    return text to u
}

/** Rentang riwayat. */
enum class Range(val label: String) { CYCLE("Siklus ini"), DAYS30("30 hari"), PREV_CYCLE("Siklus lalu") }

/** Tanggal awal & akhir (inklusif) sebuah rentang riwayat. */
fun rangeDates(range: Range, today: LocalDate, cycleDay: Int): Pair<LocalDate, LocalDate> = when (range) {
    Range.CYCLE -> cycleStart(today, cycleDay) to today
    Range.DAYS30 -> today.minusDays(29) to today
    Range.PREV_CYCLE -> {
        val cur = cycleStart(today, cycleDay)
        cycleStart(cur.minusDays(1), cycleDay) to cur.minusDays(1)
    }
}

/** Ambang peringatan kuota (persen). */
val ALERT_LEVELS = listOf(50, 75, 90, 100)

/** Ambang tertinggi yang sudah terlewati dan belum pernah diperingatkan di siklus ini; null bila tidak ada. */
fun alertLevel(usedBytes: Long, quotaBytes: Long, lastAlerted: Int): Int? {
    if (quotaBytes <= 0) return null
    val pct = usedBytes * 100 / quotaBytes
    val hit = ALERT_LEVELS.lastOrNull { pct >= it } ?: return null
    return if (hit > lastAlerted) hit else null
}

/** Nomor versi dari judul rilis, mis. "Amier Monitor 1.1.0 (build 5)" → "1.1.0"; null bila tidak ada. */
fun versionOf(title: String): String? = Regex("""\d+(\.\d+)+""").find(title)?.value

/** Nomor build dari tag rilis GitHub "build-N"; null bila bentuknya lain. */
fun buildNumberOf(tag: String): Int? = Regex("""build-(\d+)""").matchEntire(tag)?.groupValues?.get(1)?.toIntOrNull()

/** Kuota dalam GB (angka dari kolom isian, koma atau titik) → byte; 0 bila kosong/tidak valid. */
fun quotaBytesOf(gb: Float): Long = if (gb > 0f) (gb.toDouble() * 1e9).toLong() else 0L

fun parseGb(text: String): Float = text.trim().replace(',', '.').toFloatOrNull()?.takeIf { it > 0f } ?: 0f

/** "host" atau "host:port" → (host, port); port bawaan 443. Null bila kosong/port tidak valid. */
fun parseHostPort(text: String): Pair<String, Int>? {
    val t = text.trim()
    if (t.isEmpty() || t.any { it.isWhitespace() }) return null
    val i = t.lastIndexOf(':')
    if (i < 0) return t to 443
    val host = t.substring(0, i)
    val port = t.substring(i + 1).toIntOrNull() ?: return null
    if (host.isEmpty() || port !in 1..65535) return null
    return host to port
}

/** Label kualitas sinyal dari level Android 0–4. */
fun signalQuality(level: Int): String = when (level) {
    4 -> "Sangat baik"
    3 -> "Baik"
    2 -> "Sedang"
    1 -> "Lemah"
    else -> "Sangat lemah"
}

/** Level 0–4 dari kekuatan WiFi (dBm). */
fun wifiLevel(dbm: Int): Int = when {
    dbm >= -55 -> 4
    dbm >= -66 -> 3
    dbm >= -77 -> 2
    dbm >= -88 -> 1
    else -> 0
}

/** Perbandingan dengan minggu lalu, contoh: "naik 15% dari minggu lalu". */
fun weeklyChange(current: Long, previous: Long): String {
    if (previous <= 0L) return "belum ada data minggu lalu"
    val pct = Math.round((current - previous) * 100.0 / previous)
    return when {
        pct > 0 -> "naik $pct% dari minggu lalu"
        pct < 0 -> "turun ${-pct}% dari minggu lalu"
        else -> "sama dengan minggu lalu"
    }
}

/** Megabit per detik dari jumlah byte & lama (nanodetik). */
fun mbps(bytes: Long, nanos: Long): Double = if (nanos <= 0) 0.0 else bytes * 8.0 / (nanos / 1e9) / 1e6

/** Contoh: 0,85 Mbps · 12,3 Mbps · 245 Mbps. */
fun formatMbps(v: Double): String = when {
    v < 10 -> String.format(ID, "%.2f", v)
    v < 100 -> String.format(ID, "%.1f", v)
    else -> String.format(ID, "%.0f", v)
} + " Mbps"

/** Hasil satu kali tes kecepatan. [net] "Seluler"/"WiFi". */
/** Hasil tes kecepatan. band = band aktif saat tes; pingMs/jitterMs < 0 = gagal/tidak tersedia. */
data class SpeedResult(
    val time: Long,
    val pingMs: Long,
    val down: Double,
    val up: Double,
    val net: String,
    val band: String = "",
    val jitterMs: Long = -1L,
    val server: String = "",
) {
    fun encode(): String {
        val safeNet = net.replace("|", " ").replace(";", " ")
        val safeBand = band.replace("|", " ").replace(";", " ")
        val safeServer = server.replace("|", " ").replace(";", " ")
        return "$time|$pingMs|$down|$up|$safeNet|$safeBand|$jitterMs|$safeServer"
    }

    companion object {
        fun decode(s: String): SpeedResult? {
            val p = s.split("|")
            if (p.size !in 5..8) return null
            return SpeedResult(
                time = p[0].toLongOrNull() ?: return null,
                pingMs = p[1].toLongOrNull() ?: return null,
                down = p[2].toDoubleOrNull() ?: return null,
                up = p[3].toDoubleOrNull() ?: return null,
                net = p[4],
                band = p.getOrElse(5) { "" },
                jitterMs = p.getOrNull(6)?.toLongOrNull() ?: -1L,
                server = p.getOrElse(7) { "" },
            )
        }
    }
}

/** Format frekuensi WiFi MHz ke label GHz singkat, mis. "2,4 GHz", "5 GHz", "6 GHz". */
fun formatWifiBand(freqMhz: Int): String = when {
    freqMhz in 2400..2500 -> "2,4 GHz"
    freqMhz in 5150..5925 -> "5 GHz"
    freqMhz >= 5925 -> "6 GHz"
    else -> "$freqMhz MHz"
}

/** Rata-rata hasil tes per kombinasi band. */
data class BandAvg(val band: String, val count: Int, val down: Double, val up: Double, val ping: Long)

/** Kelompokkan hasil tes seluler per band, urut unduh tercepat. Hasil WiFi atau tanpa info band diabaikan. */
fun bandAverages(results: List<SpeedResult>): List<BandAvg> =
    results.filter { it.net == "Seluler" && it.band.isNotBlank() }
        .groupBy { it.band }
        .map { (band, l) ->
            val okPings = l.map { it.pingMs }.filter { it > 0L }
            BandAvg(
                band,
                l.size,
                l.map { it.down }.average(),
                l.map { it.up }.average(),
                if (okPings.isEmpty()) -1L else okPings.average().toLong(),
            )
        }
        .sortedByDescending { it.down }

/** Rata-rata kekuatan sinyal seluler dalam satu jam. [hour] contoh "2026-12-19T10". */
data class SignalHour(val hour: String, val avgDbm: Int, val samples: Int) {
    fun encode(): String = "${hour.replace("|", " ").replace(";", " ")}|$avgDbm|$samples"

    companion object {
        fun decode(s: String): SignalHour? {
            val p = s.split("|")
            if (p.size != 3) return null
            return SignalHour(p[0], p[1].toIntOrNull() ?: return null, p[2].toIntOrNull() ?: return null)
        }
    }
}

/** Kunci jam untuk riwayat sinyal, contoh "2026-12-19T10". */
fun hourKey(t: java.time.LocalDateTime): String = String.format(Locale.ROOT, "%sT%02d", t.toLocalDate(), t.hour)

/** Tambah satu sampel dBm ke riwayat (rata-rata berjalan per jam, aman terhadap perubahan jam mundur); simpan [keep] jam terakhir. */
fun addSignalSample(log: List<SignalHour>, hour: String, dbm: Int, keep: Int = 168): List<SignalHour> {
    val idx = log.indexOfFirst { it.hour == hour }
    val updated = if (idx >= 0) {
        val cur = log[idx]
        val avg = Math.round((cur.avgDbm.toDouble() * cur.samples + dbm) / (cur.samples + 1)).toInt()
        log.toMutableList().apply { this[idx] = cur.copy(avgDbm = avg, samples = cur.samples + 1) }
    } else {
        (log + SignalHour(hour, dbm, 1)).sortedBy { it.hour }
    }
    return updated.takeLast(keep)
}

/** Perkiraan level 0–4 dari dBm seluler (ambang umum RSRP LTE). */
fun cellLevelOf(dbm: Int): Int = when {
    dbm >= -85 -> 4
    dbm >= -95 -> 3
    dbm >= -105 -> 2
    dbm >= -115 -> 1
    else -> 0
}

// ───────────────────────────── Arti angka sinyal ─────────────────────────────

enum class Grade(val label: String) { GOOD("Bagus"), MID("Sedang"), BAD("Lemah") }

/** Satu jenis angka sinyal: arti singkat, penjelasan, dan batas Bagus/Sedang (di bawahnya Lemah). */
data class SignalMetric(
    val keys: List<String>,
    val title: String,
    val short: String,
    val long: String,
    val good: Int,
    val mid: Int,
    val unit: String,
) {
    fun grade(v: Int): Grade = when {
        v >= good -> Grade.GOOD
        v >= mid -> Grade.MID
        else -> Grade.BAD
    }

    val ranges: String get() = "Bagus: ≥ $good $unit · Sedang: $mid s/d < $good $unit · Lemah: < $mid $unit"
}

val SIGNAL_METRICS = listOf(
    SignalMetric(
        listOf("RSRP", "SS-RSRP"), "RSRP / SS-RSRP (dBm)", "Kekuatan sinyal dari menara",
        "Seberapa kuat sinyal menara yang sampai ke HP. Menentukan sinyal bertahan atau putus, terutama di dalam ruangan.",
        good = -90, mid = -105, unit = "dBm",
    ),
    SignalMetric(
        listOf("RSRQ", "SS-RSRQ"), "RSRQ / SS-RSRQ (dB)", "Kualitas sinyal (kepadatan menara)",
        "Seberapa bersih sinyal dibanding seluruh sinyal yang diterima. Turun bila menara sedang ramai atau banyak sinyal tetangga.",
        good = -10, mid = -15, unit = "dB",
    ),
    SignalMetric(
        listOf("SNR", "SS-SINR"), "SNR / SS-SINR (dB)", "Sinyal dibanding gangguan",
        "Perbandingan sinyal yang berguna dengan gangguan (noise/interferensi). Paling berpengaruh ke kecepatan internet. Di sini angka positif, makin besar makin baik.",
        good = 13, mid = 0, unit = "dB",
    ),
)

fun metricOf(key: String): SignalMetric? = SIGNAL_METRICS.firstOrNull { key in it.keys }

const val SIGNAL_HELP_MINUS =
    "dBm adalah satuan daya dibanding 1 miliwatt. Sinyal yang sampai ke HP sangat kecil (jauh di bawah 1 miliwatt), jadi angkanya minus. " +
        "Makin dekat ke 0 makin kuat: -80 dBm lebih kuat daripada -110 dBm. Setiap naik 10 berarti sinyal 10 kali lebih kuat."

const val SIGNAL_HELP_HOW =
    "Modem HP terus mengukur sinyal referensi yang dipancarkan menara. Android menyediakan hasilnya, dan Amier Monitor membacanya setiap 2 detik. " +
        "Angka bisa naik-turun karena posisi, tembok, cuaca, dan ramainya pengguna."

const val SIGNAL_HELP_PRIORITY =
    "RSRP menentukan sinyal tetap tersambung. SNR/SINR menentukan kencang tidaknya internet. " +
        "RSRP kuat tapi SNR rendah biasanya berarti menara ramai atau banyak gangguan."


// ───────────────────────────── Ping, jitter, packet loss ─────────────────────────────

/** Ringkasan ping dari beberapa percobaan terakhir (null = gagal / paket hilang). */
data class PingStats(val avg: Long?, val jitter: Long?, val lossPct: Int, val count: Int)

fun pingStats(samples: List<Long?>): PingStats {
    val ok = samples.filterNotNull()
    val avg = if (ok.isEmpty()) null else ok.average().toLong()
    val jitter = if (ok.size < 2) null else ok.zipWithNext { a, b -> kotlin.math.abs(a - b) }.average().toLong()
    val loss = if (samples.isEmpty()) 0 else (samples.count { it == null } * 100 / samples.size)
    return PingStats(avg, jitter, loss, samples.size)
}

/** Penilaian untuk angka yang makin kecil makin baik (ping, jitter, loss). */
fun gradeLow(v: Long, good: Long, mid: Long): Grade = when {
    v <= good -> Grade.GOOD
    v <= mid -> Grade.MID
    else -> Grade.BAD
}

fun pingGrade(ms: Long) = gradeLow(ms, 50, 100)
fun jitterGrade(ms: Long) = gradeLow(ms, 10, 30)
fun lossGrade(pct: Int) = gradeLow(pct.toLong(), 0, 2)

const val PING_HELP =
    "Ping: waktu bolak-balik data ke server (ms). Bagus: 50 ms ke bawah · Sedang: 51–100 · Lemah: di atas 100.\n\n" +
        "Jitter: seberapa naik-turun ping dari satu percobaan ke berikutnya. Bagus: 10 ms ke bawah · Sedang: 11–30 · Lemah: di atas 30. " +
        "Jitter tinggi membuat game patah-patah dan suara telepon putus-putus.\n\n" +
        "Packet loss: persen percobaan yang gagal tersambung. Bagus: 0% · Sedang: 1–2% · Lemah: di atas 2%.\n\n" +
        "Diukur dengan sambungan TCP ke host ping setiap 2 detik selama tab Jaringan terbuka (30 percobaan terakhir)."

/** Pilihan host ping cepat di tab Jaringan & Pengaturan. */
val PING_PRESETS = listOf("1.1.1.1", "8.8.8.8", "9.9.9.9")

/** true bila ping terbaru melonjak drastis (>2× rata-rata dan >80 ms). */
fun isPingSpike(latest: Long?, avg: Long?): Boolean =
    latest != null && avg != null && avg > 0L && latest > 80L && latest >= avg * 2L

/** Format kecepatan super ringkas untuk speed meter melayang, mis. "2,4M", "512K", "0K". */
fun compactSpeed(bytesPerSec: Long): String {
    if (bytesPerSec < 1000) return "0K"
    val (v, u) = scaled(bytesPerSec, listOf("B", "K", "M", "G"))
    val text = if (v < 10) String.format(ID, "%.1f", v) else String.format(ID, "%.0f", v)
    return "$text$u"
}

/** Catatan perpindahan band aktif, mis. "4G B3" -> "5G n40 · 4G B3". */
data class BandChange(val time: Long, val from: String, val to: String) {
    fun encode(): String = "$time|${from.replace("|", " ").replace(";", " ")}|${to.replace("|", " ").replace(";", " ")}"

    companion object {
        fun decode(s: String): BandChange? {
            val p = s.split("|")
            if (p.size != 3) return null
            val t = p[0].toLongOrNull() ?: return null
            if (p[1].isBlank() || p[2].isBlank()) return null
            return BandChange(t, p[1], p[2])
        }
    }
}

/** Tambah catatan perpindahan band bila label berbeda dari sebelumnya (terbaru di depan). */
fun recordBandChange(lastBands: String, newBands: String, log: List<BandChange>, nowMs: Long, keep: Int = 20): List<BandChange> {
    if (lastBands.isBlank() || newBands.isBlank() || lastBands == newBands) return log
    return (listOf(BandChange(nowMs, lastBands, newBands)) + log).take(keep)
}

/** true bila jam [hour] (0–23) berada dalam rentang jam hening [startHour]..[endHour] (mendukung lintas tengah malam). */
fun isQuietNow(hour: Int, startHour: Int, endHour: Int): Boolean {
    if (startHour == endHour) return false
    return if (startHour < endHour) hour in startHour until endHour
    else hour >= startHour || hour < endHour
}

/** Format usia singkat dalam bahasa Indonesia, mis. "baru saja", "5 mnt lalu", "2 jam lalu". */
fun relativeAge(atMs: Long, nowMs: Long): String {
    if (atMs <= 0L) return "Belum ada data"
    val diffSec = ((nowMs - atMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "baru saja"
        diffSec < 3600L -> "${diffSec / 60L} mnt lalu"
        diffSec < 86_400L -> "${diffSec / 3600L} jam lalu"
        else -> "${diffSec / 86_400L} hari lalu"
    }
}

