package com.amier.monitor

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class FormatTest {
    private fun d(s: String) = LocalDate.parse(s)

    @Test fun siklusMulaiTanggal1() {
        assertEquals(d("2026-12-01"), cycleStart(d("2026-12-18"), 1))
        assertEquals(d("2026-12-01"), cycleStart(d("2026-12-01"), 1))
    }

    @Test fun siklusBelumSampaiTanggalReset_pakaiBulanLalu() {
        assertEquals(d("2026-11-20"), cycleStart(d("2026-12-18"), 20))
        assertEquals(d("2026-12-20"), cycleStart(d("2026-12-20"), 20))
    }

    @Test fun siklusMelewatiTahun() {
        assertEquals(d("2025-12-25"), cycleStart(d("2026-01-05"), 25))
    }

    @Test fun tanggal31DiBulanPendek_pakaiHariTerakhir() {
        assertEquals(d("2027-02-28"), cycleStart(d("2027-02-28"), 31))
        assertEquals(d("2027-02-28"), cycleStart(d("2027-03-15"), 31))
        assertEquals(d("2027-03-31"), cycleStart(d("2027-03-31"), 31))
    }

    @Test fun formatByte() {
        assertEquals("0 B", formatBytes(0))
        assertEquals("999 B", formatBytes(999))
        assertEquals("1,50 KB", formatBytes(1_500))
        assertEquals("320 MB", formatBytes(320_000_000))
        assertEquals("1,24 GB", formatBytes(1_240_000_000))
        assertEquals("12,5 GB", formatBytes(12_500_000_000))
    }

    @Test fun formatKecepatan() {
        assertEquals("0 KB/s", formatSpeed(0))
        assertEquals("0 KB/s", formatSpeed(999))
        assertEquals("1,0 KB/s", formatSpeed(1_000))
        assertEquals("512 KB/s", formatSpeed(512_000))
        assertEquals("2,4 MB/s", formatSpeed(2_400_000))
        assertEquals("2,4" to "MB", speedParts(2_400_000))
        assertEquals("512" to "KB", speedParts(512_000))
        assertEquals("0" to "KB", speedParts(10))
    }

    @Test fun rentangRiwayat() {
        val today = d("2026-12-18")
        assertEquals(d("2026-12-01") to today, rangeDates(Range.CYCLE, today, 1))
        assertEquals(d("2026-11-19") to today, rangeDates(Range.DAYS30, today, 1))
        assertEquals(d("2026-11-01") to d("2026-11-30"), rangeDates(Range.PREV_CYCLE, today, 1))
        assertEquals(d("2026-10-20") to d("2026-11-19"), rangeDates(Range.PREV_CYCLE, today, 20))
    }

    @Test fun peringatanKuota() {
        val q = 100L
        assertEquals(null, alertLevel(49, q, 0))
        assertEquals(50, alertLevel(50, q, 0))
        assertEquals(null, alertLevel(60, q, 50))
        assertEquals(90, alertLevel(95, q, 50))
        assertEquals(100, alertLevel(130, q, 90))
        assertEquals(null, alertLevel(130, q, 100))
        assertEquals(null, alertLevel(130, 0, 0))
    }

    @Test fun nomorBuildDanKuota() {
        assertEquals(12, buildNumberOf("build-12"))
        assertEquals(null, buildNumberOf("v1.0.0"))
        assertEquals("1.1.0", versionOf("Amier Monitor 1.1.0 (build 5)"))
        assertEquals(null, versionOf("Amier Monitor"))
        assertEquals(100_000_000_000L, quotaBytesOf(100f))
        assertEquals(12.5f, parseGb("12,5"))
        assertEquals(0f, parseGb("abc"))
        assertEquals(0f, parseGb(""))
    }
}
