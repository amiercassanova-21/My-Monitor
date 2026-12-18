package com.amier.monitor

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Tombol cepat di panel atas HP: menyalakan/mematikan speed meter melayang. */
class MonitorTile : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    override fun onClick() {
        super.onClick()
        val prefs = Prefs(this)
        if (!prefs.floatOn && !Settings.canDrawOverlays(this)) {
            // Belum ada izin "tampil di atas aplikasi lain": buka aplikasi untuk memintanya.
            prefs.floatOn = true
            openApp()
            return
        }
        prefs.floatOn = !prefs.floatOn
        if (!MonitorService.running) MonitorService.start(this)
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
        val on = Prefs(this).floatOn && Settings.canDrawOverlays(this)
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Speed meter"
        tile.subtitle = if (on) "Melayang" else "Mati"
        tile.updateTile()
    }
}
