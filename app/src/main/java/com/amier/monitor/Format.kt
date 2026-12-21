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
data class SpeedResult(val time: Long, val pingMs: Long, val down: Double, val up: Double, val net: String) {
    fun encode() = "$time|$pingMs|$down|$up|$net"

    companion object {
        fun decode(s: String): SpeedResult? {
            val p = s.split("|")
            if (p.size != 5) return null
            return SpeedResult(
                p[0].toLongOrNull() ?: return null,
                p[1].toLongOrNull() ?: return null,
                p[2].toDoubleOrNull() ?: return null,
                p[3].toDoubleOrNull() ?: return null,
                p[4],
            )
        }
    }
}

/** Rata-rata kekuatan sinyal seluler dalam satu jam. [hour] contoh "2026-12-19T10". */
data class SignalHour(val hour: String, val avgDbm: Int, val samples: Int) {
    fun encode() = "$hour|$avgDbm|$samples"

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

/** Tambah satu sampel dBm ke riwayat (rata-rata berjalan per jam); simpan [keep] jam terakhir (bawaan 7 hari). */
fun addSignalSample(log: List<SignalHour>, hour: String, dbm: Int, keep: Int = 168): List<SignalHour> {
    val last = log.lastOrNull()
    val updated = if (last != null && last.hour == hour) {
        val avg = ((last.avgDbm.toLong() * last.samples + dbm) / (last.samples + 1)).toInt()
        log.dropLast(1) + last.copy(avgDbm = avg, samples = last.samples + 1)
    } else {
        log + SignalHour(hour, dbm, 1)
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

    val ranges: String get() = "Bagus: $good $unit ke atas · Sedang: $mid s/d $good $unit · Lemah: di bawah $mid $unit"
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
