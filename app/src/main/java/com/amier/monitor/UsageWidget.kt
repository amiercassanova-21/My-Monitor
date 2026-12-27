package com.amier.monitor

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews

/** Widget layar utama: pemakaian hari ini (seluler & WiFi) + kecepatan. Diperbarui oleh MonitorService. */
class UsageWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        Thread {
            try {
                val reader = UsageReader(context)
                val snap = if (reader.hasAccess()) reader.read(Prefs(context).cycleDay) else null
                update(context, snap, null)
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        @Volatile private var lastSpeed: Speed? = null

        fun update(ctx: Context, snap: Snapshot?, speed: Speed?) {
            if (speed != null) lastSpeed = speed
            val shownSpeed = speed ?: lastSpeed
            val manager = AppWidgetManager.getInstance(ctx)
            val ids = manager.getAppWidgetIds(ComponentName(ctx, UsageWidget::class.java))
            if (ids.isEmpty()) return
            val v = RemoteViews(ctx.packageName, R.layout.widget_usage)
            v.setTextViewText(R.id.w_total, snap?.let { formatBytes(it.today.total) } ?: "—")
            v.setTextViewText(R.id.w_mobile, "Seluler ${snap?.let { formatBytes(it.today.mobile) } ?: "—"}")
            v.setTextViewText(R.id.w_wifi, "WiFi ${snap?.let { formatBytes(it.today.wifi) } ?: "—"}")
            v.setTextViewText(
                R.id.w_speed,
                if (shownSpeed != null) "↓ ${formatSpeed(shownSpeed.down)}  ↑ ${formatSpeed(shownSpeed.up)}" else "Hari ini",
            )
            v.setOnClickPendingIntent(R.id.w_root, MonitorService.openApp(ctx))
            manager.updateAppWidget(ids, v)
        }
    }
}
