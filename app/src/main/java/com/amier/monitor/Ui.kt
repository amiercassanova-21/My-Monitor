package com.amier.monitor

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun AppTheme(dark: Boolean, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme(primary = Color(0xFF5EEAD4), tertiary = Color(0xFFB4A9F5))
        else -> lightColorScheme(primary = Color(0xFF0F766E), tertiary = Color(0xFF5B4FC4))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

// Angka tabular supaya digit tidak "melompat" saat berubah tiap detik.
private val Tnum = TextStyle(fontFeatureSettings = "tnum")

private fun sinceLabel(snap: Snapshot?): String {
    val from = snap?.cycleFrom ?: return "Bulan ini"
    return "Bulan ini (sejak ${from.format(DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("id-ID")))})"
}

private fun bytesOrDash(v: Long?) = v?.let(::formatBytes) ?: "—"

// ───────────────────────────── Beranda ─────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    speed: Speed,
    snap: Snapshot?,
    hasAccess: Boolean,
    layout: String,
    onOpenUsageAccess: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "Pengaturan")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!hasAccess) AccessCard(onOpenUsageAccess)
            when (layout) {
                Prefs.LAYOUT_TABS -> TabsLayout(speed, snap)
                Prefs.LAYOUT_RING -> RingLayout(speed, snap)
                else -> ColumnsLayout(speed, snap)
            }
            Credit()
        }
    }
}

@Composable
private fun Credit() {
    Text(
        "By: Amier Cassanova",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
    )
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
private fun Dot(color: Color) {
    Box(Modifier.size(10.dp).background(color, CircleShape))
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
private fun InfoRow(label: String, value: String, dot: Color? = null) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (dot != null) { Dot(dot); Spacer(Modifier.width(8.dp)) }
            Text(label, style = MaterialTheme.typography.bodyLarge)
        }
        Text(value, style = MaterialTheme.typography.bodyLarge.merge(Tnum), fontWeight = FontWeight.Medium)
    }
}

// B · Dua kolom (bawaan): seluler & WiFi berdampingan, hari ini & bulan ini sekaligus.
@Composable
private fun ColumnsLayout(speed: Speed, snap: Snapshot?) {
    SpeedCard(speed)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        NetTile("Seluler", MaterialTheme.colorScheme.primary, snap?.today?.mobile, snap?.cycle?.mobile, Modifier.weight(1f))
        NetTile("WiFi", MaterialTheme.colorScheme.tertiary, snap?.today?.wifi, snap?.cycle?.wifi, Modifier.weight(1f))
    }
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Total", style = MaterialTheme.typography.titleMedium)
            InfoRow("Hari ini", bytesOrDash(snap?.today?.total))
            InfoRow(sinceLabel(snap), bytesOrDash(snap?.cycle?.total))
        }
    }
}

@Composable
private fun NetTile(label: String, color: Color, today: Long?, month: Long?, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(color)
                Spacer(Modifier.width(8.dp))
                Text(label, style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(12.dp))
            Text(bytesOrDash(today), style = MaterialTheme.typography.headlineSmall.merge(Tnum), fontWeight = FontWeight.SemiBold, color = color)
            Text("hari ini", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Text(bytesOrDash(month), style = MaterialTheme.typography.titleMedium.merge(Tnum), fontWeight = FontWeight.Medium)
            Text("bulan ini", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// A · Ringkas dengan tab: satu angka besar, pindah Hari ini / Bulan ini.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabsLayout(speed: Speed, snap: Snapshot?) {
    var month by rememberSaveable { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SpeedChip("↓ ${formatSpeed(speed.down)}")
        SpeedChip("↑ ${formatSpeed(speed.up)}")
    }
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = !month,
            onClick = { month = false },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
        ) { Text("Hari ini") }
        SegmentedButton(
            selected = month,
            onClick = { month = true },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
        ) { Text("Bulan ini") }
    }
    val u = if (month) snap?.cycle else snap?.today
    val mobileColor = MaterialTheme.colorScheme.primary
    val wifiColor = MaterialTheme.colorScheme.tertiary
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                if (month) sinceLabel(snap) else "Hari ini",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(bytesOrDash(u?.total), style = MaterialTheme.typography.displaySmall.merge(Tnum), fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            SplitBar(u, mobileColor, wifiColor)
            InfoRow("Seluler", bytesOrDash(u?.mobile), mobileColor)
            InfoRow("WiFi", bytesOrDash(u?.wifi), wifiColor)
        }
    }
}

