package com.amier.monitor

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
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
        home(dark = false, quotaGb = 100f, update = Release(9, "Amier Monitor", "https://example.com", null))
        rule.onNodeWithText("Versi baru tersedia").assertIsDisplayed()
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
                AboutScreen(status = UpdateStatus.Latest, onCheck = {}, onOpenReleases = {}, onUpdate = {}, onBack = {})
            }
        }
        rule.onNodeWithText("By: Amier Cassanova").assertIsDisplayed()
        rule.onNodeWithText("Kamu sudah memakai versi terbaru.").assertIsDisplayed()
        shot("6-tentang")
    }
}
