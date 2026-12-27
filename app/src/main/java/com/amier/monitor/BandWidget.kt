package com.amier.monitor

import android.Manifest
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.RemoteViews

/**
 * Widget 2×1: band seluler yang aktif (mis. "5G n40 · 4G+ B3+B1") dengan tombol refresh cepat dan usia baca.
 */
class BandWidget : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            val pending = goAsync()
            Thread {
                try {
                    refreshNow(context)
                    update(context)
                } finally {
                    pending.finish()
                }
            }.start()
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context)
    }

    companion object {
        const val ACTION_REFRESH = "com.amier.monitor.ACTION_REFRESH_BAND_WIDGET"

        private fun refreshNow(ctx: Context) {
            val granted = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
            try {
                val prefs = Prefs(ctx)
                val r = BandReader(ctx).readFresh()
                val locked = decodeBands(prefs.lockedBands)
                val tracker = BandTracker()
                tracker.add(withNsa(r, locked))
                val label = formatActiveBands(tracker.stats()) ?: return
                val now = System.currentTimeMillis()
                if (prefs.lastBands.isNotBlank() && prefs.lastBands != label) {
                    prefs.bandLog = recordBandChange(prefs.lastBands, label, prefs.bandLog, now)
                }
                prefs.lastBands = label
                prefs.lastBandsAt = now
            } catch (_: Exception) {
            }
        }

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
                if (at > 0) "diperbarui ${relativeAge(at, System.currentTimeMillis())}"
                else "Buka tab Jaringan untuk membaca band",
            )
            v.setOnClickPendingIntent(R.id.wb_root, MonitorService.openApp(ctx))
            val refreshIntent = Intent(ctx, BandWidget::class.java).apply { action = ACTION_REFRESH }
            val refreshPi = PendingIntent.getBroadcast(
                ctx, 1, refreshIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            v.setOnClickPendingIntent(R.id.wb_refresh, refreshPi)
            manager.updateAppWidget(ids, v)
        }
    }
}
