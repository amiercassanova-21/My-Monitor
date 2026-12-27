package com.amier.monitor

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

internal enum class MainTab { HOME, HISTORY, NETWORK, TEST }
internal enum class MainPage { SETTINGS, ABOUT, CELLULAR, BANDS, WHITELIST }

/** State layar utama tahan configuration change (rotasi layar / perubahan tema sistem). */
internal class MainState : ViewModel() {
    var speed by mutableStateOf(Speed(0, 0))
    var snap by mutableStateOf<Snapshot?>(null)
    var week by mutableStateOf<List<DayUsage>>(emptyList())
    var hasAccess by mutableStateOf(true)
    var batteryFree by mutableStateOf(true)
    var settings by mutableStateOf<SettingsState?>(null)
    var tab by mutableStateOf(MainTab.HOME)
    val pages = mutableStateListOf<MainPage>()
    var update by mutableStateOf<Release?>(null)
    var updateStatus by mutableStateOf<UpdateStatus>(UpdateStatus.Idle)
    var netInfo by mutableStateOf<NetInfo?>(null)
    var ping by mutableStateOf<Long?>(null)
    var ip by mutableStateOf<IpState?>(null)
    var testState by mutableStateOf<TestState>(TestState.Idle)
    var testHistory by mutableStateOf<List<SpeedResult>>(emptyList())
    var speedHistory by mutableStateOf<List<Speed>>(emptyList())
    var speedSeq by mutableStateOf(0L)
    var signalLog by mutableStateOf<List<SignalHour>>(emptyList())
    var pingSamples by mutableStateOf<List<Long?>>(emptyList())
    var sims by mutableStateOf<SimView?>(null)
    var bandTracker = BandTracker()
    var bandView by mutableStateOf(BandView(permission = true, sim = null, stats = emptyList()))
    var lastBandChange by mutableStateOf<BandChange?>(null)
    var bandLog by mutableStateOf<List<BandChange>>(emptyList())
    var installedApps by mutableStateOf<List<Pair<String, String>>>(emptyList())
    var ignoredApps by mutableStateOf<Set<String>>(emptySet())
    var today by mutableStateOf(LocalDate.now())
    val iconCache = android.util.LruCache<String, ImageBitmap>(120)
    val vmScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate)
    var testJob: Job? = null
    var pingJob: Job? = null
    var ipJob: Job? = null
    var lastIpKey: String? = null

    override fun onCleared() {
        vmScope.cancel()
        super.onCleared()
    }
}

class MainActivity : ComponentActivity() {
    private lateinit var state: MainState
    private lateinit var prefs: Prefs
    private lateinit var reader: UsageReader
    private lateinit var net: NetReader
    private lateinit var bandReader: BandReader
    private lateinit var simReader: SimReader
    private var isMediaTek = true

