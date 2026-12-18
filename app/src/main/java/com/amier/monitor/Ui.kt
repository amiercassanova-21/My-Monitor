package com.amier.monitor

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.time.format.TextStyle as DateTextStyle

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

// ───────────────────────────── Bagian bersama ─────────────────────────────

val ID_LOCALE: Locale = Locale.forLanguageTag("id-ID")

// Angka tabular supaya digit tidak "melompat" saat berubah tiap detik.
val Tnum = TextStyle(fontFeatureSettings = "tnum")

fun dayMonth(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("d MMM", ID_LOCALE))

/** "Jum, 18 Des" */
fun dayLabel(d: LocalDate): String = "${d.dayOfWeek.getDisplayName(DateTextStyle.SHORT, ID_LOCALE)}, ${dayMonth(d)}"

fun bytesOrDash(v: Long?) = v?.let(::formatBytes) ?: "—"

/** "Versi 1.2.0" dari judul rilis (tanpa nomor build); "Versi terbaru" bila judul tidak memuat versi. */
fun versionLabel(r: Release): String = versionOf(r.title)?.let { "Versi $it" } ?: "Versi terbaru"

@Composable
fun mobileColor() = MaterialTheme.colorScheme.primary

@Composable
fun wifiColor() = MaterialTheme.colorScheme.tertiary

@Composable
fun Dot(color: Color) {
    Box(Modifier.size(10.dp).background(color, CircleShape))
}

@Composable
fun Credit(modifier: Modifier = Modifier) {
    Text(
        "By: Amier Cassanova",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(vertical = 12.dp),
    )
}

@Composable
fun SplitBar(u: Usage?, height: Int = 10) {
    val m = mobileColor()
    val w = wifiColor()
    Row(
        Modifier
            .fillMaxWidth()
            .height(height.dp)
            .clip(RoundedCornerShape((height / 2).dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (u != null && u.total > 0) {
            val f = u.mobile.toFloat() / u.total
            if (f > 0f) Box(Modifier.weight(f).fillMaxHeight().background(m))
            if (f < 1f) Box(Modifier.weight(1f - f).fillMaxHeight().background(w))
        }
    }
}

@Composable
fun Legend(label: String, color: Color, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Dot(color)
        Spacer(Modifier.width(8.dp))
        Text("$label ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium.merge(Tnum), fontWeight = FontWeight.Medium)
    }
}

/**
 * Grafik batang bertumpuk per hari: seluler di bawah, WiFi di atas.
 * Bila [onSelect] diisi, batang bisa diketuk; batang lain meredup saat ada yang dipilih.
 */
@Composable
fun StackedBars(
    days: List<DayUsage>,
    modifier: Modifier = Modifier,
    selected: Int? = null,
    onSelect: ((Int) -> Unit)? = null,
) {
    val m = mobileColor()
    val w = wifiColor()
    val empty = MaterialTheme.colorScheme.surfaceVariant
    val max = (days.maxOfOrNull { it.usage.total } ?: 0L).coerceAtLeast(1L).toFloat()
    val tap = if (onSelect != null && days.isNotEmpty()) {
        Modifier.pointerInput(days) {
            detectTapGestures { p -> onSelect((p.x / (size.width.toFloat() / days.size)).toInt().coerceIn(0, days.lastIndex)) }
        }
    } else Modifier
    Canvas(modifier.then(tap)) {
        if (days.isEmpty()) return@Canvas
        val slot = size.width / days.size
        val gap = (slot * 0.25f).coerceAtMost(8.dp.toPx())
        val bw = slot - gap
        val r = CornerRadius((bw / 2).coerceAtMost(3.dp.toPx()))
        days.forEachIndexed { i, d ->
            val x = i * slot + gap / 2
            val alpha = if (selected == null || selected == i) 1f else 0.35f
            val hw = d.usage.wifi / max * size.height
            val hm = d.usage.mobile / max * size.height
            if (d.usage.total == 0L) {
                drawRoundRect(empty, Offset(x, size.height - 2.dp.toPx()), Size(bw, 2.dp.toPx()), r, alpha = alpha)
            } else {
                drawRoundRect(w, Offset(x, size.height - hm - hw), Size(bw, hw + hm), r, alpha = alpha)
                if (hm > 0f) drawRect(m, Offset(x, size.height - hm), Size(bw, hm), alpha = alpha)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackBar(title: String, onBack: () -> Unit) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
            }
        },
    )
}

// ───────────────────────────── Beranda (H2) ─────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    speed: Speed,
    snap: Snapshot?,
    week: List<DayUsage>,
    hasAccess: Boolean,
    quotaGb: Float,
    update: Release?,
    onOpenUsageAccess: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    onUpdate: (Release) -> Unit,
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
        Column(Modifier.fillMaxSize().padding(pad)) {
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (update != null) UpdateCard(update, onUpdate)
                if (!hasAccess) AccessCard(onOpenUsageAccess)
                SpeedStrip(speed)
                TodayCard(snap, quotaGb)
                WeekCard(week, onOpenHistory)
            }
            // Kredit menempel di bagian paling bawah layar.
            Credit()
        }
    }
}

