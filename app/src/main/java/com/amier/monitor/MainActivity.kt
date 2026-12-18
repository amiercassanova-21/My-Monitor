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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var speed by mutableStateOf(Speed(0, 0))
    private var snap by mutableStateOf<Snapshot?>(null)
    private var hasAccess by mutableStateOf(true)
    private var batteryFree by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = Prefs(this)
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
            AppTheme {
                val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    if (prefs.monitorOn) MonitorService.start(this)
                }
                LaunchedEffect(Unit) {
                    val needAsk = Build.VERSION.SDK_INT >= 33 &&
                        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    if (needAsk) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else if (prefs.monitorOn) MonitorService.start(this@MainActivity)
                }
                Screen(
                    speed = speed,
                    snap = snap,
                    hasAccess = hasAccess,
                    batteryFree = batteryFree,
                    prefs = prefs,
                    onOpenUsageAccess = ::openUsageAccess,
                    onOpenBattery = ::openBattery,
                    onMonitorChange = { on ->
                        prefs.monitorOn = on
                        if (on) MonitorService.start(this) else MonitorService.stop(this)
                    },
                )
            }
        }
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

@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme(primary = Color(0xFF5EEAD4))
        else -> lightColorScheme(primary = Color(0xFF0F766E))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

// Angka tabular supaya digit tidak "melompat" saat berubah tiap detik.
private val Tnum = TextStyle(fontFeatureSettings = "tnum")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Screen(
    speed: Speed,
    snap: Snapshot?,
    hasAccess: Boolean,
    batteryFree: Boolean,
    prefs: Prefs,
    onOpenUsageAccess: () -> Unit,
    onOpenBattery: () -> Unit,
    onMonitorChange: (Boolean) -> Unit,
) {
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) }) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!hasAccess) AccessCard(onOpenUsageAccess)
            SpeedCard(speed)
            UsageCard("Hari ini", snap?.today, null)
            val since = snap?.cycleFrom?.format(DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("id-ID")))
            UsageCard(
                if (since != null) "Bulan ini (sejak $since)" else "Bulan ini",
                snap?.cycle,
                prefs.pricePerGb.takeIf { it > 0 },
            )
            SettingsCard(prefs, batteryFree, onOpenBattery, onMonitorChange)
            Text(
                "By: Amier Cassanova · v${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_NUMBER})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            )
        }
    }
}

@Composable
private fun AccessCard(onOpen: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Izin dibutuhkan", style = MaterialTheme.typography.titleMedium)
            Text(
                "Untuk membaca pemakaian seluler & WiFi, aktifkan \"Akses penggunaan\" untuk Amier Monitor. " +
                    "Kecepatan live tetap jalan tanpa izin ini.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onOpen) { Text("Buka Akses penggunaan") }
        }
    }
}

@Composable
private fun SpeedCard(speed: Speed) {
    Card {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            SpeedValue("Unduh", "↓ ${formatSpeed(speed.down)}")
            SpeedValue("Unggah", "↑ ${formatSpeed(speed.up)}")
        }
    }
}

@Composable
private fun SpeedValue(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleLarge.merge(Tnum), fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun UsageCard(title: String, usage: Usage?, pricePerGb: Long?) {
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                if (usage != null) formatBytes(usage.total) else "—",
                style = MaterialTheme.typography.displaySmall.merge(Tnum),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
            InfoRow("Seluler", usage?.let { formatBytes(it.mobile) })
            InfoRow("WiFi", usage?.let { formatBytes(it.wifi) })
            if (pricePerGb != null && usage != null) {
                InfoRow("Estimasi biaya seluler", formatRupiah(costOf(usage.mobile, pricePerGb)))
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String?) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(value ?: "—", style = MaterialTheme.typography.bodyLarge.merge(Tnum), fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SettingsCard(
    prefs: Prefs,
    batteryFree: Boolean,
    onOpenBattery: () -> Unit,
    onMonitorChange: (Boolean) -> Unit,
) {
    var monitorOn by remember { mutableStateOf(prefs.monitorOn) }
    var day by remember { mutableStateOf(prefs.cycleDay.toString()) }
    var price by remember { mutableStateOf(prefs.pricePerGb.takeIf { it > 0 }?.toString() ?: "") }

    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Pengaturan", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Notifikasi & kecepatan di status bar", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Notifikasi menetap, diperbarui tiap detik",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = monitorOn, onCheckedChange = { monitorOn = it; onMonitorChange(it) })
            }
            OutlinedTextField(
                value = day,
                onValueChange = { v ->
                    day = v.filter(Char::isDigit).take(2)
                    day.toIntOrNull()?.takeIf { it in 1..31 }?.let { prefs.cycleDay = it }
                },
                label = { Text("Tanggal mulai siklus kuota (1–31)") },
                supportingText = { Text("\"Bulan ini\" dihitung sejak tanggal ini, sesuai tanggal reset paket kamu") },
                isError = day.toIntOrNull()?.let { it !in 1..31 } ?: true,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = price,
                onValueChange = { v ->
                    price = v.filter(Char::isDigit).take(9)
                    prefs.pricePerGb = price.toLongOrNull() ?: 0L
                },
                label = { Text("Harga per GB (Rp) — opsional") },
                supportingText = { Text("Isi untuk menampilkan estimasi biaya seluler. Kosongkan untuk mematikan.") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            if (!batteryFree) {
                OutlinedButton(onClick = onOpenBattery, modifier = Modifier.fillMaxWidth()) {
                    Text("Matikan optimasi baterai (agar tidak dihentikan sistem)")
                }
            }
        }
    }
}
