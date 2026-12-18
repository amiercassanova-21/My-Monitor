package com.amier.monitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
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

/** Service menetap: notifikasi pemakaian + angka kecepatan di status bar, diperbarui tiap detik. */
class MonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private lateinit var nm: NotificationManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
        ch.description = getString(R.string.channel_desc)
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIF_ID, build(Speed(0, 0), null), type)
        if (loop == null) loop = scope.launch { run() }
        return START_STICKY
    }

    override fun onDestroy() {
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
            if (tick % 30 == 0 && reader.hasAccess()) snap = reader.read(prefs.cycleDay)
            nm.notify(NOTIF_ID, build(speed, snap, prefs.pricePerGb))
            tick++
            delay(1000)
        }
    }

    private fun build(speed: Speed, snap: Snapshot?, pricePerGb: Long = 0): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val title = "↓ ${formatSpeed(speed.down)}   ↑ ${formatSpeed(speed.up)}"
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(speedIcon(speed.total))
            .setContentTitle(title)
            .setContentIntent(open)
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
            val since = snap.cycleFrom.format(DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("id-ID")))
            val today = "Hari ini · Seluler ${formatBytes(t.mobile)} · WiFi ${formatBytes(t.wifi)}"
            var month = "Bulan ini (sejak $since) · Seluler ${formatBytes(c.mobile)} · WiFi ${formatBytes(c.wifi)}"
            if (pricePerGb > 0) month += "\nEstimasi biaya seluler bulan ini ${formatRupiah(costOf(c.mobile, pricePerGb))}"
            b.setContentText(today)
            b.setStyle(Notification.BigTextStyle().bigText("$today\n$month"))
        }
        return b.build()
    }

    /** Ikon kecil status bar berisi angka kecepatan (2 baris: angka & satuan). Warna putih; sistem yang mewarnai. */
    private fun speedIcon(bytesPerSec: Long): Icon {
        val size = (24 * resources.displayMetrics.density).toInt().coerceAtLeast(48)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val (value, unit) = speedParts(bytesPerSec)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
        fun line(text: String, textSize: Float, baseline: Float) {
            paint.textSize = textSize
            paint.textScaleX = 1f
            val w = paint.measureText(text)
            if (w > size) paint.textScaleX = size / w
            canvas.drawText(text, size / 2f, baseline, paint)
        }
        line(value, size * 0.58f, size * 0.54f)
        line(unit, size * 0.38f, size * 0.96f)
        return Icon.createWithBitmap(bmp)
    }

    companion object {
        private const val CHANNEL = "monitor"
        private const val NOTIF_ID = 1

        fun start(ctx: Context) {
            try {
                ctx.startForegroundService(Intent(ctx, MonitorService::class.java))
            } catch (e: Exception) {
                // Mis. dilarang sistem saat app di latar belakang: akan jalan lagi saat app dibuka.
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, MonitorService::class.java))
        }
    }
}
