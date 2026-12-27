package com.amier.monitor

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.CardColors
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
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

/** true saat tema gelap pekat (AMOLED) aktif; kartu & strip lalu diberi garis tepi tipis. */
val LocalAmoled = staticCompositionLocalOf { false }

private val AmoledLine = Color(0xFF262626)

/**
 * Tema gelap pekat (G1): semua permukaan hitam murni #000 agar piksel AMOLED mati & hemat baterai.
 * Kedalaman dibuat dengan garis tepi tipis, bukan bayangan (bayangan tak terlihat di hitam).
 * Teks abu sangat terang (bukan putih murni) supaya tidak "meluber" di atas hitam.
 */
private val AmoledScheme = darkColorScheme(
    primary = Color(0xFF5EEAD4),
    onPrimary = Color(0xFF00201C),
    primaryContainer = Color(0xFF0F3D38),
    onPrimaryContainer = Color(0xFFCCFBF1),
    secondary = Color(0xFF9AD1C8),
    onSecondary = Color(0xFF00201C),
    secondaryContainer = Color(0xFF16302C),
    onSecondaryContainer = Color(0xFFCCFBF1),
    tertiary = Color(0xFFB4A9F5),
    onTertiary = Color(0xFF1E1650),
    background = Color.Black,
    onBackground = Color(0xFFE6E6E6),
    surface = Color.Black,
    onSurface = Color(0xFFE6E6E6),
    surfaceVariant = Color(0xFF1A1A1A),
    onSurfaceVariant = Color(0xFF9AA3A1),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color.Black,
    surfaceContainer = Color.Black,
    surfaceContainerHigh = Color(0xFF121212),
    surfaceContainerHighest = Color.Black,
    surfaceBright = Color(0xFF1A1A1A),
    surfaceDim = Color.Black,
    outline = Color(0xFF3A3A3A),
    outlineVariant = AmoledLine,
    error = Color(0xFFFF8A80),
    errorContainer = Color(0xFF3B1212),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE6E6E6),
    inverseOnSurface = Color.Black,
)

