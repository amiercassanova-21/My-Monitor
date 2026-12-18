package com.amier.monitor

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews

/** Widget mini 1×1: kecepatan saja. Diperbarui oleh MonitorService. */
class SpeedWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, null)
    }

    companion object {
        fun update(ctx: Context, speed: Speed?) {
            val manager = AppWidgetManager.getInstance(ctx)
            val ids = manager.getAppWidgetIds(ComponentName(ctx, SpeedWidget::class.java))
            if (ids.isEmpty()) return
            val (value, unit) = speedParts(speed?.total ?: 0L)
            val v = RemoteViews(ctx.packageName, R.layout.widget_speed)
            v.setTextViewText(R.id.ws_value, value)
            v.setTextViewText(R.id.ws_unit, "$unit/s")
            v.setOnClickPendingIntent(R.id.ws_root, MonitorService.openApp(ctx))
            manager.updateAppWidget(ids, v)
        }
    }
}
