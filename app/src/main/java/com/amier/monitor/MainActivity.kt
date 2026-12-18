package com.amier.monitor

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var prefs: Prefs
    private var speed by mutableStateOf(Speed(0, 0))
    private var snap by mutableStateOf<Snapshot?>(null)
    private var hasAccess by mutableStateOf(true)
    private var batteryFree by mutableStateOf(true)
    private var layout by mutableStateOf(Prefs.LAYOUT_COLUMNS)
    private var themeMode by mutableStateOf(Prefs.THEME_SYSTEM)
    private var showSettings by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        layout = prefs.layout
        themeMode = prefs.themeMode
        applySystemBars(themeMode)
        val reader = UsageReader(this)
        val meter = SpeedMeter(this)
        val power = getSystemService(PowerManager::class.java)

        // Selama layar terlihat: kecepatan tiap detik, pemakaian tiap 5 detik.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                var tick = 0
                while (true) {
                    speed = meter.sample()
                    if (tick % 5 == 0) {
                        hasAccess = reader.hasAccess()
                        batteryFree = power.isIgnoringBatteryOptimizations(packageName)
                        if (hasAccess) snap = withContext(Dispatchers.IO) { reader.read(prefs.cycleDay) }
                    }
                    tick++
                    delay(1000)
                }
            }
        }

        setContent {
            val dark = when (themeMode) {
                Prefs.THEME_LIGHT -> false
                Prefs.THEME_DARK -> true
                else -> isSystemInDarkTheme()
            }
            AppTheme(dark) {
                val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    if (prefs.monitorOn) MonitorService.start(this)
                }
                LaunchedEffect(Unit) {
                    val needAsk = Build.VERSION.SDK_INT >= 33 &&
                        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    if (needAsk) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else if (prefs.monitorOn) MonitorService.start(this@MainActivity)
                }
                BackHandler(enabled = showSettings) { showSettings = false }
                if (showSettings) {
                    SettingsScreen(
                        prefs = prefs,
                        layout = layout,
                        themeMode = themeMode,
                        batteryFree = batteryFree,
                        onLayout = { prefs.layout = it; layout = it },
                        onTheme = { prefs.themeMode = it; themeMode = it; applySystemBars(it) },
                        onMonitorChange = { on ->
                            prefs.monitorOn = on
                            if (on) MonitorService.start(this) else MonitorService.stop(this)
                        },
                        onOpenBattery = ::openBattery,
                        onBack = { showSettings = false },
                    )
                } else {
                    HomeScreen(
                        speed = speed,
                        snap = snap,
                        hasAccess = hasAccess,
                        layout = layout,
                        onOpenUsageAccess = ::openUsageAccess,
                        onOpenSettings = { showSettings = true },
                    )
                }
            }
        }
    }

    // Warna ikon status/navigasi bar mengikuti mode yang dipilih, bukan hanya mode sistem.
    private fun applySystemBars(mode: String) {
        val clear = android.graphics.Color.TRANSPARENT
        val style = when (mode) {
            Prefs.THEME_LIGHT -> SystemBarStyle.light(clear, clear)
            Prefs.THEME_DARK -> SystemBarStyle.dark(clear)
            else -> SystemBarStyle.auto(clear, clear)
        }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    private fun openUsageAccess() {
        val withPkg = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$packageName"))
        try {
            startActivity(withPkg)
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
    }

    @android.annotation.SuppressLint("BatteryLife")
    private fun openBattery() {
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }
}
