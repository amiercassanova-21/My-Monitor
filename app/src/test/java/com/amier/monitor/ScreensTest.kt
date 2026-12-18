package com.amier.monitor

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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
        AppUsage(10100, "YouTube", null, Usage(3 * gb, 12 * gb)),
        AppUsage(10101, "WhatsApp", null, Usage(1 * gb, 2 * gb)),
        AppUsage(1000, "Sistem Android", null, Usage(200_000_000, 900_000_000)),
        AppUsage(10102, "Chrome", null, Usage(150_000_000, 700_000_000)),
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
                )
            }
        }
    }

    @Test fun berandaGelap() {
        home(dark = true)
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
        shot("4-riwayat-per-aplikasi")
    }

    @Test fun pengaturanDanTentang() {
        val prefs = Prefs(RuntimeEnvironment.getApplication())
        var quota = -1f
        rule.setContent {
            AppTheme(true) {
                SettingsScreen(
                    prefs = prefs, themeMode = Prefs.THEME_SYSTEM, batteryFree = false,
                    onTheme = {}, onMonitorChange = {}, onQuotaChange = { quota = it },
                    onOpenBattery = {}, onOpenAbout = {}, onBack = {},
                )
            }
        }
        rule.onNodeWithText("Mode warna").assertIsDisplayed()
        rule.onNodeWithText("Kuota paket seluler (GB)").assertIsDisplayed()
        shot("5-pengaturan")
        assertEquals(-1f, quota)
    }

    @Test fun tentang() {
        rule.setContent {
            AppTheme(false) {
                AboutScreen(status = UpdateStatus.Latest, onCheck = {}, onUpdate = {}, onBack = {})
            }
        }
        rule.onNodeWithText("By: Amier Cassanova").assertIsDisplayed()
        rule.onNodeWithText("Kamu sudah memakai versi terbaru.").assertIsDisplayed()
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
