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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private enum class Screen { HOME, HISTORY, SETTINGS, ABOUT }

    private lateinit var prefs: Prefs
    private lateinit var reader: UsageReader
    private var speed by mutableStateOf(Speed(0, 0))
    private var snap by mutableStateOf<Snapshot?>(null)
    private var week by mutableStateOf<List<DayUsage>>(emptyList())
    private var hasAccess by mutableStateOf(true)
    private var batteryFree by mutableStateOf(true)
    private var themeMode by mutableStateOf(Prefs.THEME_SYSTEM)
    private var quotaGb by mutableStateOf(0f)
    private var screen by mutableStateOf(Screen.HOME)
    private var update by mutableStateOf<Release?>(null)
    private var updateStatus by mutableStateOf<UpdateStatus>(UpdateStatus.Idle)
    private val icons = HashMap<String, ImageBitmap?>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        reader = UsageReader(this)
        themeMode = prefs.themeMode
        quotaGb = prefs.quotaGb
        applySystemBars(themeMode)
        val meter = SpeedMeter(this)
        val power = getSystemService(PowerManager::class.java)

        // Selama layar terlihat: kecepatan tiap detik, pemakaian tiap 5 detik, grafik 7 hari tiap 30 detik.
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
                    if (tick % 30 == 0 && hasAccess) {
                        val today = LocalDate.now()
                        week = withContext(Dispatchers.IO) { reader.daily(today.minusDays(6), today) }
                    }
                    tick++
                    delay(1000)
                }
            }
        }
        // Cek update otomatis (paling sering tiap 6 jam).
        lifecycleScope.launch {
            update = withContext(Dispatchers.IO) { UpdateChecker.newer(prefs) }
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
                BackHandler(enabled = screen != Screen.HOME) {
                    screen = if (screen == Screen.ABOUT) Screen.SETTINGS else Screen.HOME
                }
                when (screen) {
                    Screen.HOME -> HomeScreen(
                        speed = speed,
                        snap = snap,
                        week = week,
                        hasAccess = hasAccess,
                        quotaGb = quotaGb,
                        update = update,
                        onOpenUsageAccess = ::openUsageAccess,
                        onOpenSettings = { screen = Screen.SETTINGS },
                        onOpenHistory = { screen = Screen.HISTORY },
                        onUpdate = { openUrl(it.apkUrl ?: it.pageUrl) },
                    )
                    Screen.HISTORY -> HistoryScreen(
                        cycleDay = prefs.cycleDay,
                        loadDays = { f, t -> withContext(Dispatchers.IO) { reader.daily(f, t) } },
                        loadApps = { f, t -> withContext(Dispatchers.IO) { reader.perApp(f, t) } },
                        appIcon = ::appIcon,
                        onBack = { screen = Screen.HOME },
                    )
                    Screen.SETTINGS -> SettingsScreen(
                        prefs = prefs,
                        themeMode = themeMode,
                        batteryFree = batteryFree,
                        onTheme = { prefs.themeMode = it; themeMode = it; applySystemBars(it) },
                        onMonitorChange = { on ->
                            prefs.monitorOn = on
                            if (on) MonitorService.start(this) else MonitorService.stop(this)
                        },
                        onQuotaChange = { prefs.quotaGb = it; quotaGb = it },
                        onOpenBattery = ::openBattery,
                        onOpenAbout = { screen = Screen.ABOUT },
                        onBack = { screen = Screen.HOME },
                    )
                    Screen.ABOUT -> AboutScreen(
                        status = updateStatus,
                        onCheck = ::checkUpdate,
                        onOpenReleases = { openUrl(UpdateChecker.RELEASES_URL) },
                        onUpdate = { openUrl(it.apkUrl ?: it.pageUrl) },
                        onBack = { screen = Screen.SETTINGS },
                    )
                }
            }
        }
    }

    private fun checkUpdate() {
        updateStatus = UpdateStatus.Checking
        lifecycleScope.launch {
            val latest = withContext(Dispatchers.IO) { UpdateChecker.latest() }
            updateStatus = when {
                latest == null -> UpdateStatus.Failed
                latest.build > BuildConfig.BUILD_NUMBER -> UpdateStatus.Available(latest).also { update = latest }
                else -> UpdateStatus.Latest
            }
        }
    }

    private fun appIcon(pkg: String): ImageBitmap? = icons.getOrPut(pkg) {
        try {
            packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
        } catch (e: Exception) {
            null
        }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            // Tidak ada browser.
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
