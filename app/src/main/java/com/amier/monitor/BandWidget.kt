package com.amier.monitor

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Widget 2×1: band seluler yang aktif (mis. "5G n40 · 4G B3").
 * Android hanya memberi info band saat aplikasi terbuka, jadi isinya = pembacaan terakhir + jamnya.
 */
class BandWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context)
    }

    companion object {
        fun update(ctx: Context) {
            val manager = AppWidgetManager.getInstance(ctx)
            val ids = manager.getAppWidgetIds(ComponentName(ctx, BandWidget::class.java))
            if (ids.isEmpty()) return
            val prefs = Prefs(ctx)
            val label = prefs.lastBands
            val at = prefs.lastBandsAt
            val v = RemoteViews(ctx.packageName, R.layout.widget_band)
            v.setTextViewText(R.id.wb_value, label.ifBlank { "—" })
            v.setTextViewText(
                R.id.wb_time,
                if (at > 0) {
                    "diperbarui " + Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("d MMM, HH.mm", ID_LOCALE))
                } else {
                    "Buka tab Jaringan untuk membaca band"
                },
            )
            v.setOnClickPendingIntent(R.id.wb_root, MonitorService.openApp(ctx))
            manager.updateAppWidget(ids, v)
        }
    }
}