@Composable
private fun UpdateCard(r: Release, onUpdate: (Release) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Versi baru tersedia", style = MaterialTheme.typography.titleMedium)
                Text(versionLabel(r), style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = { onUpdate(r) }) { Text("Unduh") }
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
private fun SpeedStrip(speed: Speed) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("↓ ${formatSpeed(speed.down)}", style = MaterialTheme.typography.titleMedium.merge(Tnum), fontWeight = FontWeight.SemiBold)
            Text(
                "↑ ${formatSpeed(speed.up)}",
                style = MaterialTheme.typography.titleMedium.merge(Tnum),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TodayCard(snap: Snapshot?, quotaGb: Float) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Text("Hari ini", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                bytesOrDash(snap?.today?.total),
                style = MaterialTheme.typography.displayMedium.merge(Tnum),
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(12.dp))
            SplitBar(snap?.today)
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Legend("Seluler", mobileColor(), bytesOrDash(snap?.today?.mobile))
                Legend("WiFi", wifiColor(), bytesOrDash(snap?.today?.wifi))
            }
            HorizontalDivider(Modifier.padding(vertical = 16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    snap?.let { "Bulan ini (sejak ${dayMonth(it.cycleFrom)})" } ?: "Bulan ini",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(bytesOrDash(snap?.cycle?.total), style = MaterialTheme.typography.titleMedium.merge(Tnum), fontWeight = FontWeight.SemiBold)
            }
            Text(
                "Seluler ${bytesOrDash(snap?.cycle?.mobile)} · WiFi ${bytesOrDash(snap?.cycle?.wifi)}",
                style = MaterialTheme.typography.bodySmall.merge(Tnum),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val quota = quotaBytesOf(quotaGb)
            if (quota > 0 && snap != null) {
                val p = (snap.cycle.mobile.toFloat() / quota).coerceIn(0f, 1f)
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(
                    progress = { p },
                    color = if (p >= 0.9f) MaterialTheme.colorScheme.error else mobileColor(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Kuota paket: ${formatBytes(snap.cycle.mobile)} dari ${formatBytes(quota)} (${snap.cycle.mobile * 100 / quota}%)",
                    style = MaterialTheme.typography.bodySmall.merge(Tnum),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun WeekCard(week: List<DayUsage>, onOpenHistory: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onOpenHistory)) {
        Column(Modifier.padding(20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("7 hari terakhir", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("Riwayat", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(12.dp))
            StackedBars(week, Modifier.fillMaxWidth().height(72.dp))
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                week.forEach { d ->
                    Text(
                        d.date.dayOfWeek.getDisplayName(DateTextStyle.SHORT, ID_LOCALE),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

// ───────────────────────────── Pengaturan ─────────────────────────────

@Composable
fun SettingsScreen(
    prefs: Prefs,
    themeMode: String,
    batteryFree: Boolean,
    onTheme: (String) -> Unit,
    onMonitorChange: (Boolean) -> Unit,
    onQuotaChange: (Float) -> Unit,
    onOpenBattery: () -> Unit,
    onOpenAbout: () -> Unit,
    onBack: () -> Unit,
) {
    var monitorOn by remember { mutableStateOf(prefs.monitorOn) }
    var day by remember { mutableStateOf(prefs.cycleDay.toString()) }
    var quota by remember {
        mutableStateOf(prefs.quotaGb.takeIf { it > 0f }?.let { if (it % 1f == 0f) it.toInt().toString() else it.toString().replace('.', ',') } ?: "")
    }

    Scaffold(topBar = { BackBar("Pengaturan", onBack) }) { pad ->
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
                    SubTitle("Mode warna")
                    RadioRow("Ikuti sistem", themeMode == Prefs.THEME_SYSTEM) { onTheme(Prefs.THEME_SYSTEM) }
                    RadioRow("Terang", themeMode == Prefs.THEME_LIGHT) { onTheme(Prefs.THEME_LIGHT) }
                    RadioRow("Gelap", themeMode == Prefs.THEME_DARK) { onTheme(Prefs.THEME_DARK) }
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
                    OutlinedTextField(
                        value = quota,
                        onValueChange = { v ->
                            quota = v.filter { it.isDigit() || it == ',' || it == '.' }.take(7)
                            onQuotaChange(parseGb(quota))
                        },
                        label = { Text("Kuota paket seluler (GB)") },
                        supportingText = { Text("Opsional. Peringatan saat terpakai 50%, 75%, 90%, dan 100%. Kosongkan untuk mematikan.") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!batteryFree) {
                        OutlinedButton(onClick = onOpenBattery, modifier = Modifier.fillMaxWidth()) {
                            Text("Matikan optimasi baterai (agar tidak dihentikan sistem)")
                        }
                    }
                }
            }

            SectionTitle("Lainnya")
            Card(Modifier.fillMaxWidth().clickable(onClick = onOpenAbout)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Tentang aplikasi", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Versi, cek update, catatan perubahan",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                }
            }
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
private fun RadioRow(title: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge)
    }
}

// ───────────────────────────── Tentang ─────────────────────────────

/** Status cek update di halaman Tentang. */
sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data object Latest : UpdateStatus
    data object Failed : UpdateStatus
    data class Available(val release: Release) : UpdateStatus
}

@Composable
fun AboutScreen(
    status: UpdateStatus,
    onCheck: () -> Unit,
    onUpdate: (Release) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(topBar = { BackBar("Tentang", onBack) }) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(88.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xFF0F766E)),
                contentAlignment = Alignment.Center,
            ) {
                Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(88.dp))
            }
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
            Text(
                "Versi ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("By: Amier Cassanova", style = MaterialTheme.typography.titleSmall)

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Pembaruan", style = MaterialTheme.typography.titleMedium)
                    Text(
                        when (status) {
                            UpdateStatus.Idle -> "Ketuk tombol untuk memeriksa versi terbaru."
                            UpdateStatus.Checking -> "Memeriksa…"
                            UpdateStatus.Latest -> "Kamu sudah memakai versi terbaru."
                            UpdateStatus.Failed -> "Tidak bisa memeriksa. Cek koneksi internet lalu coba lagi."
                            is UpdateStatus.Available -> "${versionLabel(status.release)} sudah tersedia."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (status is UpdateStatus.Available) {
                        Button(onClick = { onUpdate(status.release) }, modifier = Modifier.fillMaxWidth()) { Text("Unduh versi baru") }
                    } else {
                        Button(onClick = onCheck, enabled = status != UpdateStatus.Checking, modifier = Modifier.fillMaxWidth()) {
                            Text("Cek update")
                        }
                    }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Catatan perubahan", style = MaterialTheme.typography.titleMedium)
                    CHANGELOG.forEach { (version, items) ->
                        Text(version, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                        items.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp)) }
                    }
                }
            }
        }
    }
}
