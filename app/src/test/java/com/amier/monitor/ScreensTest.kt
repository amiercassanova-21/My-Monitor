package com.amier.monitor

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/**
 * Menjalankan layar sungguhan di Robolectric (tanpa HP) dengan data contoh:
 * memastikan layar tidak crash dan isinya tampil, lalu menyimpan gambar layar ke app/build/screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, 12, 18)
    private val gb = 1_000_000_000L
    private val snap = Snapshot(
        today = Usage(5_590_000_000, 2_150_000_000),
        cycle = Usage(72_100_000_000, 36_500_000_000),
        cycleFrom = LocalDate.of(2026, 12, 1),
    )
    private val pattern = listOf(2.81, 1.12, 2.81, 2.24, 2.46, 2.34, 0.75, 4.05, 1.04, 1.86, 3.01, 1.45, 1.25, 3.3, 1.42, 0.6, 0.0, 2.63)

    private fun days(from: LocalDate, to: LocalDate): List<DayUsage> {
        val out = ArrayList<DayUsage>()
        var d = from
        var i = 0
        while (!d.isAfter(to)) {
            val w = (pattern[i % pattern.size] * gb).toLong()
            out += DayUsage(d, Usage(if (i % 3 == 0) w / 4 else 0, w))
            d = d.plusDays(1); i++
        }
        return out
    }

    private val apps = listOf(
        AppUsage(10100, "YouTube", null, Usage(3 * gb, 12 * gb), bg = 800_000_000),
        AppUsage(10101, "WhatsApp", null, Usage(1 * gb, 2 * gb), bg = 1_500_000_000),
        AppUsage(1000, "Sistem Android", null, Usage(200_000_000, 900_000_000), bg = 400_000_000),
        AppUsage(10102, "Chrome", null, Usage(150_000_000, 700_000_000), bg = 0),
    )

    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = File("build/screenshots").apply { mkdirs() }
        val bmp: Bitmap? = try {
            rule.onRoot().captureToImage().asAndroidBitmap()
        } catch (e: Throwable) {
            // Cadangan: gambar ulang tampilan aktivitas ke bitmap.
            try {
                val v = rule.activity.window.decorView
                Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
            } catch (e2: Throwable) {
                println("Gambar layar $name gagal: $e / $e2"); null
            }
        }
        bmp?.let { b -> File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    private fun home(dark: Boolean, quotaGb: Float = 0f, update: Release? = null) {
        rule.setContent {
            AppTheme(dark) {
                HomeScreen(
                    speed = Speed(2_400_000, 180_000),
                    snap = snap,
                    week = days(today.minusDays(6), today),
                    hasAccess = true,
                    quotaGb = quotaGb,
                    update = update,
                    onOpenUsageAccess = {}, onOpenSettings = {}, onOpenHistory = {}, onUpdate = {},
                    onShare = {},
                )
            }
        }
    }

    @Test fun berandaGelap() {
        home(dark = true)
        // Kartu cek kuota operator sudah dihapus (butuh aplikasi lain).
        rule.onAllNodesWithText("Sisa kuota operator").assertCountEquals(0)
        rule.onNodeWithText("7,74 GB").assertIsDisplayed()
        rule.onNodeWithText("7 hari terakhir").assertIsDisplayed()
        rule.onNodeWithText("By: Amier Cassanova").assertIsDisplayed()
        shot("1-beranda-gelap")
    }

    @Test fun berandaTerangDenganKuotaDanUpdate() {
        home(dark = false, quotaGb = 100f, update = Release(9, "Amier Monitor 1.2.0 (build 9)", "https://example.com", null))
        rule.onNodeWithText("Versi baru tersedia").assertIsDisplayed()
        rule.onNodeWithText("Versi 1.2.0").assertIsDisplayed()
        rule.onNodeWithText("Kuota paket: 72,1 GB dari 100 GB (72%)").assertIsDisplayed()
        shot("2-beranda-terang-kuota")
    }

    @Test fun riwayatPerTanggalDanPerAplikasi() {
        rule.setContent {
            AppTheme(true) {
                HistoryScreen(
                    cycleDay = 1,
                    loadDays = { f, t -> days(f, t) },
                    loadApps = { _, _ -> apps },
                    appIcon = { null },
                    onBack = {},
                    today = today,
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("1 Des – 18 Des").assertIsDisplayed()
        shot("3-riwayat-per-tanggal")
        rule.onNodeWithText("Per aplikasi").performClick()
        rule.onNodeWithText("YouTube").assertIsDisplayed()
        rule.onNodeWithText("Latar belakang").assertExists()
        shot("4-riwayat-per-aplikasi")
    }

    @Test fun riwayatKetukTanggalPerbaruiAplikasi() {
        val calls = ArrayList<Pair<LocalDate, LocalDate>>()
        val todayApps = listOf(AppUsage(10200, "TikTok Hari Ini", null, Usage(2 * gb, 0), bg = 0))
        rule.setContent {
            AppTheme(true) {
                HistoryScreen(
                    cycleDay = 1,
                    loadDays = { f, t -> days(f, t) },
                    loadApps = { f, t ->
                        calls += f to t
                        if (f == today && t == today) todayApps else apps
                    },
                    appIcon = { null },
                    onBack = {},
                    today = today,
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Per aplikasi").performClick()
        rule.onNodeWithText("YouTube").assertIsDisplayed()
        // Ketuk batang paling kanan (hari ini).
        rule.onNodeWithText("Ketuk batang untuk rincian").assertIsDisplayed()
        val hintBounds = rule.onNodeWithText("Ketuk batang untuk rincian").fetchSemanticsNode().boundsInRoot
        val rightLabelBounds = rule.onNodeWithText("18 Des").fetchSemanticsNode().boundsInRoot
        val tapY = hintBounds.top - 80f
        val tapX = rightLabelBounds.right - 4f
        rule.onRoot().performTouchInput {
            click(androidx.compose.ui.geometry.Offset(tapX, tapY))
        }
        rule.waitForIdle()
        assertEquals("Calls were: $calls", true, calls.contains(today to today))
        rule.onNodeWithText("TikTok Hari Ini").assertIsDisplayed()
        rule.onAllNodesWithText("YouTube").assertCountEquals(0)
        rule.onNodeWithText("Lihat semua").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("YouTube").assertIsDisplayed()
    }

    @Test fun pengaturan() {
        val changes = ArrayList<SettingChange>()
        val state = SettingsState(
            themeMode = Prefs.THEME_DARK, cycleDay = 1, quotaGb = 100f, quotaAlertOn = true,
            pingOn = true, pingHost = "1.1.1.1", bgAlertOn = true, bgAlertMb = 500, weeklyOn = true,
            floatOn = false, floatAllowed = false, speedTestOn = true, speedGraphOn = true, signalLogOn = true,
            publicIpOn = true, batteryFree = false,
        )
        rule.setContent {
            AppTheme(true) {
                SettingsScreen(
                    state = state, onChange = { changes += it }, onOpenCellular = {}, onOpenOverlayPermission = {},
                    onOpenBattery = {}, onOpenAbout = {}, onOpenBgWhitelist = {}, onBack = {},
                )
            }
        }
        rule.onNodeWithText("Mode warna").assertIsDisplayed()
        rule.onNodeWithText("100 GB").assertIsDisplayed()
        // Sakelar notifikasi & kecepatan di status bar sudah dihapus (selalu aktif).
        rule.onAllNodesWithText("Notifikasi & kecepatan di status bar").assertCountEquals(0)
        shot("5-pengaturan")
        rule.onNodeWithText("Notifikasi selalu di atas").performScrollTo().performClick()
        rule.onNodeWithText("Ping live").performScrollTo().performClick()
        assertEquals(listOf(SettingChange.NotifTop(false), SettingChange.Ping(false)), changes)
        rule.onNodeWithText("Mode warna").performClick()
        rule.onNodeWithText("Terang").assertIsDisplayed()
        shot("5b-pengaturan-dialog")
    }

    @Test fun jaringanDanKunciJaringan() {
        val info = NetInfo(
            operator = "XL Axiata", cellType = "4G", cellDbm = -97, cellLevel = 3,
            cellDetail = listOf("RSRP" to "-97 dBm", "RSRQ" to "-11 dB", "SNR" to "12 dB"),
            wifiDbm = -58, active = "WiFi", vpn = true,
            wifiFreqMhz = 5180, wifiLinkMbps = 866,
        )
        rule.setContent {
            AppTheme(true) {
                NetworkScreen(
                    info = info, ping = 32, pingOn = true, pingHost = "1.1.1.1",
                    ip = IpState.Ready(PublicIp("203.0.113.7", "PT XL Axiata", "Jakarta, Indonesia")),
                    onRefreshIp = {}, onOpenCellular = {}, onOpenBand = {},
                    activeBands = "5G n40 · 4G B3",
                    lastBandChange = BandChange(1_766_070_000_000, "4G B3", "5G n40 · 4G B3"),
                    bandLog = listOf(
                        BandChange(1_766_070_000_000, "4G B3", "5G n40 · 4G B3"),
                        BandChange(1_766_069_000_000, "4G B1", "4G B3"),
                    ),
                    pingStats = pingStats(listOf(30L, 34L, null, 28L, 41L, 33L)),
                    onPickPingHost = {},
                    sims = SimView.Ready(listOf(SimInfo(2, "Telkomsel", "4G", -88, 3, false))),
                    speedHistory = (0 until 60).map { Speed(((kotlin.math.sin(it / 6.0) + 1.3) * 900_000).toLong(), ((kotlin.math.cos(it / 5.0) + 1.2) * 150_000).toLong()) },
                    speedSeq = 59L,
                    signalLog = (0 until 20).map { h ->
                        SignalHour(hourKey(java.time.LocalDateTime.of(2026, 12, 19, 10, 0).minusHours((19 - h).toLong())), -118 + (h * 37 % 45), 60)
                    },
                    now = java.time.LocalDateTime.of(2026, 12, 19, 10, 30),
                )
            }
        }
        // "-97 dBm" tampil dua kali: angka utama & baris RSRP.
        rule.onAllNodesWithText("-97 dBm").assertCountEquals(2)
        rule.onNodeWithText("5 GHz", substring = true).assertExists()
        rule.onNodeWithText("866 Mbps", substring = true).assertExists()
        rule.onNodeWithText("Jitter").assertExists()
        rule.onNodeWithText("16%").assertExists()
        rule.onNodeWithText("SIM 2").assertExists()
        rule.onNodeWithText("Kecepatan 60 detik terakhir").assertIsDisplayed()
        rule.onNodeWithText("Riwayat sinyal 24 jam").assertExists()
        rule.onNodeWithText("7 hari").assertExists()
        rule.onNodeWithText("Band aktif: 5G n40 · 4G B3").assertIsDisplayed()
        rule.onNodeWithText("Kekuatan sinyal dari menara").assertExists()
        rule.onNodeWithText("Perpindahan terakhir").performClick()
        rule.onNodeWithText("Riwayat perpindahan band").assertExists()
        rule.onNodeWithText("Tutup").performClick()
        rule.onNodeWithText("Sembunyikan").performScrollTo().performClick()
        rule.onNodeWithText("•••.•••.•••.•••").assertExists()
        rule.onNodeWithText("Tampilkan").performClick()
        shot("8-jaringan")
        rule.onAllNodesWithContentDescription("Arti angka sinyal")[0].performScrollTo().performClick()
        rule.onNodeWithText("Kenapa angkanya minus?").assertExists()
        rule.waitForIdle()
        try {
            val b = rule.onNode(androidx.compose.ui.test.isDialog()).captureToImage().asAndroidBitmap()
            File(File("build/screenshots").apply { mkdirs() }, "8b-arti-sinyal.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: Throwable) {
            println("Gambar dialog gagal: $e")
        }
    }

    @Test fun lockBand() {
        val t = BandTracker()
        // 5 putaran: B3 stabil & kuat, B40 naik-turun, n40 aktif, B1 lemah.
        repeat(5) { i ->
            t.add(
                listOf(
                    CellObs(BandId(Rat.G4, 3), true, BandSample(-86 + i % 2, 14, -9)),
                    CellObs(BandId(Rat.G4, 40), false, BandSample(listOf(-92, -108, -95, -110, -99)[i], 4, -13)),
                    CellObs(BandId(Rat.G4, 1), false, BandSample(-117, -3, -18)),
                    CellObs(BandId(Rat.G5, 40), true, BandSample(-89, 16, -10)),
                    CellObs(BandId(Rat.G5, 1), false, BandSample(-104, 3, -14)),
                ),
            )
        }
        rule.setContent {
            AppTheme(true) {
                BandScreen(BandView(true, "SIM 1", t.stats()), {}, {}, {}, {}, {})
            }
        }
        rule.onNodeWithText("Band aktif saat ini").assertIsDisplayed()
        rule.onNodeWithText("4G · B3").assertExists()
        rule.onNodeWithText("5G · n40").assertExists()
        shot("11-lock-band")
        rule.onNodeWithText("Pilih yang terbaik").performClick()
        rule.onNodeWithText("LTE Mode (4G): FDD3", substring = true).assertExists()
        rule.onNodeWithText("NR Mode (5G): N40", substring = true).assertExists()
        shot("11b-lock-band-dipilih")
    }

    @Test fun lockBandTersimpanDanPeringatanJangkar() {
        val t = BandTracker()
        repeat(4) {
            t.add(
                listOf(
                    CellObs(BandId(Rat.G4, 3), true, BandSample(-105, 0, -14)),
                    CellObs(BandId(Rat.G4, 1), false, BandSample(-114, -3, -17)),
                    CellObs(BandId(Rat.G5, 1), false, BandSample(-100, 12, -11)),
                    // 5G NSA: band tidak dilaporkan, disimpulkan n40 dari band dikunci.
                    CellObs(BandId(Rat.G5, 40), true, BandSample(-88, 21, -11)),
                ),
            )
        }
        val locked = setOf(BandId(Rat.G4, 1), BandId(Rat.G4, 3), BandId(Rat.G5, 40))
        rule.setContent {
            AppTheme(true) {
                BandScreen(
                    BandView(true, "SIM 1", t.stats(), locked = locked, lockedAt = "21 Des, 22.40", inferred = BandId(Rat.G5, 40), nrPresent = true, rounds = 4),
                    {}, {}, {}, {}, {},
                )
            }
        }
        rule.onNodeWithText("Band dikunci").assertIsDisplayed()
        rule.onNodeWithText("Lock berhasil").assertIsDisplayed()
        rule.onNodeWithText("5G · n40").assertExists()
        shot("13-lock-band-tersimpan")
        rule.onNodeWithText("Tampilkan semua band 4G", substring = true).performScrollTo().performClick()
        rule.onNodeWithText("B66").assertExists()
        shot("13b-lock-band-semua")
        // Hilangkan centang B1 & B3 → hanya 5G → peringatan jangkar muncul.
        rule.onAllNodesWithText("B3")[0].performScrollTo().performClick()
        rule.onAllNodesWithText("B1")[0].performScrollTo().performClick()
        rule.onNodeWithText("Tambahkan minimal 1 band 4G", substring = true).assertExists()
    }

    @Test fun lockBand5gTakTerbacaDanHilang() {
        val t = BandTracker()
        repeat(3) {
            t.add(
                listOf(
                    CellObs(BandId(Rat.G4, 3), true, BandSample(-104, 9, -10)),
                    CellObs(BandId(Rat.G5, 1), false, BandSample(-90, 14, -10)),
                    CellObs(BandId(Rat.G5, 0), true, BandSample(-88, 21, -11)),
                ),
            )
        }
        rule.setContent {
            AppTheme(true) {
                BandScreen(
                    BandView(true, "SIM 1", t.stats(), locked = setOf(BandId(Rat.G4, 3), BandId(Rat.G5, 1)), nrPresent = false, rounds = 5),
                    {}, {}, {}, {}, {},
                )
            }
        }
        rule.onNodeWithText("5G · band ?").assertExists()
        rule.onNodeWithText("5G hilang setelah lock").assertExists()
        rule.onNodeWithText("menara sekitar", substring = true).assertExists()
        shot("14-lock-band-5g-nsa")
    }

    @Test fun lockBandTanpaIzin() {
        rule.setContent {
            AppTheme(false) { BandScreen(BandView(false, null, emptyList()), {}, {}, {}, {}, {}) }
        }
        rule.onNodeWithText("Izinkan lokasi").assertIsDisplayed()
        shot("12-lock-band-izin")
    }

    @Test fun kunciJaringan() {
        rule.setContent {
            AppTheme(true) { CellularScreen({}, {}, {}, {}, {}) }
        }
        rule.onNodeWithText("Info radio (Android 11 ke atas)").assertIsDisplayed()
        shot("9-kunci-jaringan")
    }

    @Test fun tesKecepatan() {
        val hist = listOf(
            SpeedResult(1_766_070_000_000, 24, 48.2, 12.6, "WiFi"),
            SpeedResult(1_766_060_000_000, 31, 96.4, 21.3, "Seluler", "5G n40 · 4G B3"),
            SpeedResult(1_766_050_000_000, 35, 82.0, 18.8, "Seluler", "5G n40 · 4G B3"),
            SpeedResult(1_766_000_000_000, 41, 22.5, 8.1, "Seluler", "4G B3"),
        )
        rule.setContent {
            AppTheme(true) {
                SpeedTestScreen(state = TestState.Done(hist[0]), onCellular = true, history = hist, onStart = {}, onStop = {})
            }
        }
        rule.onNodeWithText("Mulai tes").assertIsDisplayed()
        rule.onNodeWithText("Perbandingan per band").assertExists()
        rule.onNodeWithText("2× tes · ping 33 ms · tercepat").assertExists()
        shot("10-tes-kecepatan")
    }

    @Test fun tentang() {
        rule.setContent {
            AppTheme(false) {
                AboutScreen(status = UpdateStatus.Latest, onCheck = {}, onUpdate = {}, onBack = {})
            }
        }
        rule.onNodeWithText("By: Amier Cassanova").assertIsDisplayed()
        rule.onNodeWithText("Kamu sudah memakai versi terbaru.").assertIsDisplayed()
        // Catatan perubahan hanya versi terbaru.
        rule.onNodeWithText(CHANGELOG.first().first).assertExists()
        rule.onAllNodesWithText("1.0.0").assertCountEquals(0)
        rule.onAllNodesWithText("build", substring = true, ignoreCase = true).assertCountEquals(0)
        rule.onAllNodesWithText("Halaman rilis GitHub").assertCountEquals(0)
        shot("6-tentang")
    }

    /** Ikon status bar untuk beberapa kecepatan, digambar 1:1 lalu diperbesar 4× di atas latar gelap. */
    @Test fun ikonStatusBar() {
        val size = 72
        val speeds = listOf(0L, 2_400_000L, 512_000L, 12_000_000L)
        val out = Bitmap.createBitmap(size * 4 * speeds.size + 20 * (speeds.size + 1), size * 4 + 40, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(android.graphics.Color.rgb(17, 18, 20))
        speeds.forEachIndexed { i, bps ->
            val icon = MonitorService.speedBitmap(size, bps)
            val big = Bitmap.createScaledBitmap(icon, size * 4, size * 4, true)
            val x = 20f + i * (size * 4 + 20)
            val frame = android.graphics.Paint().apply { color = android.graphics.Color.rgb(60, 60, 60); style = android.graphics.Paint.Style.STROKE }
            c.drawRect(x, 20f, x + size * 4, 20f + size * 4, frame)
            c.drawBitmap(big, x, 20f, null)
            // Teks harus benar-benar tergambar (ada piksel putih).
            var white = 0
            for (px in 0 until size) for (py in 0 until size) if (android.graphics.Color.alpha(icon.getPixel(px, py)) > 128) white++
            org.junit.Assert.assertTrue("Ikon $bps kosong", white > size * size / 20)
        }
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "7-ikon-status-bar.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