@Composable
fun AppTheme(dark: Boolean, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scheme = when {
        dark -> AmoledScheme
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(ctx)
        else -> lightColorScheme(primary = Color(0xFF0F766E), tertiary = Color(0xFF5B4FC4))
    }
    CompositionLocalProvider(LocalAmoled provides dark) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/** Garis tepi kartu di tema gelap pekat; null di tema terang. */
@Composable
fun amoledBorder(): BorderStroke? = if (LocalAmoled.current) BorderStroke(1.dp, AmoledLine) else null

/** Card yang otomatis bergaris tepi di tema gelap pekat. */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    colors: CardColors = CardDefaults.cardColors(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(modifier = modifier, colors = colors, border = amoledBorder(), content = content)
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
    val latestOnSelect = androidx.compose.runtime.rememberUpdatedState(onSelect)
    val tap = if (onSelect != null && days.isNotEmpty()) {
        Modifier.pointerInput(days) {
            detectTapGestures { p ->
                latestOnSelect.value?.invoke((p.x / (size.width.toFloat() / days.size)).toInt().coerceIn(0, days.lastIndex))
            }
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
fun BackBar(title: String, onBack: (() -> Unit)?) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                }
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
    onShare: (() -> Unit)? = null,
    insets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
) {
    Scaffold(
        contentWindowInsets = insets,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    if (onShare != null && snap != null) {
                        IconButton(onClick = onShare) {
                            Icon(Icons.Filled.Share, contentDescription = "Bagikan ringkasan")
                        }
                    }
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
    AppCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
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
    AppCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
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
        color = if (LocalAmoled.current) Color.Black else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = amoledBorder(),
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
    AppCard(Modifier.fillMaxWidth()) {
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
    AppCard(Modifier.fillMaxWidth().clickable(onClick = onOpenHistory)) {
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

/** Nilai setelan yang ditampilkan di layar Pengaturan (dibaca ulang dari Prefs setiap kali berubah). */
data class SettingsState(
    val themeMode: String,
    val cycleDay: Int,
    val quotaGb: Float,
    val quotaAlertOn: Boolean,
    val pingOn: Boolean,
    val pingHost: String,
    val bgAlertOn: Boolean,
    val bgAlertMb: Int,
    val bgAlertIgnoreCount: Int = 0,
    val quietOn: Boolean = false,
    val quietStart: Int = 22,
    val quietEnd: Int = 6,
    val weeklyOn: Boolean,
    val floatOn: Boolean,
    val floatAllowed: Boolean,
    val floatCompact: Boolean = false,
    val floatPing: Boolean = true,
    val floatAutoHide: Boolean = false,
    val speedTestOn: Boolean,
    val publicIpOn: Boolean,
    val speedGraphOn: Boolean,
    val signalLogOn: Boolean,
    val bandOn: Boolean = true,
    val notifTopOn: Boolean = true,
    val simsOn: Boolean = true,
    val batteryFree: Boolean,
)

/** Perubahan setelan dari layar Pengaturan. */
sealed interface SettingChange {
    data class Theme(val mode: String) : SettingChange
    data class CycleDay(val day: Int) : SettingChange
    data class Quota(val gb: Float) : SettingChange
    data class QuotaAlert(val on: Boolean) : SettingChange
    data class Ping(val on: Boolean) : SettingChange
    data class PingHost(val host: String) : SettingChange
    data class BgAlert(val on: Boolean) : SettingChange
    data class BgAlertMb(val mb: Int) : SettingChange
    data class Quiet(val on: Boolean) : SettingChange
    data class QuietStart(val hour: Int) : SettingChange
    data class QuietEnd(val hour: Int) : SettingChange
    data class Weekly(val on: Boolean) : SettingChange
    data class Floating(val on: Boolean) : SettingChange
    data class FloatCompact(val on: Boolean) : SettingChange
    data class FloatPing(val on: Boolean) : SettingChange
    data class FloatAutoHide(val on: Boolean) : SettingChange
    data class SpeedTestTab(val on: Boolean) : SettingChange
    data class PublicIpOn(val on: Boolean) : SettingChange
    data class SpeedGraph(val on: Boolean) : SettingChange
    data class SignalLog(val on: Boolean) : SettingChange
    data class BandLock(val on: Boolean) : SettingChange
    data class NotifTop(val on: Boolean) : SettingChange
    data class Sims(val on: Boolean) : SettingChange
}

private fun themeLabel(mode: String) = when (mode) {
    Prefs.THEME_LIGHT -> "Terang"
    Prefs.THEME_DARK -> "Gelap"
    else -> "Ikuti sistem"
}

private fun gbText(gb: Float): String = if (gb % 1f == 0f) gb.toInt().toString() else gb.toString().replace('.', ',')

private fun hourText(hour: Int): String = String.format(ID_LOCALE, "%02d.00", hour)

private enum class SettingDialog { THEME, CYCLE, QUOTA, PING_HOST, BG_MB, QUIET_START, QUIET_END }

@Composable
fun SettingsScreen(
    state: SettingsState,
    onChange: (SettingChange) -> Unit,
    onOpenCellular: () -> Unit,
    onOpenOverlayPermission: () -> Unit,
    onOpenBattery: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenBgWhitelist: (() -> Unit)? = null,
    onExportBackup: (() -> Unit)? = null,
    onImportBackup: (() -> Unit)? = null,
    onBack: () -> Unit,
) {
    var dialog by remember { mutableStateOf<SettingDialog?>(null) }

    Scaffold(topBar = { BackBar("Pengaturan", onBack) }) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Group("Tampilan") {
                ValueRow("Mode warna", themeLabel(state.themeMode)) { dialog = SettingDialog.THEME }
            }
            Group("Kuota") {
                ValueRow("Tanggal reset paket", "Tanggal ${state.cycleDay}", "\"Bulan ini\" dihitung sejak tanggal ini") { dialog = SettingDialog.CYCLE }
                ValueRow("Kuota paket seluler", if (state.quotaGb > 0f) "${gbText(state.quotaGb)} GB" else "Belum diisi") { dialog = SettingDialog.QUOTA }
                SwitchRow("Peringatan kuota", "Saat terpakai 50%, 75%, 90%, dan 100% dari kuota paket", state.quotaAlertOn) {
                    onChange(SettingChange.QuotaAlert(it))
                }
            }
            Group("Notifikasi") {
                SwitchRow(
                    "Notifikasi selalu di atas",
                    "Notifikasi kecepatan tetap di urutan atas, tidak bertukar dengan notifikasi lain (tanpa suara)",
                    state.notifTopOn,
                ) { onChange(SettingChange.NotifTop(it)) }
                SwitchRow("Ping live", "Tampilkan ping (ms) di notifikasi & tab Jaringan", state.pingOn) { onChange(SettingChange.Ping(it)) }
                if (state.pingOn) ValueRow("Server ping", state.pingHost) { dialog = SettingDialog.PING_HOST }
                SwitchRow("Peringatan aplikasi boros", "Bila aplikasi memakai data besar saat tidak dibuka", state.bgAlertOn) {
                    onChange(SettingChange.BgAlert(it))
                }
                if (state.bgAlertOn) {
                    ValueRow("Batas aplikasi boros", "${state.bgAlertMb} MB per hari") { dialog = SettingDialog.BG_MB }
                    if (onOpenBgWhitelist != null) {
                        ValueRow(
                            "Abaikan aplikasi",
                            if (state.bgAlertIgnoreCount > 0) "${state.bgAlertIgnoreCount} aplikasi" else "Tidak ada",
                            "Aplikasi yang dipilih tidak memicu peringatan latar belakang",
                            onOpenBgWhitelist,
                        )
                    }
                }
                SwitchRow("Jam hening", "Tunda notifikasi peringatan di jam tidur", state.quietOn) {
                    onChange(SettingChange.Quiet(it))
                }
                if (state.quietOn) {
                    ValueRow("Mulai jam hening", hourText(state.quietStart)) { dialog = SettingDialog.QUIET_START }
                    ValueRow("Selesai jam hening", hourText(state.quietEnd)) { dialog = SettingDialog.QUIET_END }
                }
                SwitchRow("Ringkasan mingguan", "Setiap Minggu pukul 20.00", state.weeklyOn) { onChange(SettingChange.Weekly(it)) }
            }
            Group("Fitur") {
                if (state.floatOn && !state.floatAllowed) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenOverlayPermission)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RowText("Speed meter melayang", "Ketuk untuk memberi izin tampil di atas aplikasi lain", Modifier.weight(1f))
                        Spacer(Modifier.width(12.dp))
                        Switch(checked = true, onCheckedChange = { onChange(SettingChange.Floating(it)) })
                    }
                } else {
                    SwitchRow(
                        "Speed meter melayang",
                        "Kecepatan mengambang di atas aplikasi lain, bisa digeser",
                        state.floatOn,
                    ) {
                        onChange(SettingChange.Floating(it))
                        if (it && !state.floatAllowed) onOpenOverlayPermission()
                    }
                }
                if (state.floatOn) {
                    SwitchRow("Mode ringkas", "Ukuran teks lebih kecil (mis. 2,4M)", state.floatCompact) {
                        onChange(SettingChange.FloatCompact(it))
                    }
                    SwitchRow("Tampilkan ping", "Tambahkan ping di sebelah kecepatan", state.floatPing) {
                        onChange(SettingChange.FloatPing(it))
                    }
                    SwitchRow("Auto-hide saat idle", "Sembunyi otomatis saat kecepatan 0 KB/s", state.floatAutoHide) {
                        onChange(SettingChange.FloatAutoHide(it))
                    }
                }
                SwitchRow("Tab Tes kecepatan", "Uji unduh, unggah, dan ping", state.speedTestOn) { onChange(SettingChange.SpeedTestTab(it)) }
                SwitchRow("IP publik di tab Jaringan", "Menampilkan IP & penyedia internet", state.publicIpOn) { onChange(SettingChange.PublicIpOn(it)) }
                SwitchRow("Grafik kecepatan live", "Grafik unduh & unggah 60 detik di tab Jaringan", state.speedGraphOn) {
                    onChange(SettingChange.SpeedGraph(it))
                }
                SwitchRow("Riwayat sinyal", "Catat kekuatan sinyal tiap jam (tab Jaringan)", state.signalLogOn) { onChange(SettingChange.SignalLog(it)) }
            }
            Group("Jaringan") {
                SwitchRow("Lock band", "Band aktif, kualitas tiap band, dan petunjuk kunci band (tab Jaringan)", state.bandOn) {
                    onChange(SettingChange.BandLock(it))
                }
                SwitchRow("Sinyal SIM lain", "Kartu sinyal SIM kedua di tab Jaringan", state.simsOn) { onChange(SettingChange.Sims(it)) }
                NavRow("Kunci jaringan", "Info radio & menu jaringan seluler (pilih 4G/5G)", onOpenCellular)
            }
            Group("Lainnya") {
                if (onExportBackup != null) NavRow("Cadangkan setelan", "Simpan setelan & riwayat tes/sinyal ke file JSON", onExportBackup)
                if (onImportBackup != null) NavRow("Pulihkan setelan", "Muat ulang setelan & riwayat dari file cadangan", onImportBackup)
                if (!state.batteryFree) NavRow("Optimasi baterai", "Matikan agar pemantau tidak dihentikan sistem", onOpenBattery)
                NavRow("Tentang aplikasi", "Versi, cek update, catatan perubahan", onOpenAbout)
            }
        }
    }

    when (dialog) {
        SettingDialog.THEME -> ChoiceDialog(
            title = "Mode warna",
            options = listOf(Prefs.THEME_SYSTEM, Prefs.THEME_LIGHT, Prefs.THEME_DARK),
            selected = state.themeMode,
            label = ::themeLabel,
            onPick = { onChange(SettingChange.Theme(it)); dialog = null },
            onDismiss = { dialog = null },
        )
        SettingDialog.CYCLE -> InputDialog(
            title = "Tanggal reset paket",
            initial = state.cycleDay.toString(),
            label = "Tanggal (1–31)",
            keyboard = KeyboardType.Number,
            parse = { t -> t.toIntOrNull()?.takeIf { it in 1..31 } },
            onSave = { onChange(SettingChange.CycleDay(it)); dialog = null },
            onDismiss = { dialog = null },
        )
        SettingDialog.QUOTA -> InputDialog(
            title = "Kuota paket seluler",
            initial = if (state.quotaGb > 0f) gbText(state.quotaGb) else "",
            label = "GB (kosongkan untuk menghapus)",
            keyboard = KeyboardType.Decimal,
            parse = { t -> if (t.isBlank()) 0f else parseGb(t).takeIf { it > 0f } },
            onSave = { onChange(SettingChange.Quota(it)); dialog = null },
            onDismiss = { dialog = null },
        )
        SettingDialog.PING_HOST -> InputDialog(
            title = "Server ping",
            initial = state.pingHost,
            label = "Alamat atau alamat:port (mis. 1.1.1.1)",
            keyboard = KeyboardType.Uri,
            presets = PING_PRESETS,
            parse = { t -> t.trim().takeIf { parseHostPort(it) != null } },
            onSave = { onChange(SettingChange.PingHost(it)); dialog = null },
            onDismiss = { dialog = null },
        )
        SettingDialog.BG_MB -> InputDialog(
            title = "Batas aplikasi boros",
            initial = state.bgAlertMb.toString(),
            label = "MB per hari",
            keyboard = KeyboardType.Number,
            parse = { t -> t.toIntOrNull()?.takeIf { it > 0 } },
            onSave = { onChange(SettingChange.BgAlertMb(it)); dialog = null },
            onDismiss = { dialog = null },
        )
        SettingDialog.QUIET_START -> InputDialog(
            title = "Mulai jam hening",
            initial = state.quietStart.toString(),
            label = "Jam (0–23)",
            keyboard = KeyboardType.Number,
            parse = { t -> t.toIntOrNull()?.takeIf { it in 0..23 } },
            onSave = { onChange(SettingChange.QuietStart(it)); dialog = null },
            onDismiss = { dialog = null },
        )
        SettingDialog.QUIET_END -> InputDialog(
            title = "Selesai jam hening",
            initial = state.quietEnd.toString(),
            label = "Jam (0–23)",
            keyboard = KeyboardType.Number,
            parse = { t -> t.toIntOrNull()?.takeIf { it in 0..23 } },
            onSave = { onChange(SettingChange.QuietEnd(it)); dialog = null },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp),
    )
    AppCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(vertical = 4.dp)) { content() } }
}

