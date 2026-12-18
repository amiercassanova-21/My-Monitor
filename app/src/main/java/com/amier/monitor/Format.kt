package com.amier.monitor

import java.text.NumberFormat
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
    return "$v $u"
}

/** Angka & satuan kecepatan yang pendek untuk ikon status bar. */
fun speedParts(bytesPerSec: Long): Pair<String, String> {
    if (bytesPerSec < 1000) return "0" to "KB/s"
    val (v, u) = scaled(bytesPerSec, listOf("B/s", "KB/s", "MB/s", "GB/s"))
    val text = if (v < 10) String.format(ID, "%.1f", v) else String.format(ID, "%.0f", v)
    return text to u
}

/** Rupiah tanpa desimal, contoh: Rp12.345. */
fun formatRupiah(value: Double): String {
    val f = NumberFormat.getIntegerInstance(ID)
    return "Rp" + f.format(Math.round(value))
}

/** Estimasi biaya seluler: harga per GB (1 GB = 1.000.000.000 B). */
fun costOf(mobileBytes: Long, pricePerGb: Long): Double = mobileBytes / 1e9 * pricePerGb
