package com.amier.monitor

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Tombol cepat di panel atas HP: menyalakan/mematikan notifikasi & kecepatan di status bar. */
class MonitorTile : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    override fun onClick() {
        super.onClick()
        val prefs = Prefs(this)
        if (MonitorService.running) {
            prefs.monitorOn = false
            MonitorService.stop(this)
            MonitorService.running = false
        } else {
            prefs.monitorOn = true
            // Bila sistem melarang service dinyalakan dari tombol ini, buka aplikasi (yang lalu menyalakannya).
            if (!MonitorService.start(this)) openApp()
            else MonitorService.running = true
        }
        render()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(MonitorService.openApp(this))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun render() {
        val tile = qsTile ?: return
        val on = MonitorService.running
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.app_name)
        tile.subtitle = if (on) "Nyala" else "Mati"
        tile.updateTile()
    }
}