@Composable
private fun RowText(title: String, subtitle: String?, modifier: Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowText(title, subtitle, Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ValueRow(title: String, value: String, subtitle: String? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowText(title, subtitle, Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun NavRow(title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowText(title, subtitle, Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { o ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = o == selected, onClick = { onPick(o) }, role = Role.RadioButton)
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = o == selected, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(label(o), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } },
    )
}

@Composable
private fun <T> InputDialog(
    title: String,
    initial: String,
    label: String,
    keyboard: KeyboardType,
    parse: (String) -> T?,
    onSave: (T) -> Unit,
    onDismiss: () -> Unit,
    presets: List<String> = emptyList(),
) {
    var text by remember { mutableStateOf(initial) }
    val value = parse(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (presets.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        presets.forEach { preset ->
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (text.trim() == preset) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.clickable { text = preset },
                            ) {
                                Text(
                                    preset,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (text.trim() == preset) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(40) },
                    label = { Text(label) },
                    isError = value == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboard),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { value?.let(onSave) }, enabled = value != null) { Text("Simpan") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

/** Layar pilih aplikasi yang diabaikan dari peringatan pemakaian latar belakang. */
@Composable
fun WhitelistScreen(
    apps: List<Pair<String, String>>,
    ignored: Set<String>,
    onToggle: (String, Boolean) -> Unit,
    onBack: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(apps, query) {
        val q = query.trim()
        apps.filter { q.isEmpty() || it.second.contains(q, ignoreCase = true) || it.first.contains(q, ignoreCase = true) }
    }
    Scaffold(topBar = { BackBar("Abaikan aplikasi", onBack) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Centang aplikasi yang boleh memakai data besar di latar belakang tanpa memicu peringatan.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Cari aplikasi…") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            if (shown.isEmpty()) {
                Text(
                    "Tidak ada aplikasi ditemukan.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                val border = amoledBorder()
                androidx.compose.foundation.lazy.LazyColumn(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (LocalAmoled.current) Color.Black else MaterialTheme.colorScheme.surfaceContainerHighest)
                        .then(if (border != null) Modifier.border(border, RoundedCornerShape(12.dp)) else Modifier),
                ) {
                    items(count = shown.size, key = { shown[it].first }) { i ->
                        val (pkg, label) = shown[i]
                        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        val checked = pkg in ignored
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onToggle(pkg, !checked) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.Checkbox(
                                checked = checked,
                                onCheckedChange = { onToggle(pkg, it) },
                            )
                            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                                Text(label, style = MaterialTheme.typography.bodyLarge)
                                Text(pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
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

            AppCard(Modifier.fillMaxWidth()) {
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

            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Catatan perubahan", style = MaterialTheme.typography.titleMedium)
                    CHANGELOG.take(1).forEach { (version, items) ->
                        Text(version, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                        items.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp)) }
                    }
                }
            }
        }
    }
}
