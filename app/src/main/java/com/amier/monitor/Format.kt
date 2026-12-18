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
