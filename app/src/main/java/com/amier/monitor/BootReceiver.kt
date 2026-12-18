package com.amier.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Menyalakan lagi pemantauan setelah HP dinyalakan ulang atau aplikasi diperbarui.
 * Bila sistem menolak (pembatasan latar belakang), muncul notifikasi "ketuk untuk menyalakan".
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ok = intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        if (!ok || !Prefs(context).monitorOn) return
        if (!MonitorService.start(context)) MonitorService.notifyTapToStart(context)
    }
}
