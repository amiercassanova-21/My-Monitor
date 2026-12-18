package com.amier.monitor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/**
 * Riwayat (desain 1): grafik batang bertumpuk seluler/WiFi per hari + daftar per tanggal atau per aplikasi.
 * Pemuat data diberikan dari luar supaya layar ini bisa dites tanpa izin Akses penggunaan.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    cycleDay: Int,
    loadDays: suspend (LocalDate, LocalDate) -> List<DayUsage>,
    loadApps: suspend (LocalDate, LocalDate) -> List<AppUsage>,
    appIcon: (String) -> ImageBitmap?,
    onBack: (() -> Unit)?,
    today: LocalDate = LocalDate.now(),
    insets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
) {
    var range by rememberSaveable { mutableStateOf(Range.CYCLE) }
    var byApp by rememberSaveable { mutableStateOf(false) }
    var days by remember { mutableStateOf<List<DayUsage>>(emptyList()) }
    var apps by remember { mutableStateOf<List<AppUsage>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(range) {
        loading = true
        selected = null
        val (from, to) = rangeDates(range, today, cycleDay)
        days = loadDays(from, to)
        apps = loadApps(from, to)
        loading = false
    }

    Scaffold(contentWindowInsets = insets, topBar = { BackBar("Riwayat", onBack) }) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Range.entries.forEach { r ->
                        FilterChip(selected = range == r, onClick = { range = r }, label = { Text(r.label) })
                    }
                }
            }
            item { SummaryCard(days, selected) { selected = if (selected == it) null else it } }
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !byApp,
                        onClick = { byApp = false },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    ) { Text("Per tanggal") }
                    SegmentedButton(
                        selected = byApp,
                        onClick = { byApp = true },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    ) { Text("Per aplikasi") }
                }
            }
            when {
                loading -> item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                !byApp -> items(days.reversed(), key = { it.date.toString() }) { d -> DayRow(d, d.date == today) }
                apps.isEmpty() -> item {
                    Text(
                        "Belum ada data pemakaian aplikasi di rentang ini.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
                else -> {
                    val max = apps.first().usage.total.coerceAtLeast(1L)
                    items(apps, key = { it.uid }) { a -> AppRow(a, max, appIcon) }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun SummaryCard(days: List<DayUsage>, selected: Int?, onSelect: (Int) -> Unit) {
    val mobile = days.sumOf { it.usage.mobile }
    val wifi = days.sumOf { it.usage.wifi }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            val sel = selected?.let { days.getOrNull(it) }
            Text(
                when {
                    sel != null -> dayLabel(sel.date)
                    days.isNotEmpty() -> "${dayMonth(days.first().date)} – ${dayMonth(days.last().date)}"
                    else -> "—"
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                formatBytes(sel?.usage?.total ?: (mobile + wifi)),
                style = MaterialTheme.typography.displaySmall.merge(Tnum),
                fontWeight = FontWeight.SemiBold,
            )
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Legend("Seluler", mobileColor(), formatBytes(sel?.usage?.mobile ?: mobile))
                Legend("WiFi", wifiColor(), formatBytes(sel?.usage?.wifi ?: wifi))
            }
            Spacer(Modifier.height(16.dp))
            StackedBars(days, Modifier.fillMaxWidth().height(160.dp), selected, onSelect)
            if (days.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(dayMonth(days.first().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Ketuk batang untuk rincian", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(dayMonth(days.last().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun DayRow(d: DayUsage, isToday: Boolean) {
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (isToday) "Hari ini" else dayLabel(d.date), style = MaterialTheme.typography.bodyLarge)
                if (isToday) Text(dayLabel(d.date), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(formatBytes(d.usage.total), style = MaterialTheme.typography.bodyLarge.merge(Tnum), fontWeight = FontWeight.SemiBold)
                Text(
                    "${formatBytes(d.usage.mobile)} · ${formatBytes(d.usage.wifi)}",
                    style = MaterialTheme.typography.bodySmall.merge(Tnum),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SplitBar(d.usage, height = 4)
        Spacer(Modifier.height(6.dp))
        HorizontalDivider()
    }
}

@Composable
private fun AppRow(a: AppUsage, max: Long, appIcon: (String) -> ImageBitmap?) {
    val icon = remember(a.pkg) { a.pkg?.let(appIcon) }
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Image(icon, contentDescription = null, modifier = Modifier.size(36.dp))
            } else {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) { Text(a.name.take(1).uppercase(), style = MaterialTheme.typography.titleSmall) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(a.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "Seluler ${formatBytes(a.usage.mobile)} · WiFi ${formatBytes(a.usage.wifi)}",
                    style = MaterialTheme.typography.bodySmall.merge(Tnum),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(formatBytes(a.usage.total), style = MaterialTheme.typography.bodyLarge.merge(Tnum), fontWeight = FontWeight.SemiBold)
        }
        // Panjang bilah = porsi dibanding aplikasi terboros.
        Box(Modifier.fillMaxWidth(a.usage.total.toFloat() / max)) { SplitBar(a.usage, height = 4) }
        Spacer(Modifier.height(6.dp))
        HorizontalDivider()
    }
}
