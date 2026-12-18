package com.amier.monitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.service.quicksettings.TileService
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Service menetap: notifikasi pemakaian + angka kecepatan di status bar + widget, diperbarui tiap detik. */
class MonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private lateinit var nm: NotificationManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        nm = getSystemService(NotificationManager::class.java)
        createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIF_ID, build(Speed(0, 0), null), type)
        running = true
        refreshTile(this)
        if (loop == null) loop = scope.launch { run() }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        refreshTile(this)
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun run() {
        val meter = SpeedMeter(this)
        val reader = UsageReader(this)
        val prefs = Prefs(this)
        var snap: Snapshot? = null
        var tick = 0
        while (scope.isActive) {
            val speed = meter.sample()
            // Query NetworkStatsManager cukup tiap 30 detik (lebih berat daripada TrafficStats).
            if (tick % 30 == 0 && reader.hasAccess()) {
                val s = reader.read(prefs.cycleDay)
                snap = s
                checkQuota(prefs, s)
            }
            nm.notify(NOTIF_ID, build(speed, snap))
            if (tick % 5 == 0) UsageWidget.update(this, snap, speed)
            tick++
            delay(1000)
        }
    }

    /** Kirim peringatan saat pemakaian seluler siklus ini melewati 50/75/90/100% kuota paket. */
    private fun checkQuota(prefs: Prefs, snap: Snapshot) {
        val quota = quotaBytesOf(prefs.quotaGb)
        val cycle = snap.cycleFrom.toString()
        if (prefs.alertCycle != cycle) {
            prefs.alertCycle = cycle
            prefs.alertedLevel = 0
        }
        val level = alertLevel(snap.cycle.mobile, quota, prefs.alertedLevel) ?: return
        prefs.alertedLevel = level
        val title = if (level >= 100) "Kuota seluler habis (100%)" else "Kuota seluler terpakai $level%"
        val text = "${formatBytes(snap.cycle.mobile)} dari ${formatBytes(quota)} sejak ${dateShort(snap)}"
        val n = Notification.Builder(this, CHANNEL_ALERT)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp(this))
            .setAutoCancel(true)
            .build()
        nm.notify(ALERT_ID, n)
    }

    private fun dateShort(snap: Snapshot) =
        snap.cycleFrom.format(DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("id-ID")))

    private fun build(speed: Speed, snap: Snapshot?): Notification {
        val title = "↓ ${formatSpeed(speed.down)}   ↑ ${formatSpeed(speed.up)}"
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(speedIcon(speed.total))
            .setContentTitle(title)
            .setContentIntent(openApp(this))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if (snap == null) {
            b.setContentText(getString(R.string.notif_no_access))
        } else {
            val t = snap.today
            val c = snap.cycle
            val today = "Hari ini · Seluler ${formatBytes(t.mobile)} · WiFi ${formatBytes(t.wifi)}"
            val month = "Bulan ini (sejak ${dateShort(snap)}) · Seluler ${formatBytes(c.mobile)} · WiFi ${formatBytes(c.wifi)}"
            b.setContentText(today)
            b.setStyle(Notification.BigTextStyle().bigText("$today\n$month"))
        }
        return b.build()
    }

    private fun speedIcon(bytesPerSec: Long): Icon {
        val size = (24 * resources.displayMetrics.density).toInt().coerceAtLeast(48)
        return Icon.createWithBitmap(speedBitmap(size, bytesPerSec))
    }

    companion object {
        const val CHANNEL = "monitor"
        const val CHANNEL_ALERT = "peringatan"
        private const val NOTIF_ID = 1
        private const val ALERT_ID = 2
        private const val BOOT_ID = 3

        /**
         * Gambar ikon status bar berisi kecepatan: angka di atas (±54% tinggi), satuan KB/MB di bawah (±40%).
         * Ukuran dihitung dari bentuk huruf sebenarnya (bukan ukuran huruf) supaya teks mengisi kotak sampai tepi.
         * Warna putih; sistem yang mewarnai sesuai status bar.
         */
        fun speedBitmap(size: Int, bytesPerSec: Long): Bitmap {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val (value, unit) = speedParts(bytesPerSec)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            }
            val gap = size * 0.06f
            val valueH = size * 0.54f
            val bounds = Rect()
            fun fit(text: String, top: Float, height: Float) {
                paint.textScaleX = 1f
                paint.textSize = 100f
                paint.getTextBounds(text, 0, text.length, bounds)
                paint.textSize = 100f * height / bounds.height().coerceAtLeast(1)
                paint.getTextBounds(text, 0, text.length, bounds)
                if (bounds.width() > size) {
                    paint.textScaleX = size.toFloat() / bounds.width()
                    paint.getTextBounds(text, 0, text.length, bounds)
                }
                val x = (size - bounds.width()) / 2f - bounds.left
                val y = top + height - bounds.bottom
                canvas.drawText(text, x, y, paint)
            }
            fit(value, 0f, valueH)
            fit(unit, valueH + gap, size - valueH - gap)
            return bmp
        }

        /** Status service, untuk tombol Quick Settings. */
        @Volatile var running = false

        fun createChannels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(CHANNEL, ctx.getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
            ch.description = ctx.getString(R.string.channel_desc)
            ch.setShowBadge(false)
            val alert = NotificationChannel(CHANNEL_ALERT, "Peringatan kuota", NotificationManager.IMPORTANCE_HIGH)
            alert.description = "Pemberitahuan saat pemakaian seluler mendekati atau melewati kuota paket"
            nm.createNotificationChannels(listOf(ch, alert))
        }

        fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )

        /** true bila service berhasil diminta jalan. */
        fun start(ctx: Context): Boolean = try {
            ctx.startForegroundService(Intent(ctx, MonitorService::class.java))
            true
        } catch (e: Exception) {
            // Mis. dilarang sistem saat app di latar belakang.
            false
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, MonitorService::class.java))
        }

        /** Dipakai bila sistem menolak menyalakan service (mis. setelah reboot): user cukup mengetuk notifikasi. */
        fun notifyTapToStart(ctx: Context) {
            createChannels(ctx)
            val n = Notification.Builder(ctx, CHANNEL_ALERT)
                .setSmallIcon(R.drawable.ic_tile)
                .setContentTitle("Pemantau belum aktif")
                .setContentText("Ketuk untuk menyalakan Amier Monitor")
                .setContentIntent(openApp(ctx))
                .setAutoCancel(true)
                .build()
            try {
                ctx.getSystemService(NotificationManager::class.java).notify(BOOT_ID, n)
            } catch (e: SecurityException) {
                // Izin notifikasi belum diberikan.
            }
        }

        fun refreshTile(ctx: Context) {
            try {
                TileService.requestListeningState(ctx, ComponentName(ctx, MonitorTile::class.java))
            } catch (e: Exception) {
                // Tile belum ditambahkan user.
            }
        }
    }
}