@Composable
private fun SpeedChip(text: String) {
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge.merge(Tnum),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun SplitBar(u: Usage?, mobileColor: Color, wifiColor: Color) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (u != null && u.total > 0) {
            val m = u.mobile.toFloat() / u.total
            if (m > 0f) Box(Modifier.weight(m).fillMaxHeight().background(mobileColor))
            if (m < 1f) Box(Modifier.weight(1f - m).fillMaxHeight().background(wifiColor))
        }
    }
}

// C · Cincin: proporsi seluler & WiFi hari ini dalam lingkaran.
@Composable
private fun RingLayout(speed: Speed, snap: Snapshot?) {
    val mobileColor = MaterialTheme.colorScheme.primary
    val wifiColor = MaterialTheme.colorScheme.tertiary
    val track = MaterialTheme.colorScheme.surfaceVariant
    val u = snap?.today
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(190.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val w = 16.dp.toPx()
                    val tl = Offset(w / 2, w / 2)
                    val arc = Size(size.width - w, size.height - w)
                    if (u == null || u.total == 0L) {
                        drawArc(color = track, startAngle = 0f, sweepAngle = 360f, useCenter = false, topLeft = tl, size = arc, style = Stroke(w))
                    } else {
                        val sweep = 360f * u.mobile.toFloat() / u.total
                        drawArc(color = wifiColor, startAngle = -90f + sweep, sweepAngle = 360f - sweep, useCenter = false, topLeft = tl, size = arc, style = Stroke(w))
                        drawArc(color = mobileColor, startAngle = -90f, sweepAngle = sweep, useCenter = false, topLeft = tl, size = arc, style = Stroke(w))
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(bytesOrDash(u?.total), style = MaterialTheme.typography.headlineMedium.merge(Tnum), fontWeight = FontWeight.SemiBold)
                    Text("hari ini", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(8.dp))
            InfoRow("Seluler", bytesOrDash(u?.mobile), mobileColor)
            InfoRow("WiFi", bytesOrDash(u?.wifi), wifiColor)
            HorizontalDivider(Modifier.padding(top = 12.dp))
            InfoRow(sinceLabel(snap), bytesOrDash(snap?.cycle?.total))
        }
    }
    SpeedCard(speed)
}

// ───────────────────────────── Pengaturan ─────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    prefs: Prefs,
    layout: String,
    themeMode: String,
    batteryFree: Boolean,
    onLayout: (String) -> Unit,
    onTheme: (String) -> Unit,
    onMonitorChange: (Boolean) -> Unit,
    onOpenBattery: () -> Unit,
    onBack: () -> Unit,
) {
    var monitorOn by remember { mutableStateOf(prefs.monitorOn) }
    var day by remember { mutableStateOf(prefs.cycleDay.toString()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Pengaturan") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle("Tema")
            Card {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    SubTitle("Tata letak beranda")
                    RadioRow("Dua kolom", "Seluler & WiFi berdampingan", layout == Prefs.LAYOUT_COLUMNS) { onLayout(Prefs.LAYOUT_COLUMNS) }
                    RadioRow("Ringkas dengan tab", "Satu angka besar, pindah Hari ini / Bulan ini", layout == Prefs.LAYOUT_TABS) { onLayout(Prefs.LAYOUT_TABS) }
                    RadioRow("Cincin", "Proporsi seluler & WiFi dalam lingkaran", layout == Prefs.LAYOUT_RING) { onLayout(Prefs.LAYOUT_RING) }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    SubTitle("Mode warna")
                    RadioRow("Ikuti sistem", null, themeMode == Prefs.THEME_SYSTEM) { onTheme(Prefs.THEME_SYSTEM) }
                    RadioRow("Terang", null, themeMode == Prefs.THEME_LIGHT) { onTheme(Prefs.THEME_LIGHT) }
                    RadioRow("Gelap", null, themeMode == Prefs.THEME_DARK) { onTheme(Prefs.THEME_DARK) }
                }
            }

            SectionTitle("Pemantauan")
            Card {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                    if (!batteryFree) {
                        OutlinedButton(onClick = onOpenBattery, modifier = Modifier.fillMaxWidth()) {
                            Text("Matikan optimasi baterai (agar tidak dihentikan sistem)")
                        }
                    }
                }
            }
            Credit()
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
    )
}

@Composable
private fun SubTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
private fun RadioRow(title: String, subtitle: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
