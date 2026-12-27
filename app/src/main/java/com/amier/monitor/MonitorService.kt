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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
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
        pm = getSystemService(android.os.PowerManager::class.java)
        screenOn = pm.isInteractive
        createChannels(this)
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            screenReceiver,
            filter,
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_IGNORE_BG_APP) {
            val pkg = intent.getStringExtra(EXTRA_PKG)
            val nid = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
            if (!pkg.isNullOrBlank()) {
                val prefs = Prefs(this)
                prefs.bgAlertIgnore = prefs.bgAlertIgnore + pkg
            }
            if (nid > 0) nm.cancel(nid)
            return START_STICKY
        }
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        val initNotif = if (loop?.isActive == true && lastTitleCache.isNotEmpty()) {
            build(lastTitleCache, lastSnapCache, lastIconCache ?: speedIcon(0L))
        } else {
            build(Speed(0, 0), lastSnapCache)
        }
        ServiceCompat.startForeground(this, NOTIF_ID, initNotif, type)
        running = true
        refreshTile(this)
        if (loop?.isActive != true) loop = scope.launch { run() }
        return START_STICKY
    }

    override fun onDestroy() {
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        main.removeCallbacksAndMessages(null)
        floatMeter?.let { f -> main.post { f.hide() } }
        running = false
        refreshTile(this)
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun run() {
        val meter = SpeedMeter(this)
        val reader = UsageReader(this)
        val prefs = Prefs(this)
        val float = FloatMeter(this, prefs).also { floatMeter = it }
        val netReader = NetReader(this)
        var snap: Snapshot? = lastSnapCache
        var lastTitle = ""
        var lastText = ""
        var lastNotifTop: Boolean? = null
        var lastSpeedKey: Pair<String, String>? = null
        var lastIcon: Icon? = null
        var lastFloatOn = false
        var pingJob: Job? = null
        var lastUsageAt = 0L
        var lastPingAt = 0L
        var lastWidgetAt = 0L
        var lastSignalAt = 0L
        var lastBgAt = 0L
        var lastWeeklyAt = 0L
        var first = true
        while (scope.isActive) {
            val nowMs = android.os.SystemClock.elapsedRealtime()
            val isOn = screenOn
            if (!isOn) {
                if (lastFloatOn) {
                    main.post { float.hide() }
                    lastFloatOn = false
                }
                // Saat layar mati, cukup jalankan pengecekan latar berkala untuk hemat baterai.
                if (nowMs - lastSignalAt >= 60_000L && prefs.signalLogOn) {
                    netReader.read().cellDbm?.let { dbm ->
                        prefs.signalLog = addSignalSample(prefs.signalLog, hourKey(LocalDateTime.now()), dbm)
                    }
                    lastSignalAt = nowMs
                }
                if (nowMs - lastUsageAt >= 300_000L && reader.hasAccess()) {
                    val s = reader.read(prefs.cycleDay)
                    snap = s
                    lastSnapCache = s
                    if (prefs.quotaAlertOn) checkQuota(prefs, s)
                    lastUsageAt = nowMs
                }
                if (nowMs - lastBgAt >= 1_800_000L && prefs.bgAlertOn && reader.hasAccess()) {
                    checkBackground(prefs, reader)
                    lastBgAt = nowMs
                }
                if (nowMs - lastWeeklyAt >= 60_000L && prefs.weeklyOn && reader.hasAccess()) {
                    checkWeekly(prefs, reader)
                    lastWeeklyAt = nowMs
                }
                screenWake.compareAndSet(true, false)
                kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                    while (!screenOn && scope.isActive) delay(500)
                }
                continue
            }

            val speed = meter.sample()
            // Query NetworkStatsManager cukup tiap 30 detik (lebih berat daripada TrafficStats).
            if ((first || nowMs - lastUsageAt >= 30_000L) && reader.hasAccess()) {
                val s = reader.read(prefs.cycleDay)
                snap = s
                lastSnapCache = s
                if (prefs.quotaAlertOn) checkQuota(prefs, s)
                lastUsageAt = nowMs
            }
            // Ping tiap 5 detik tanpa tumpang tindih supaya hasil tetap berurutan.
            if (prefs.pingOn && (first || nowMs - lastPingAt >= 5_000L) && pingJob?.isActive != true) {
                lastPingAt = nowMs
                pingJob = scope.launch { ping = tcpPing(prefs.pingHost) }
            }
            if (!prefs.pingOn) ping = null

            val speedKey = speedParts(speed.total)
            val icon = if (speedKey != lastSpeedKey || lastIcon == null) {
                speedIcon(speed.total).also {
                    lastSpeedKey = speedKey
                    lastIcon = it
                    lastIconCache = it
                }
            } else {
                lastIcon!!
            }
            val title = notifTitle(speed, ping)
            val text = notifSummary(snap)
            val notifTop = prefs.notifTopOn
            val channelChanged = lastNotifTop != null && lastNotifTop != notifTop
            if (channelChanged || title != lastTitle || text != lastText || first) {
                if (channelChanged) nm.cancel(NOTIF_ID)
                nm.notify(NOTIF_ID, build(title, snap, icon, notifTop))
                lastTitle = title
                lastTitleCache = title
                lastText = text
                lastNotifTop = notifTop
            }
            if (first || nowMs - lastWidgetAt >= 5_000L) {
                UsageWidget.update(this, snap, speed)
                SpeedWidget.update(this, speed)
                lastWidgetAt = nowMs
            }
            val showFloat = prefs.floatOn
            if (showFloat || lastFloatOn) {
                val floatCompact = prefs.floatCompact
                val floatPing = prefs.floatPing
                val floatAutoHide = prefs.floatAutoHide
                val curPing = ping
                main.post {
                    if (showFloat) {
                        float.show()
                        float.update(speed, curPing, floatCompact, floatPing, floatAutoHide)
                    } else {
                        float.hide()
                    }
                }
                lastFloatOn = showFloat
            }
            // Riwayat sinyal: satu sampel tiap menit, dirata-rata per jam.
            if (nowMs - lastSignalAt >= 60_000L && prefs.signalLogOn) {
                netReader.read().cellDbm?.let { dbm ->
                    prefs.signalLog = addSignalSample(prefs.signalLog, hourKey(LocalDateTime.now()), dbm)
                }
                lastSignalAt = nowMs
            }
            // Peringatan aplikasi boros tiap 30 menit; ringkasan mingguan dicek tiap menit.
            if (lastBgAt == 0L) lastBgAt = nowMs - 1_740_000L // cek pertama ±60 detik setelah mulai
            if (nowMs - lastBgAt >= 1_800_000L && prefs.bgAlertOn && reader.hasAccess()) {
                checkBackground(prefs, reader)
                lastBgAt = nowMs
            }
            if (nowMs - lastWeeklyAt >= 60_000L && prefs.weeklyOn && reader.hasAccess()) {
                checkWeekly(prefs, reader)
                lastWeeklyAt = nowMs
            }
            first = false
            delay(1000)
        }
    }

    @Volatile private var ping: Long? = null
    @Volatile private var lastSnapCache: Snapshot? = null
    @Volatile private var lastTitleCache: String = ""
    @Volatile private var lastIconCache: Icon? = null
    @Volatile private var screenOn = true
    private val screenWake = java.util.concurrent.atomic.AtomicBoolean(false)
    private lateinit var pm: android.os.PowerManager
    private val main = Handler(Looper.getMainLooper())
    private var floatMeter: FloatMeter? = null
    private val screenReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> screenOn = false
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    screenWake.set(true)
                }
            }
        }
    }

    private fun quietActive(prefs: Prefs): Boolean =
        prefs.quietOn && isQuietNow(LocalDateTime.now().hour, prefs.quietStart, prefs.quietEnd)

    /** Peringatan sekali per aplikasi per hari bila pemakaian latar belakangnya melewati batas. */
    private fun checkBackground(prefs: Prefs, reader: UsageReader) {
        if (quietActive(prefs)) return
        val today = LocalDate.now()
        val limit = prefs.bgAlertMb * 1_000_000L
        val ignored = prefs.bgAlertIgnore
        val saved = prefs.bgAlerted.split(":", limit = 2)
        val done = if (saved.size == 2 && saved[0] == today.toString()) {
            saved[1].split(",").filter { it.isNotBlank() }.toMutableSet()
        } else mutableSetOf()
        val heavy = reader.perApp(today, today, backgroundOnly = true)
            .filter { it.pkg != null && it.pkg !in ignored && it.usage.total >= limit && it.uid.toString() !in done }
            .take(5)
        heavy.forEach { a ->
            val nid = BG_ID_BASE + a.uid
            val ignoreIntent = Intent(this, MonitorService::class.java).apply {
                action = ACTION_IGNORE_BG_APP
                putExtra(EXTRA_PKG, a.pkg)
                putExtra(EXTRA_NOTIF_ID, nid)
            }
            val ignorePi = PendingIntent.getService(
                this,
                a.uid,
                ignoreIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val n = Notification.Builder(this, CHANNEL_ALERT)
                .setSmallIcon(R.drawable.ic_tile)
                .setContentTitle("${a.name} boros di latar belakang")
                .setContentText("Memakai ${formatBytes(a.usage.total)} saat tidak dibuka hari ini")
                .setContentIntent(openApp(this))
                .addAction(Notification.Action.Builder(null, "Abaikan", ignorePi).build())
                .setAutoCancel(true)
                .build()
            nm.notify(nid, n)
            done += a.uid.toString()
        }
        if (heavy.isNotEmpty()) prefs.bgAlerted = "$today:${done.joinToString(",")}"
    }

    /** Ringkasan mingguan: Minggu mulai pukul 20.00, sekali per minggu. */
    private fun checkWeekly(prefs: Prefs, reader: UsageReader) {
        if (quietActive(prefs)) return
        val now = LocalDateTime.now()
        if (now.dayOfWeek != DayOfWeek.SUNDAY || now.hour < 20) return
        val today = now.toLocalDate()
        if (prefs.weeklySent == today.toString()) return
        val cur = reader.daily(today.minusDays(6), today).sumOf { it.usage.total }
        val prev = reader.daily(today.minusDays(13), today.minusDays(7)).sumOf { it.usage.total }
        val top = reader.perApp(today.minusDays(6), today).firstOrNull { it.pkg != null }
        val text = buildString {
            append("Total ${formatBytes(cur)}, ${weeklyChange(cur, prev)}.")
            if (top != null) append(" Terboros: ${top.name} ${formatBytes(top.usage.total)}.")
        }
        val n = Notification.Builder(this, CHANNEL_ALERT)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle("Ringkasan pemakaian minggu ini")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp(this))
            .setAutoCancel(true)
            .build()
        nm.notify(WEEKLY_ID, n)
        prefs.weeklySent = today.toString()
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
        if (level < 100 && quietActive(prefs)) return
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

    private fun notifTitle(speed: Speed, ping: Long?): String =
        "↓ ${formatSpeed(speed.down)}   ↑ ${formatSpeed(speed.up)}" + (ping?.let { "   · $it ms" } ?: "")

    private fun notifSummary(snap: Snapshot?): String {
        if (snap == null) return getString(R.string.notif_no_access)
        val t = snap.today
        val c = snap.cycle
        return "Hari ini · Seluler ${formatBytes(t.mobile)} · WiFi ${formatBytes(t.wifi)}\n" +
            "Bulan ini (sejak ${dateShort(snap)}) · Seluler ${formatBytes(c.mobile)} · WiFi ${formatBytes(c.wifi)}"
    }

    private fun build(speed: Speed, snap: Snapshot?, ping: Long? = null): Notification =
        build(notifTitle(speed, ping), snap, speedIcon(speed.total), Prefs(this).notifTopOn)

    private fun build(title: String, snap: Snapshot?, icon: Icon, top: Boolean = Prefs(this).notifTopOn): Notification {
        // "Selalu di atas": kanal prioritas Default (tanpa suara/getar) berada di atas notifikasi prioritas Rendah,
        // dan notifikasi layanan berwarna (colorized) diurutkan Android di atas notifikasi biasa.
        val b = Notification.Builder(this, if (top) CHANNEL_TOP else CHANNEL)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentIntent(openApp(this))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if (top) b.setColorized(true).setColor(Color.BLACK)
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
        const val CHANNEL_TOP = "monitor_atas"
        const val ACTION_IGNORE_BG_APP = "com.amier.monitor.ACTION_IGNORE_BG_APP"
        const val EXTRA_PKG = "extra_pkg"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
        private const val NOTIF_ID = 1
        private const val ALERT_ID = 2
        private const val BOOT_ID = 3
        private const val WEEKLY_ID = 4
        private const val BG_ID_BASE = 1000
        private val speedTypeface by lazy { Typeface.create("sans-serif-condensed", Typeface.BOLD) }
        private val speedPaint = ThreadLocal.withInitial {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                typeface = speedTypeface
            }
        }
        private val speedBounds = ThreadLocal.withInitial { Rect() }

        /**
         * Gambar ikon status bar berisi kecepatan: angka di atas (±54% tinggi), satuan KB/MB di bawah (±40%).
         * Ukuran dihitung dari bentuk huruf sebenarnya (bukan ukuran huruf) supaya teks mengisi kotak sampai tepi.
         * Warna putih; sistem yang mewarnai sesuai status bar.
         */
        fun speedBitmap(size: Int, bytesPerSec: Long): Bitmap {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val (value, unit) = speedParts(bytesPerSec)
            val paint = speedPaint.get()!!
            val bounds = speedBounds.get()!!
            val gap = size * 0.06f
            val valueH = size * 0.54f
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
            val top = NotificationChannel(CHANNEL_TOP, "Kecepatan (selalu di atas)", NotificationManager.IMPORTANCE_DEFAULT)
            top.description = "Notifikasi kecepatan yang tetap di urutan atas. Tanpa suara dan getar."
            top.setSound(null, null)
            top.enableVibration(false)
            top.setShowBadge(false)
            nm.createNotificationChannels(listOf(ch, alert, top))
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
