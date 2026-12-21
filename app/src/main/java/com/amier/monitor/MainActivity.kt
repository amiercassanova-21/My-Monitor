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
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private enum class Tab { HOME, HISTORY, NETWORK, TEST }
    private enum class Page { SETTINGS, ABOUT, CELLULAR, BANDS }

    private lateinit var prefs: Prefs
    private lateinit var reader: UsageReader
    private lateinit var net: NetReader
    private var speed by mutableStateOf(Speed(0, 0))
    private var snap by mutableStateOf<Snapshot?>(null)
    private var week by mutableStateOf<List<DayUsage>>(emptyList())
    private var hasAccess by mutableStateOf(true)
    private var batteryFree by mutableStateOf(true)
    private var settings by mutableStateOf<SettingsState?>(null)
    private var tab by mutableStateOf(Tab.HOME)
    private val pages = mutableStateListOf<Page>()
    private var update by mutableStateOf<Release?>(null)
    private var updateStatus by mutableStateOf<UpdateStatus>(UpdateStatus.Idle)
    private var netInfo by mutableStateOf<NetInfo?>(null)
    private var ping by mutableStateOf<Long?>(null)
    private var ip by mutableStateOf<IpState?>(null)
    private var testState by mutableStateOf<TestState>(TestState.Idle)
    private var testHistory by mutableStateOf<List<SpeedResult>>(emptyList())
    private var testJob: Job? = null
    private var speedHistory by mutableStateOf<List<Speed>>(emptyList())
    private var signalLog by mutableStateOf<List<SignalHour>>(emptyList())
    private lateinit var bandReader: BandReader
    private lateinit var simReader: SimReader
    private var pingSamples by mutableStateOf<List<Long?>>(emptyList())
    private var sims by mutableStateOf<SimView?>(null)
    private var bandTracker = BandTracker()
    private var bandView by mutableStateOf(BandView(permission = true, sim = null, stats = emptyList()))
    private val icons = HashMap<String, ImageBitmap?>()

    private fun readSettings() = SettingsState(
        themeMode = prefs.themeMode,
        cycleDay = prefs.cycleDay,
        quotaGb = prefs.quotaGb,
        quotaAlertOn = prefs.quotaAlertOn,
        pingOn = prefs.pingOn,
        pingHost = prefs.pingHost,
        bgAlertOn = prefs.bgAlertOn,
        bgAlertMb = prefs.bgAlertMb,
        weeklyOn = prefs.weeklyOn,
        floatOn = prefs.floatOn,
        floatAllowed = Settings.canDrawOverlays(this),
        speedTestOn = prefs.speedTestOn,
        shareOn = prefs.shareOn,
        publicIpOn = prefs.publicIpOn,
        speedGraphOn = prefs.speedGraphOn,
        signalLogOn = prefs.signalLogOn,
        bandOn = prefs.bandOn,
        simsOn = prefs.simsOn,
        batteryFree = batteryFree,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        reader = UsageReader(this)
        net = NetReader(this)
        bandReader = BandReader(this)
        simReader = SimReader(this)
        settings = readSettings()
        testHistory = prefs.speedTests
        applySystemBars(prefs.themeMode)
        val meter = SpeedMeter(this)
        val power = getSystemService(PowerManager::class.java)

        // Selama layar terlihat: kecepatan tiap detik, sinyal tiap 2 detik, pemakaian tiap 5 detik, grafik 7 hari tiap 30 detik.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Izin "tampil di atas aplikasi lain" bisa berubah saat kembali dari layar izin.
                settings = readSettings()
                var tick = 0
                while (true) {
                    speed = meter.sample()
                    speedHistory = (speedHistory + speed).takeLast(GRAPH_POINTS)
                    if (tick % 2 == 0) netInfo = net.read()
                    // Band aktif juga dibaca di tab Jaringan (keterangan kecil di kartu Sinyal seluler).
                    val bandsVisible = pages.lastOrNull() == Page.BANDS || (pages.isEmpty() && tab == Tab.NETWORK && prefs.bandOn)
                    if (tick % 2 == 0 && bandsVisible) readBands()
                    if (tick % 2 == 0 && pages.isEmpty() && tab == Tab.NETWORK) {
                        readSims()
                        // Ping tiap 2 detik selama tab Jaringan terbuka → jitter & packet loss dari 30 percobaan terakhir.
                        if (prefs.pingOn) launch {
                            val p = tcpPing(prefs.pingHost)
                            ping = p
                            pingSamples = (pingSamples + p).takeLast(30)
                        }
                    }
                    if (tick % 60 == 0) signalLog = prefs.signalLog
                    if (tick % 5 == 0) {
                        hasAccess = reader.hasAccess()
                        batteryFree = power.isIgnoringBatteryOptimizations(packageName)
                        if (hasAccess) snap = withContext(Dispatchers.IO) { reader.read(prefs.cycleDay) }
                        // (Ping tab Jaringan kini tiap 2 detik di atas.)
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
            val s = settings ?: return@setContent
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
                LaunchedEffect(tab, s.publicIpOn) {
                    if (!s.publicIpOn) ip = null
                    else if (tab == Tab.NETWORK && ip !is IpState.Ready) loadIp()
                }
                LaunchedEffect(s.speedTestOn) { if (!s.speedTestOn && tab == Tab.TEST) tab = Tab.HOME }
                BackHandler(enabled = pages.isNotEmpty() || tab != Tab.HOME) {
                    if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) else tab = Tab.HOME
                }
                val page = pages.lastOrNull()
                if (page != null) {
                    PageContent(page, s)
                } else {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) { TabContent(s) }
                        // Tema gelap pekat: garis tipis pemisah tab bawah dari isi (semua sama-sama hitam).
                        if (LocalAmoled.current) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        NavigationBar {
                            NavigationBarItem(
                                selected = tab == Tab.HOME, onClick = { tab = Tab.HOME },
                                icon = { Icon(Icons.Filled.Home, contentDescription = null) }, label = { Text("Beranda") },
                            )
                            NavigationBarItem(
                                selected = tab == Tab.HISTORY, onClick = { tab = Tab.HISTORY },
                                icon = { Icon(Icons.Filled.DateRange, contentDescription = null) }, label = { Text("Riwayat") },
                            )
                            NavigationBarItem(
                                selected = tab == Tab.NETWORK, onClick = { tab = Tab.NETWORK },
                                icon = { Icon(painterResource(R.drawable.ic_signal), contentDescription = null) }, label = { Text("Jaringan") },
                            )
                            if (s.speedTestOn) {
                                NavigationBarItem(
                                    selected = tab == Tab.TEST, onClick = { tab = Tab.TEST },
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
        val simLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { readSims() }
        when (tab) {
            Tab.HOME -> HomeScreen(
                speed = speed,
                snap = snap,
                week = week,
                hasAccess = hasAccess,
                quotaGb = s.quotaGb,
                update = update,
                onOpenUsageAccess = ::openUsageAccess,
                onOpenSettings = { pages.add(Page.SETTINGS) },
                onOpenHistory = { tab = Tab.HISTORY },
                onUpdate = { openUrl(it.apkUrl ?: it.pageUrl) },
                onShare = if (s.shareOn) ::shareSummary else null,
                insets = noInsets,
            )
            Tab.HISTORY -> HistoryScreen(
                cycleDay = s.cycleDay,
                loadDays = { f, t -> withContext(Dispatchers.IO) { reader.daily(f, t) } },
                loadApps = { f, t -> withContext(Dispatchers.IO) { reader.perApp(f, t) } },
                appIcon = ::appIcon,
                onBack = null,
                insets = noInsets,
            )
            Tab.NETWORK -> NetworkScreen(
                info = netInfo,
                ping = ping,
                pingOn = s.pingOn,
                pingHost = s.pingHost,
                ip = ip,
                onRefreshIp = ::loadIp,
                onOpenCellular = { pages.add(Page.CELLULAR) },
                onOpenBand = if (s.bandOn) ({ openBands() }) else null,
                activeBands = if (s.bandOn) activeBandsLabel(bandView) else null,
                pingStats = if (s.pingOn) pingStats(pingSamples) else null,
                sims = if (s.simsOn) sims else null,
                onAllowSims = { simLauncher.launch(Manifest.permission.READ_PHONE_STATE) },
                speedHistory = if (s.speedGraphOn) speedHistory else null,
                signalLog = if (s.signalLogOn) signalLog else null,
                insets = noInsets,
            )
            Tab.TEST -> SpeedTestScreen(
                state = testState,
                onCellular = netInfo?.active == "Seluler",
                history = testHistory,
                onStart = ::startTest,
                onStop = { testJob?.cancel() },
                insets = noInsets,
            )
        }
    }

    @Composable
    private fun PageContent(page: Page, s: SettingsState) {
        when (page) {
            Page.SETTINGS -> SettingsScreen(
                state = s.copy(batteryFree = batteryFree),
                onChange = ::applySetting,
                onOpenCellular = { pages.add(Page.CELLULAR) },
                onOpenOverlayPermission = ::openOverlayPermission,
                onOpenBattery = ::openBattery,
                onOpenAbout = { pages.add(Page.ABOUT) },
                onBack = { pages.removeAt(pages.lastIndex) },
            )
            Page.ABOUT -> AboutScreen(
                status = updateStatus,
                onCheck = ::checkUpdate,
                onUpdate = { openUrl(it.apkUrl ?: it.pageUrl) },
                onBack = { pages.removeAt(pages.lastIndex) },
            )
            Page.BANDS -> {
                val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                    readBands()
                }
                BandScreen(
                    view = bandView,
                    onRequestPermission = {
                        locLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    },
                    onOpenBandMode = { sel ->
                        if (sel.isNotEmpty()) {
                            prefs.lockedBands = encodeBands(sel)
                            prefs.lockedAt = System.currentTimeMillis()
                            bandView = withLocked(bandView)
                        }
                        openBandMode()
                    },
                    onSaveLock = { sel ->
                        prefs.lockedBands = encodeBands(sel)
                        prefs.lockedAt = System.currentTimeMillis()
                        bandView = withLocked(bandView)
                        // Sel 5G tersimpulkan bisa berubah; mulai ukur ulang.
                        bandTracker = BandTracker()
                        Toast.makeText(this, "Band dikunci disimpan", Toast.LENGTH_SHORT).show()
                    },
                    onClearLock = {
                        prefs.lockedBands = ""
                        prefs.lockedAt = 0L
                        bandView = withLocked(bandView)
                    },
                    onBack = { pages.removeAt(pages.lastIndex) },
                )
            }
            Page.CELLULAR -> CellularScreen(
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
                onBack = { pages.removeAt(pages.lastIndex) },
            )
        }
    }

    private fun applySetting(c: SettingChange) {
        when (c) {
            is SettingChange.Theme -> { prefs.themeMode = c.mode; applySystemBars(c.mode) }
            is SettingChange.CycleDay -> prefs.cycleDay = c.day
            is SettingChange.Quota -> prefs.quotaGb = c.gb
            is SettingChange.QuotaAlert -> prefs.quotaAlertOn = c.on
            is SettingChange.Ping -> { prefs.pingOn = c.on; if (!c.on) ping = null; pingSamples = emptyList() }
            is SettingChange.PingHost -> { prefs.pingHost = c.host; ping = null; pingSamples = emptyList() }
            is SettingChange.BgAlert -> prefs.bgAlertOn = c.on
            is SettingChange.BgAlertMb -> prefs.bgAlertMb = c.mb
            is SettingChange.Weekly -> prefs.weeklyOn = c.on
            is SettingChange.Floating -> { prefs.floatOn = c.on; MonitorService.refreshTile(this) }
            is SettingChange.SpeedTestTab -> prefs.speedTestOn = c.on
            is SettingChange.ShareOn -> prefs.shareOn = c.on
            is SettingChange.PublicIpOn -> prefs.publicIpOn = c.on
            is SettingChange.SpeedGraph -> prefs.speedGraphOn = c.on
            is SettingChange.SignalLog -> { prefs.signalLogOn = c.on; signalLog = prefs.signalLog }
            is SettingChange.BandLock -> prefs.bandOn = c.on
            is SettingChange.Sims -> { prefs.simsOn = c.on; if (!c.on) sims = null }
        }
        settings = readSettings()
    }

    /** Buka layar Lock band dengan pengukuran baru (kestabilan dihitung dari awal). */
    private fun openBands() {
        bandTracker = BandTracker()
        bandView = withLocked(bandView.copy(stats = emptyList(), inferred = null, inferredBy = null, nrPresent = null, rounds = 0))
        pages.add(Page.BANDS)
        readBands()
    }

    /** "5G n40 · 4G B3" untuk keterangan kecil di kartu Sinyal seluler; null bila belum terbaca/tidak ada izin. */
    private fun activeBandsLabel(v: BandView): String? {
        if (!v.permission) return null
        return v.stats.filter { it.active }
            .sortedWith(compareByDescending<BandStat> { it.band.rat }.thenBy { it.band.num })
            .joinToString(" · ") { "${it.band.rat.label} ${if (it.band.unknown) "band ?" else it.band.name}" }
            .ifEmpty { null }
    }

    /** Tambahkan pilihan band yang tersimpan ke tampilan. */
    private fun withLocked(v: BandView): BandView {
        val at = prefs.lockedAt.takeIf { it > 0 }?.let {
            java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("d MMM, HH.mm", ID_LOCALE))
        }
        return v.copy(locked = decodeBands(prefs.lockedBands), lockedAt = at)
    }

    /** Sinyal SIM selain SIM data (kartu "SIM lain"). */
    private fun readSims() {
        if (!prefs.simsOn) return
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            sims = SimView.NeedPermission
            return
        }
        sims = try {
            SimView.Ready(simReader.read().filter { !it.isData })
        } catch (_: Exception) {
            null
        }
    }

    private fun readBands() {
        val granted = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            bandView = bandView.copy(permission = false)
            return
        }
        try {
            val r = bandReader.read()
            val locked = decodeBands(prefs.lockedBands)
            val cells = withNsa(r, locked)
            bandTracker.add(cells)
            val guess = nsaGuess(r, locked)
            activeBandsLabel(BandView(true, null, bandTracker.stats()))?.let { label ->
                if (label != prefs.lastBands || System.currentTimeMillis() - prefs.lastBandsAt > 60_000) {
                    prefs.lastBands = label
                    prefs.lastBandsAt = System.currentTimeMillis()
                    BandWidget.update(this)
                }
            }
            bandView = withLocked(
                BandView(
                    permission = true,
                    sim = bandReader.dataSim(),
                    stats = bandTracker.stats(),
                    inferred = guess?.band,
                    inferredBy = guess?.source,
                    nrPresent = r.nrPresent,
                    rounds = bandView.rounds + 1,
                ),
            )
        } catch (_: SecurityException) {
            bandView = bandView.copy(permission = false)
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

    private fun loadIp() {
        ip = IpState.Loading
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { fetchPublicIp() }
            ip = r.ip?.let { IpState.Ready(it) } ?: IpState.Failed(r.error ?: "Tidak diketahui")
        }
    }

    private fun startTest() {
        if (testJob?.isActive == true) return
        testJob = lifecycleScope.launch {
            try {
                testState = TestState.Running("Ping", null, null, null, 0.0)
                // Band aktif saat tes (hanya di seluler & bila izin lokasi ada), untuk perbandingan per band.
                val testBand = if (prefs.bandOn && net.activeLabel() == "Seluler") {
                    readBands()
                    activeBandsLabel(bandView).orEmpty()
                } else {
                    ""
                }
                // Ping gagal (mis. port diblokir) tidak menggagalkan tes; ditulis 0.
                val p = SpeedTest.ping() ?: 0L
                testState = TestState.Running("Unduh", p, null, null, 0.0)
                val d = SpeedTest.download { v -> testState = TestState.Running("Unduh", p, null, null, v) }
                testState = TestState.Running("Unggah", p, d, null, 0.0)
                val u = SpeedTest.upload { v -> testState = TestState.Running("Unggah", p, d, null, v) }
                val r = SpeedResult(System.currentTimeMillis(), p, d, u, net.activeLabel(), testBand)
                prefs.speedTests = listOf(r) + prefs.speedTests
                testHistory = prefs.speedTests
                testState = TestState.Done(r)
            } catch (e: CancellationException) {
                testState = TestState.Idle
                throw e
            } catch (e: Exception) {
                testState = TestState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun shareSummary() {
        val s = snap ?: return
        lifecycleScope.launch {
            val bmp = withContext(Dispatchers.Default) { ShareCard.render(s) }
            try {
                ShareCard.share(this@MainActivity, bmp)
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Tidak bisa membagikan gambar", Toast.LENGTH_SHORT).show()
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
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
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
