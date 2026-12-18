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
        assertEquals("2,4" to "MB/s", speedParts(2_400_000))
    }

    @Test fun biayaDanRupiah() {
        assertEquals(5000.0, costOf(1_000_000_000, 5000), 0.001)
        assertEquals("Rp12.345", formatRupiah(12_345.4))
        assertEquals("Rp2.500", formatRupiah(costOf(500_000_000, 5000)))
    }
}