    private fun readSettings() = SettingsState(
        themeMode = prefs.themeMode,
        cycleDay = prefs.cycleDay,
        quotaGb = prefs.quotaGb,
        quotaAlertOn = prefs.quotaAlertOn,
        pingOn = prefs.pingOn,
        pingHost = prefs.pingHost,
        bgAlertOn = prefs.bgAlertOn,
        bgAlertMb = prefs.bgAlertMb,
        bgAlertIgnoreCount = prefs.bgAlertIgnore.size,
        quietOn = prefs.quietOn,
        quietStart = prefs.quietStart,
        quietEnd = prefs.quietEnd,
        weeklyOn = prefs.weeklyOn,
        floatOn = prefs.floatOn,
        floatAllowed = Settings.canDrawOverlays(this),
        floatCompact = prefs.floatCompact,
        floatPing = prefs.floatPing,
        floatAutoHide = prefs.floatAutoHide,
        speedTestOn = prefs.speedTestOn,
        publicIpOn = prefs.publicIpOn,
        speedGraphOn = prefs.speedGraphOn,
        signalLogOn = prefs.signalLogOn,
        bandOn = prefs.bandOn,
        notifTopOn = prefs.notifTopOn,
        simsOn = prefs.simsOn,
        batteryFree = state.batteryFree,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state = ViewModelProvider(this)[MainState::class.java]
        prefs = Prefs(this)
        reader = UsageReader(this)
        net = NetReader(this)
        bandReader = BandReader(this)
        simReader = SimReader(this)
        isMediaTek = hasMediaTekEngineerMode(this)
        state.settings = readSettings()
        state.testHistory = prefs.speedTests
        state.bandLog = prefs.bandLog
        state.lastBandChange = state.bandLog.firstOrNull()
        state.ignoredApps = prefs.bgAlertIgnore
        state.bandView = state.bandView.copy(isMediaTek = isMediaTek)
        applySystemBars(prefs.themeMode)
        val meter = SpeedMeter(this)
        val power = getSystemService(PowerManager::class.java)

        // Selama layar terlihat: kecepatan tiap detik, sinyal/band/SIM/ping tiap 2 detik (di IO), pemakaian tiap 5 detik, grafik 7 hari tiap 30 detik.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Izin "tampil di atas aplikasi lain" bisa berubah saat kembali dari layar izin.
                state.settings = readSettings()
                state.today = LocalDate.now()
                var tick = 0
                while (true) {
                    val sample = withContext(Dispatchers.IO) { meter.sample() }
                    state.speed = sample
                    state.speedHistory = (state.speedHistory + sample).takeLast(GRAPH_POINTS)
                    state.speedSeq++
                    if (tick % 2 == 0) {
                        state.netInfo = withContext(Dispatchers.IO) { net.read() }
                    }
                    // Band aktif juga dibaca di tab Jaringan (keterangan di kartu Sinyal seluler).
                    val bandsVisible = state.pages.lastOrNull() == MainPage.BANDS ||
                        (state.pages.isEmpty() && state.tab == MainTab.NETWORK && prefs.bandOn)
                    if (tick % 2 == 0 && bandsVisible) readBands()
                    if (tick % 2 == 0 && state.pages.isEmpty() && state.tab == MainTab.NETWORK) {
                        readSims()
                        // Ping berurutan (tanpa tumpang tindih) tiap 2 detik selama tab Jaringan terbuka.
                        if (prefs.pingOn && state.pingJob?.isActive != true) {
                            val host = prefs.pingHost
                            state.pingJob = launch {
                                val p = tcpPing(host)
                                if (prefs.pingOn && prefs.pingHost == host) {
                                    state.ping = p
                                    state.pingSamples = (state.pingSamples + p).takeLast(30)
                                }
                            }
                        }
                    }
                    if (tick % 60 == 0) {
                        state.signalLog = prefs.signalLog
                        val nowDate = LocalDate.now()
                        if (nowDate != state.today) state.today = nowDate
                    }
                    if (tick % 5 == 0) {
                        state.hasAccess = reader.hasAccess()
                        state.batteryFree = power.isIgnoringBatteryOptimizations(packageName)
                        if (state.hasAccess) state.snap = withContext(Dispatchers.IO) { reader.read(prefs.cycleDay) }
                    }
                    if (tick % 30 == 0 && state.hasAccess) {
                        val today = LocalDate.now()
                        state.today = today
                        state.week = withContext(Dispatchers.IO) { reader.daily(today.minusDays(6), today) }
                    }
                    tick++
                    delay(1000)
                }
            }
        }
        // Cek update otomatis (paling sering tiap 6 jam).
        lifecycleScope.launch {
            state.update = withContext(Dispatchers.IO) { UpdateChecker.newer(prefs) }
        }

        setContent {
            val s = state.settings ?: return@setContent
            val dark = when (s.themeMode) {
                Prefs.THEME_LIGHT -> false
                Prefs.THEME_DARK -> true
                else -> isSystemInDarkTheme()
            }
            AppTheme(dark) {
                val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    MonitorService.start(this)
                }
                LaunchedEffect(Unit) {
                    val needAsk = Build.VERSION.SDK_INT >= 33 &&
                        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    if (needAsk) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else MonitorService.start(this@MainActivity)
                }
                val netKey = state.netInfo?.let { "${it.active}|${it.vpn}" }
                LaunchedEffect(state.tab, s.publicIpOn, netKey) {
                    if (!s.publicIpOn) {
                        state.ipJob?.cancel()
                        state.ip = null
                        state.lastIpKey = null
                    } else if (state.tab == MainTab.NETWORK) {
                        if (state.ip !is IpState.Ready || state.lastIpKey != netKey) {
                            loadIp(netKey)
                        }
                    }
                }
                LaunchedEffect(s.speedTestOn) { if (!s.speedTestOn && state.tab == MainTab.TEST) state.tab = MainTab.HOME }
                BackHandler(enabled = state.pages.isNotEmpty() || state.tab != MainTab.HOME) {
                    if (state.pages.isNotEmpty()) state.pages.removeAt(state.pages.lastIndex) else state.tab = MainTab.HOME
                }
                val page = state.pages.lastOrNull()
                if (page != null) {
                    PageContent(page, s)
                } else {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) { TabContent(s) }
                        // Tema gelap pekat: garis tipis pemisah tab bawah dari isi (semua sama-sama hitam).
                        if (LocalAmoled.current) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        NavigationBar {
                            NavigationBarItem(
                                selected = state.tab == MainTab.HOME, onClick = { state.tab = MainTab.HOME },
                                icon = { Icon(Icons.Filled.Home, contentDescription = null) }, label = { Text("Beranda") },
                            )
                            NavigationBarItem(
                                selected = state.tab == MainTab.HISTORY, onClick = { state.tab = MainTab.HISTORY },
                                icon = { Icon(Icons.Filled.DateRange, contentDescription = null) }, label = { Text("Riwayat") },
                            )
                            NavigationBarItem(
                                selected = state.tab == MainTab.NETWORK, onClick = { state.tab = MainTab.NETWORK },
                                icon = { Icon(painterResource(R.drawable.ic_signal), contentDescription = null) }, label = { Text("Jaringan") },
                            )
                            if (s.speedTestOn) {
                                NavigationBarItem(
                                    selected = state.tab == MainTab.TEST, onClick = { state.tab = MainTab.TEST },
                                    icon = { Icon(painterResource(R.drawable.ic_tile), contentDescription = null) }, label = { Text("Tes") },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun TabContent(s: SettingsState) {
        val noInsets = WindowInsets(0.dp)
        val simLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            lifecycleScope.launch { readSims() }
        }
        when (state.tab) {
            MainTab.HOME -> HomeScreen(
                speed = state.speed,
                snap = state.snap,
                week = state.week,
                hasAccess = state.hasAccess,
                quotaGb = s.quotaGb,
                update = state.update,
                onOpenUsageAccess = ::openUsageAccess,
                onOpenSettings = { state.pages.add(MainPage.SETTINGS) },
                onOpenHistory = { state.tab = MainTab.HISTORY },
                onUpdate = { openUrl(it.apkUrl ?: it.pageUrl) },
                onShare = ::shareSummary,
                insets = noInsets,
            )
            MainTab.HISTORY -> HistoryScreen(
                cycleDay = s.cycleDay,
                loadDays = { f, t -> withContext(Dispatchers.IO) { reader.daily(f, t) } },
                loadApps = { f, t -> withContext(Dispatchers.IO) { reader.perApp(f, t) } },
                appIcon = ::appIcon,
                onBack = null,
                today = state.today,
                loadAppDays = { uid, f, t -> withContext(Dispatchers.IO) { reader.dailyForApp(uid, f, t) } },
                insets = noInsets,
            )
            MainTab.NETWORK -> NetworkScreen(
                info = state.netInfo,
                ping = state.ping,
                pingOn = s.pingOn,
                pingHost = s.pingHost,
                ip = state.ip,
                onRefreshIp = { loadIp(state.netInfo?.let { "${it.active}|${it.vpn}" }) },
                onOpenCellular = { state.pages.add(MainPage.CELLULAR) },
                onOpenBand = if (s.bandOn) ({ openBands() }) else null,
                activeBands = if (s.bandOn) activeBandsLabel(state.bandView) else null,
                lastBandChange = if (s.bandOn) state.lastBandChange else null,
                bandLog = if (s.bandOn) state.bandLog else emptyList(),
                onClearBandLog = {
                    prefs.bandLog = emptyList()
                    state.bandLog = emptyList()
                    state.lastBandChange = null
                },
                pingStats = if (s.pingOn) pingStats(state.pingSamples) else null,
                onPickPingHost = { applySetting(SettingChange.PingHost(it)) },
                sims = if (s.simsOn) state.sims else null,
                onAllowSims = { simLauncher.launch(Manifest.permission.READ_PHONE_STATE) },
                speedHistory = if (s.speedGraphOn) state.speedHistory else null,
                speedSeq = state.speedSeq,
                signalLog = if (s.signalLogOn) state.signalLog else null,
                onClearSignalLog = {
                    prefs.signalLog = emptyList()
                    state.signalLog = emptyList()
                },
                insets = noInsets,
            )
            MainTab.TEST -> SpeedTestScreen(
                state = state.testState,
                onCellular = state.netInfo?.active == "Seluler",
                history = state.testHistory,
                onStart = ::startTest,
                onStop = { state.testJob?.cancel() },
                onDelete = { target ->
                    val next = state.testHistory.filterNot { it === target || (it.time == target.time && it.down == target.down && it.up == target.up) }
                    prefs.speedTests = next
                    state.testHistory = next
                },
                onClearHistory = {
                    prefs.speedTests = emptyList()
                    state.testHistory = emptyList()
                },
                insets = noInsets,
            )
        }
    }

    @Composable
    private fun PageContent(page: MainPage, s: SettingsState) {
        when (page) {
            MainPage.SETTINGS -> {
                val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
                    if (uri != null) {
                        lifecycleScope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                try {
                                    contentResolver.openOutputStream(uri)?.use { it.write(prefs.exportBackup().toByteArray(Charsets.UTF_8)) } != null
                                } catch (_: Exception) {
                                    false
                                }
                            }
                            Toast.makeText(
                                this@MainActivity,
                                if (ok) "Setelan berhasil dicadangkan" else "Gagal menyimpan file cadangan",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
                val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) {
                        lifecycleScope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                try {
                                    val text = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: return@withContext false
                                    prefs.importBackup(text)
                                } catch (_: Exception) {
                                    false
                                }
                            }
                            if (ok) {
                                state.settings = readSettings()
                                state.testHistory = prefs.speedTests
                                state.bandLog = prefs.bandLog
                                state.lastBandChange = state.bandLog.firstOrNull()
                                state.signalLog = prefs.signalLog
                                state.ignoredApps = prefs.bgAlertIgnore
                                state.bandView = withLocked(state.bandView)
                                applySystemBars(prefs.themeMode)
                                MonitorService.refreshTile(this@MainActivity)
                                Toast.makeText(this@MainActivity, "Setelan berhasil dipulihkan", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(this@MainActivity, "File cadangan tidak valid", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
                SettingsScreen(
                    state = s.copy(batteryFree = state.batteryFree),
                    onChange = ::applySetting,
                    onOpenCellular = { state.pages.add(MainPage.CELLULAR) },
                    onOpenOverlayPermission = ::openOverlayPermission,
                    onOpenBattery = ::openBattery,
                    onOpenAbout = { state.pages.add(MainPage.ABOUT) },
                    onOpenBgWhitelist = ::openWhitelist,
                    onExportBackup = { exportLauncher.launch("amier-monitor-backup.json") },
                    onImportBackup = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    onBack = { state.pages.removeAt(state.pages.lastIndex) },
                )
            }
            MainPage.WHITELIST -> WhitelistScreen(
                apps = state.installedApps,
                ignored = state.ignoredApps,
                onToggle = { pkg, add ->
                    val next = if (add) state.ignoredApps + pkg else state.ignoredApps - pkg
                    prefs.bgAlertIgnore = next
                    state.ignoredApps = next
                    state.settings = readSettings()
                },
                onBack = { state.pages.removeAt(state.pages.lastIndex) },
            )
            MainPage.ABOUT -> AboutScreen(
                status = state.updateStatus,
                onCheck = ::checkUpdate,
                onUpdate = { openUrl(it.apkUrl ?: it.pageUrl) },
                onBack = { state.pages.removeAt(state.pages.lastIndex) },
            )
            MainPage.BANDS -> {
                val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                    lifecycleScope.launch { readBands() }
                }
                BandScreen(
                    view = state.bandView,
                    onRequestPermission = {
                        locLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    },
                    onOpenBandMode = { sel ->
                        if (sel.isNotEmpty()) {
                            Toast.makeText(
                                this,
                                "Setelah menekan SET di BandMode, kembali lalu ketuk \"Simpan sebagai band dikunci\".",
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                        openBandMode()
                    },
                    onSaveLock = { sel ->
                        prefs.lockedBands = encodeBands(sel)
                        prefs.lockedAt = System.currentTimeMillis()
                        state.bandView = withLocked(state.bandView)
                        // Sel 5G tersimpulkan bisa berubah; mulai ukur ulang.
                        state.bandTracker = BandTracker()
                        Toast.makeText(this, "Band dikunci disimpan", Toast.LENGTH_SHORT).show()
                    },
                    onClearLock = {
                        prefs.lockedBands = ""
                        prefs.lockedAt = 0L
                        state.bandView = withLocked(state.bandView)
                    },
                    onBack = { state.pages.removeAt(state.pages.lastIndex) },
                    onOpenCellular = { state.pages.add(MainPage.CELLULAR) },
                    onTestSpeed = {
                        state.pages.clear()
                        if (s.speedTestOn) {
                            state.tab = MainTab.TEST
                            startTest()
                        }
                    },
                )
            }
            MainPage.CELLULAR -> CellularScreen(
                onRadioInfoModern = { openFirst(component("com.android.phone", "com.android.phone.settings.RadioInfo")) },
                onRadioInfoLegacy = {
                    openFirst(
                        component("com.android.settings", "com.android.settings.RadioInfo"),
                        component("com.android.settings", "com.android.settings.Settings\$RadioInfoActivity"),
                    )
                },
                onTestingMenu = {
                    openFirst(
                        component("com.android.settings", "com.android.settings.TestingSettings"),
                        component("com.android.settings", "com.android.settings.Settings\$TestingSettingsActivity"),
                    )
                },
                onStandardSettings = {
                    openFirst(
                        Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS),
                        Intent(Settings.ACTION_DATA_ROAMING_SETTINGS),
                        Intent(Settings.ACTION_WIRELESS_SETTINGS),
                    )
                },
                onBack = { state.pages.removeAt(state.pages.lastIndex) },
            )
        }
    }

    private fun applySetting(c: SettingChange) {
        when (c) {
            is SettingChange.Theme -> { prefs.themeMode = c.mode; applySystemBars(c.mode) }
            is SettingChange.CycleDay -> {
                prefs.cycleDay = c.day
                if (state.hasAccess) {
                    lifecycleScope.launch { state.snap = withContext(Dispatchers.IO) { reader.read(c.day) } }
                }
            }
            is SettingChange.Quota -> prefs.quotaGb = c.gb
            is SettingChange.QuotaAlert -> prefs.quotaAlertOn = c.on
            is SettingChange.Ping -> {
                prefs.pingOn = c.on
                state.pingJob?.cancel()
                state.pingJob = null
                if (!c.on) state.ping = null
                state.pingSamples = emptyList()
            }
            is SettingChange.PingHost -> {
                prefs.pingHost = c.host
                state.pingJob?.cancel()
                state.pingJob = null
                state.ping = null
                state.pingSamples = emptyList()
            }
            is SettingChange.BgAlert -> prefs.bgAlertOn = c.on
            is SettingChange.BgAlertMb -> prefs.bgAlertMb = c.mb
            is SettingChange.Quiet -> prefs.quietOn = c.on
            is SettingChange.QuietStart -> prefs.quietStart = c.hour
            is SettingChange.QuietEnd -> prefs.quietEnd = c.hour
            is SettingChange.Weekly -> prefs.weeklyOn = c.on
            is SettingChange.Floating -> {
                prefs.floatOn = c.on
                if (c.on && !MonitorService.running) MonitorService.start(this)
                MonitorService.refreshTile(this)
            }
            is SettingChange.FloatCompact -> prefs.floatCompact = c.on
            is SettingChange.FloatPing -> prefs.floatPing = c.on
            is SettingChange.FloatAutoHide -> prefs.floatAutoHide = c.on
            is SettingChange.SpeedTestTab -> prefs.speedTestOn = c.on
            is SettingChange.PublicIpOn -> prefs.publicIpOn = c.on
            is SettingChange.SpeedGraph -> prefs.speedGraphOn = c.on
            is SettingChange.SignalLog -> { prefs.signalLogOn = c.on; state.signalLog = prefs.signalLog }
            is SettingChange.BandLock -> prefs.bandOn = c.on
            is SettingChange.NotifTop -> prefs.notifTopOn = c.on
            is SettingChange.Sims -> { prefs.simsOn = c.on; if (!c.on) state.sims = null }
        }
        state.settings = readSettings()
    }

    private fun openWhitelist() {
        state.pages.add(MainPage.WHITELIST)
        if (state.installedApps.isEmpty()) {
            lifecycleScope.launch {
                val list = withContext(Dispatchers.IO) {
                    val pm = packageManager
                    pm.getInstalledApplications(0)
                        .filter {
                            it.packageName != packageName && (
                                (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0 ||
                                    pm.getLaunchIntentForPackage(it.packageName) != null
                                )
                        }
                        .map { it.packageName to pm.getApplicationLabel(it).toString() }
                        .sortedBy { it.second.lowercase() }
                }
                state.installedApps = list
            }
        }
    }

    /** Buka layar Lock band dengan mempertahankan sampel yang sudah terkumpul di tab Jaringan. */
    private fun openBands() {
        state.bandView = withLocked(
            state.bandView.copy(
                stats = state.bandTracker.stats(),
                isMediaTek = isMediaTek,
            ),
        )
        state.pages.add(MainPage.BANDS)
        lifecycleScope.launch { readBands() }
    }

    /** "5G n40 · 4G+ B3+B1" untuk kartu Sinyal seluler; null bila belum terbaca/tidak ada izin. */
    private fun activeBandsLabel(v: BandView): String? {
        if (!v.permission) return null
        return formatActiveBands(v.stats)
    }

    /** Tambahkan pilihan band yang tersimpan ke tampilan. */
    private fun withLocked(v: BandView): BandView {
        val at = prefs.lockedAt.takeIf { it > 0 }?.let {
            java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("d MMM, HH.mm", ID_LOCALE))
        }
        return v.copy(locked = decodeBands(prefs.lockedBands), lockedAt = at, isMediaTek = isMediaTek)
    }

    /** Sinyal SIM selain SIM data (kartu "SIM lain"). */
    private suspend fun readSims() {
        if (!prefs.simsOn) return
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            state.sims = SimView.NeedPermission
            return
        }
        state.sims = withContext(Dispatchers.IO) {
            try {
                SimView.Ready(simReader.read().filter { !it.isData })
            } catch (_: Exception) {
                null
            }
        }
    }

    private suspend fun readBands() {
        val granted = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            state.bandView = state.bandView.copy(permission = false)
            return
        }
        try {
            val r = withContext(Dispatchers.IO) { bandReader.read() }
            val sim = withContext(Dispatchers.IO) { bandReader.dataSim() }
            val locked = decodeBands(prefs.lockedBands)
            val cells = withNsa(r, locked)
            state.bandTracker.add(cells)
            val guess = nsaGuess(r, locked)
            val stats = state.bandTracker.stats()
            formatActiveBands(stats)?.let { label ->
                val now = System.currentTimeMillis()
                val prev = prefs.lastBands
                if (label != prev) {
                    val updatedLog = recordBandChange(prev, label, prefs.bandLog, now)
                    prefs.bandLog = updatedLog
                    state.bandLog = updatedLog
                    state.lastBandChange = updatedLog.firstOrNull()
                    prefs.lastBands = label
                    prefs.lastBandsAt = now
                    BandWidget.update(this)
                } else if (now - prefs.lastBandsAt > 60_000) {
                    prefs.lastBandsAt = now
                    BandWidget.update(this)
                }
            }
            state.bandView = withLocked(
                BandView(
                    permission = true,
                    sim = sim,
                    stats = stats,
                    inferred = guess?.band,
                    inferredBy = guess?.source,
                    nrPresent = r.nrPresent,
                    rounds = state.bandView.rounds + 1,
                    isMediaTek = isMediaTek,
                ),
            )
        } catch (_: SecurityException) {
            state.bandView = state.bandView.copy(permission = false)
        } catch (_: Exception) {
        }
    }

    /**
     * Buka menu BandMode MediaTek. Aplikasi lain biasanya tidak boleh membukanya langsung,
     * jadi cadangannya: salin kode EngineerMode lalu buka aplikasi Telepon dengan kode sudah terisi.
     */
    private fun openBandMode() {
        val em = "com.mediatek.engineermode"
        val direct = listOfNotNull(
            component(em, "$em.bandselect.BandModeSimSelect"),
            component(em, "$em.bandselect.BandSelect"),
            component(em, "$em.EngineerMode"),
            packageManager.getLaunchIntentForPackage(em),
        )
        for (i in direct) {
            try {
                startActivity(i)
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        val code = "*#*#3646633#*#*"
        val clip = getSystemService(android.content.ClipboardManager::class.java)
        clip.setPrimaryClip(android.content.ClipData.newPlainText("Kode EngineerMode", code))
        try {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(code))))
            Toast.makeText(
                this,
                "Kode $code sudah disalin. Kalau menu belum terbuka, hapus isi lalu tempel/ketik kodenya. Lalu: Connectivity → BandMode",
                Toast.LENGTH_LONG,
            ).show()
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Kode $code disalin. Ketik di aplikasi Telepon.", Toast.LENGTH_LONG).show()
        }
    }

    private fun loadIp(key: String? = null) {
        state.ipJob?.cancel()
        state.lastIpKey = key
        state.ip = IpState.Loading
        state.ipJob = state.vmScope.launch {
            val r = withContext(Dispatchers.IO) { fetchPublicIp() }
            state.ip = r.ip?.let { IpState.Ready(it) } ?: IpState.Failed(r.error ?: "Tidak diketahui")
        }
    }

    private fun startTest() {
        if (state.testJob?.isActive == true) return
        val appCtx = applicationContext
        val netSnap = NetReader(appCtx)
        val bandPref = Prefs(appCtx)
        state.testJob = state.vmScope.launch {
            try {
                state.testState = TestState.Running("Ping", null, null, null, 0.0)
                val activeBefore = withContext(Dispatchers.IO) { netSnap.activeLabel() }
                // Band aktif saat tes (hanya di seluler & bila izin lokasi ada), untuk perbandingan per band.
                val testBand = if (bandPref.bandOn && activeBefore == "Seluler") {
                    readBands()
                    activeBandsLabel(state.bandView).orEmpty()
                } else {
                    ""
                }
                // Ping gagal (mis. port diblokir) tidak menggagalkan tes; ditulis -1 (tampil "—").
                val (pingMin, pingJitter) = SpeedTest.pingWithJitter()
                val p = pingMin ?: -1L
                val j = pingJitter ?: -1L
                val uiPing = p.takeIf { it >= 0L }
                state.testState = TestState.Running("Unduh", uiPing, null, null, 0.0)
                val dlMeta = SpeedTest.downloadWithMeta { v ->
                    state.vmScope.launch {
                        if (state.testJob?.isActive == true) {
                            state.testState = TestState.Running("Unduh", uiPing, null, null, v)
                        }
                    }
                }
                val d = dlMeta.mbps
                state.testState = TestState.Running("Unggah", uiPing, d, null, 0.0)
                val u = SpeedTest.upload { v ->
                    state.vmScope.launch {
                        if (state.testJob?.isActive == true) {
                            state.testState = TestState.Running("Unggah", uiPing, d, null, v)
                        }
                    }
                }
                val activeAfter = withContext(Dispatchers.IO) { netSnap.activeLabel() }
                val finalBand = if (activeAfter == "Seluler") testBand else ""
                val r = SpeedResult(System.currentTimeMillis(), p, d, u, activeAfter, finalBand, j, dlMeta.server)
                bandPref.speedTests = listOf(r) + bandPref.speedTests
                state.testHistory = bandPref.speedTests
                state.testState = TestState.Done(r)
            } catch (e: CancellationException) {
                state.testState = TestState.Idle
                throw e
            } catch (e: Exception) {
                state.testState = TestState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun shareSummary() {
        val s = state.snap ?: return
        val quotaGb = prefs.quotaGb
        lifecycleScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    val bmp = ShareCard.render(s, quotaGb)
                    try {
                        ShareCard.writeFile(this@MainActivity, bmp)
                    } finally {
                        bmp.recycle()
                    }
                }
                ShareCard.launchShare(this@MainActivity, uri)
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Tidak bisa membagikan gambar", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun checkUpdate() {
        state.updateStatus = UpdateStatus.Checking
        lifecycleScope.launch {
            val latest = withContext(Dispatchers.IO) { UpdateChecker.latest() }
            state.updateStatus = when {
                latest == null -> UpdateStatus.Failed
                latest.build > BuildConfig.BUILD_NUMBER -> UpdateStatus.Available(latest).also { state.update = latest }
                else -> UpdateStatus.Latest
            }
        }
    }

    private fun appIcon(pkg: String): ImageBitmap? {
        state.iconCache.get(pkg)?.let { return it }
        return try {
            packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap().also {
                state.iconCache.put(pkg, it)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun component(pkg: String, cls: String) = Intent(Intent.ACTION_MAIN).apply { component = ComponentName(pkg, cls) }

    /** Buka layar pertama yang tersedia di HP ini (sama seperti menu jaringan seluler Amier Singbox). */
    private fun openFirst(vararg intents: Intent) {
        for (i in intents) {
            try {
                startActivity(i)
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        Toast.makeText(this, "Menu ini tidak tersedia di HP kamu", Toast.LENGTH_LONG).show()
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            // Tidak ada browser.
        }
    }

    private fun openOverlayPermission() {
        openFirst(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
        )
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
        openFirst(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
        )
    }

    @android.annotation.SuppressLint("BatteryLife")
    private fun openBattery() {
        openFirst(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        )
    }
}
