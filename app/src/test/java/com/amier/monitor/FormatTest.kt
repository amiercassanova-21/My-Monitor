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

    @Test fun alamatPing() {
        assertEquals("1.1.1.1" to 443, parseHostPort("1.1.1.1"))
        assertEquals("vps.contoh.id" to 22, parseHostPort(" vps.contoh.id:22 "))
        assertEquals(null, parseHostPort(""))
        assertEquals(null, parseHostPort("host:99999"))
        assertEquals(null, parseHostPort("ho st"))
    }

    @Test fun sinyalDanMingguan() {
        assertEquals("Sangat baik", signalQuality(4))
        assertEquals("Sangat lemah", signalQuality(0))
        assertEquals(4, wifiLevel(-50))
        assertEquals(1, wifiLevel(-85))
        assertEquals("naik 15% dari minggu lalu", weeklyChange(115, 100))
        assertEquals("turun 50% dari minggu lalu", weeklyChange(50, 100))
        assertEquals("belum ada data minggu lalu", weeklyChange(50, 0))
    }

    @Test fun tesKecepatan() {
        assertEquals(8.0, mbps(1_000_000, 1_000_000_000), 0.0001)
        assertEquals("8,00 Mbps", formatMbps(8.0))
        assertEquals("245 Mbps", formatMbps(245.4))
        val r = SpeedResult(1700000000000, 23, 45.5, 12.25, "WiFi")
        assertEquals(r, SpeedResult.decode(r.encode()))
        assertEquals(null, SpeedResult.decode("rusak"))
        // Format baru dengan band, dan data lama (tanpa band) tetap terbaca.
        val b = SpeedResult(1700000000000, 23, 45.5, 12.25, "Seluler", "5G n40 · 4G B3")
        assertEquals(b, SpeedResult.decode(b.encode()))
        assertEquals("", SpeedResult.decode("1700000000000|23|45.5|12.25|WiFi")!!.band)
    }

    @Test fun riwayatSinyal() {
        var log = emptyList<SignalHour>()
        log = addSignalSample(log, "2026-12-19T10", -90)
        log = addSignalSample(log, "2026-12-19T10", -100)
        assertEquals(listOf(SignalHour("2026-12-19T10", -95, 2)), log)
        log = addSignalSample(log, "2026-12-19T11", -80)
        assertEquals(2, log.size)
        assertEquals(SignalHour("2026-12-19T11", -80, 1), log.last())
        // Hanya [keep] jam terakhir yang disimpan.
        assertEquals(listOf("b", "c"), addSignalSample(listOf(SignalHour("a", -1, 1), SignalHour("b", -1, 1)), "c", -1, keep = 2).map { it.hour })
        assertEquals(log.first(), SignalHour.decode(log.first().encode()))
        assertEquals(null, SignalHour.decode("x"))
        assertEquals("2026-12-19T09", hourKey(java.time.LocalDateTime.of(2026, 12, 19, 9, 41)))
        assertEquals(4, cellLevelOf(-80))
        assertEquals(2, cellLevelOf(-100))
        assertEquals(0, cellLevelOf(-120))
    }

    @Test fun rataRataPerBand() {
        val r = listOf(
            SpeedResult(1, 30, 100.0, 20.0, "Seluler", "5G n40 · 4G B3"),
            SpeedResult(2, 40, 80.0, 10.0, "Seluler", "5G n40 · 4G B3"),
            SpeedResult(3, -1, 20.0, 5.0, "Seluler", "4G B3"),
            SpeedResult(4, 10, 300.0, 50.0, "WiFi", "5G n40 · 4G B3"),
        )
        val a = bandAverages(r)
        assertEquals(listOf("5G n40 · 4G B3", "4G B3"), a.map { it.band })
        assertEquals(BandAvg("5G n40 · 4G B3", 2, 90.0, 15.0, 35), a[0])
        assertEquals(BandAvg("4G B3", 1, 20.0, 5.0, -1), a[1])
    }

    @Test fun sanitasiPemisahDanPembulatanSinyal() {
        val r = SpeedResult(1, 10, 5.0, 2.0, "Sel|uler;1", "4G|B3;x")
        val decoded = SpeedResult.decode(r.encode())!!
        assertEquals("Sel uler 1", decoded.net)
        assertEquals("4G B3 x", decoded.band)
        val h = addSignalSample(listOf(SignalHour("2026-12-27T10", -90, 1)), "2026-12-27T10", -91)
        assertEquals(-90, h.single().avgDbm)
        val h2 = addSignalSample(listOf(SignalHour("2026-12-27T10", -90, 2)), "2026-12-27T10", -92)
        assertEquals(-91, h2.single().avgDbm)

        // Jam mundur tidak boleh membuat entri duplikat.
        val merged = addSignalSample(
            listOf(SignalHour("2026-12-27T09", -90, 1), SignalHour("2026-12-27T10", -85, 1)),
            "2026-12-27T09",
            -94,
        )
        assertEquals(2, merged.size)
        assertEquals(SignalHour("2026-12-27T09", -92, 2), merged[0])

        val full = SpeedResult(123L, 22L, 88.5, 24.0, "Seluler", "5G n40", jitterMs = 6L, server = "Cloudflare")
        assertEquals(full, SpeedResult.decode(full.encode()))
        assertEquals("2,4 GHz", formatWifiBand(2412))
        assertEquals("5 GHz", formatWifiBand(5180))
        assertEquals("6 GHz", formatWifiBand(5955))
    }

    @Test fun pingJitterLoss() {
        val s = pingStats(listOf(30L, 34L, null, 28L, 41L, 33L))
        assertEquals(33L, s.avg)
        // selisih berurutan dari yang berhasil: 4, 6, 13, 8 → rata 7
        assertEquals(7L, s.jitter)
        assertEquals(16, s.lossPct)
        assertEquals(6, s.count)
        assertEquals(PingStats(null, null, 0, 0), pingStats(emptyList()))
        assertEquals(Grade.GOOD, pingGrade(33)); assertEquals(Grade.MID, pingGrade(80)); assertEquals(Grade.BAD, pingGrade(150))
        assertEquals(Grade.GOOD, jitterGrade(7)); assertEquals(Grade.BAD, jitterGrade(45))
        assertEquals(Grade.GOOD, lossGrade(0)); assertEquals(Grade.MID, lossGrade(2)); assertEquals(Grade.BAD, lossGrade(16))
    }

    @Test fun helperBaru() {
        assertEquals("0K", compactSpeed(0))
        assertEquals("512K", compactSpeed(512_000))
        assertEquals("2,4M", compactSpeed(2_400_000))
        assertEquals(true, isPingSpike(120L, 30L))
        assertEquals(false, isPingSpike(60L, 25L))
        assertEquals(false, isPingSpike(null, 25L))

        val log = recordBandChange("4G B3", "5G n40 · 4G B3", emptyList(), 1_000_000L)
        assertEquals(1, log.size)
        assertEquals(log.first(), BandChange.decode(log.first().encode()))
        assertEquals(log, recordBandChange("5G n40 · 4G B3", "5G n40 · 4G B3", log, 2_000_000L))

        assertEquals(true, isQuietNow(23, 22, 6))
        assertEquals(true, isQuietNow(3, 22, 6))
        assertEquals(false, isQuietNow(12, 22, 6))
        assertEquals(false, isQuietNow(10, 10, 10))
        assertEquals(true, isQuietNow(14, 13, 15))

        assertEquals("baru saja", relativeAge(10_000L, 40_000L))
        assertEquals("5 mnt lalu", relativeAge(0L + 1_000L, 301_000L))
        assertEquals("2 jam lalu", relativeAge(1_000L, 7_201_000L))

        val apps = listOf(
            AppUsage(1, "YouTube", "com.yt", Usage(100, 900), bg = 50),
            AppUsage(2, "WhatsApp", "com.wa", Usage(400, 100), bg = 300),
            AppUsage(3, "Chrome", "com.ch", Usage(0, 500), bg = 0),
        )
        assertEquals(listOf("WhatsApp", "YouTube"), filterApps(apps, "", AppFilter.MOBILE).map { it.name })
        assertEquals(listOf("WhatsApp", "YouTube"), filterApps(apps, "", AppFilter.BG).map { it.name })
        assertEquals(listOf("Chrome"), filterApps(apps, "chr", AppFilter.ALL).map { it.name })
    }
}
