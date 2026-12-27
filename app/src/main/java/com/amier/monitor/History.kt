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

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.OutlinedTextField

/** Filter daftar pemakaian per aplikasi. */
enum class AppFilter(val label: String) {
    ALL("Semua"),
    MOBILE("Seluler"),
    WIFI("WiFi"),
    BG("Latar belakang"),
}

/** Saring & urutkan daftar aplikasi berdasarkan pencarian dan filter jenis trafik. */
fun filterApps(apps: List<AppUsage>, query: String, filter: AppFilter): List<AppUsage> {
    val q = query.trim()
    return apps
        .filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) || (it.pkg?.contains(q, ignoreCase = true) == true) }
        .filter {
            when (filter) {
                AppFilter.ALL -> true
                AppFilter.MOBILE -> it.usage.mobile > 0L
                AppFilter.WIFI -> it.usage.wifi > 0L
                AppFilter.BG -> it.bg > 0L
            }
        }
        .sortedByDescending {
            when (filter) {
                AppFilter.ALL -> it.usage.total
                AppFilter.MOBILE -> it.usage.mobile
                AppFilter.WIFI -> it.usage.wifi
                AppFilter.BG -> it.bg
            }
        }
}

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
    loadAppDays: (suspend (Int, LocalDate, LocalDate) -> List<DayUsage>)? = null,
    insets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
) {
    var range by rememberSaveable { mutableStateOf(Range.CYCLE) }
    var byApp by rememberSaveable { mutableStateOf(false) }
    var appFilter by rememberSaveable { mutableStateOf(AppFilter.ALL) }
    var appQuery by rememberSaveable { mutableStateOf("") }
    var selectedDateIso by rememberSaveable { mutableStateOf<String?>(null) }
    var days by remember { mutableStateOf<List<DayUsage>>(emptyList()) }
    var rangeApps by remember { mutableStateOf<List<AppUsage>>(emptyList()) }
    var dayAppsCache by remember { mutableStateOf<Map<LocalDate, List<AppUsage>>>(emptyMap()) }
    var loadingDays by remember { mutableStateOf(true) }
    var loadingRangeApps by remember { mutableStateOf(true) }
    var loadingDayApps by remember { mutableStateOf(false) }
    var detailApp by remember { mutableStateOf<AppUsage?>(null) }

    LaunchedEffect(range, cycleDay, today) {
        loadingDays = true
        loadingRangeApps = true
        selectedDateIso = null
        dayAppsCache = emptyMap()
        val (from, to) = rangeDates(range, today, cycleDay)
        val loadedDays = loadDays(from, to)
        days = loadedDays
        loadingDays = false
        rangeApps = loadApps(from, to)
        loadingRangeApps = false
    }

    val selected = selectedDateIso?.let { iso ->
        days.indexOfFirst { it.date.toString() == iso }.takeIf { it >= 0 }
    }
    val selectedDay = selected?.let { days.getOrNull(it) }

    // Muat pemakaian aplikasi khusus untuk tanggal yang diketuk (cache supaya pindah tanggal cepat).
    LaunchedEffect(selectedDay?.date, range, cycleDay, today) {
        val d = selectedDay?.date ?: run {
            loadingDayApps = false
            return@LaunchedEffect
        }
        if (d !in dayAppsCache) {
            loadingDayApps = true
            try {
                val loaded = loadApps(d, d)
                dayAppsCache = dayAppsCache + (d to loaded)
            } finally {
                loadingDayApps = false
            }
        }
    }

    val activeApps = if (selectedDay != null) dayAppsCache[selectedDay.date].orEmpty() else rangeApps
    val isAppLoading = loadingDays || if (selectedDay != null) {
        loadingDayApps && selectedDay.date !in dayAppsCache
    } else {
        loadingRangeApps
    }
    val filteredApps = remember(activeApps, appQuery, appFilter) { filterApps(activeApps, appQuery, appFilter) }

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
            item {
                SummaryCard(days, selected) { idx ->
                    val tapped = days.getOrNull(idx)?.date?.toString()
                    selectedDateIso = if (selectedDateIso == tapped) null else tapped
                }
            }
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
            if (byApp && !loadingDays) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (selectedDay != null) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Menampilkan: ${dayLabel(selectedDay.date)}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    "Lihat semua",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { selectedDateIso = null }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        } else if (days.isNotEmpty()) {
                            Text(
                                "Menampilkan: ${dayMonth(days.first().date)} – ${dayMonth(days.last().date)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedTextField(
                            value = appQuery,
                            onValueChange = { appQuery = it },
                            placeholder = { Text("Cari aplikasi…") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AppFilter.entries.forEach { f ->
                                FilterChip(
                                    selected = appFilter == f,
                                    onClick = { appFilter = f },
                                    label = { Text(f.label) },
                                )
                            }
                        }
                    }
                }
            }
            when {
                !byApp && loadingDays -> item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                byApp && isAppLoading -> item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                !byApp -> items(days.reversed(), key = { it.date.toString() }) { d -> DayRow(d, d.date == today) }
                filteredApps.isEmpty() -> item {
                    Text(
                        if (activeApps.isEmpty()) {
                            if (selectedDay != null) "Belum ada data pemakaian aplikasi pada ${dayLabel(selectedDay.date)}."
                            else "Belum ada data pemakaian aplikasi di rentang ini."
                        } else "Tidak ada aplikasi yang cocok dengan pencarian/filter.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
                else -> {
                    val max = filteredApps.maxOf {
                        when (appFilter) {
                            AppFilter.ALL -> it.usage.total
                            AppFilter.MOBILE -> it.usage.mobile
                            AppFilter.WIFI -> it.usage.wifi
                            AppFilter.BG -> it.bg
                        }
                    }.coerceAtLeast(1L)
                    items(filteredApps, key = { it.uid }) { a ->
                        AppRow(a, max, appFilter, appIcon) { detailApp = a }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    detailApp?.let { app ->
        val (rangeFrom, rangeTo) = rangeDates(range, today, cycleDay)
        AppDetailDialog(
            app = app,
            from = selectedDay?.date ?: rangeFrom,
            to = selectedDay?.date ?: rangeTo,
            loadAppDays = loadAppDays,
            onDismiss = { detailApp = null },
        )
    }
}

@Composable
private fun AppDetailDialog(
    app: AppUsage,
    from: LocalDate,
    to: LocalDate,
    loadAppDays: (suspend (Int, LocalDate, LocalDate) -> List<DayUsage>)?,
    onDismiss: () -> Unit,
) {
    var appDays by remember(app.uid, from, to) { mutableStateOf<List<DayUsage>?>(null) }
    LaunchedEffect(app.uid, from, to, loadAppDays) {
        if (loadAppDays != null && from != to) {
            appDays = loadAppDays(app.uid, from, to)
        }
    }
    val fg = (app.usage.total - app.bg).coerceAtLeast(0L)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Tutup") } },
        title = { Text(app.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (from == to) dayLabel(from) else "${dayMonth(from)} – ${dayMonth(to)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(formatBytes(app.usage.total), style = MaterialTheme.typography.headlineMedium.merge(Tnum), fontWeight = FontWeight.SemiBold)
                SplitBar(app.usage, height = 6)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Legend("Seluler", mobileColor(), formatBytes(app.usage.mobile))
                    Legend("WiFi", wifiColor(), formatBytes(app.usage.wifi))
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Latar depan", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatBytes(fg), style = MaterialTheme.typography.bodySmall.merge(Tnum), fontWeight = FontWeight.Medium)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Latar belakang", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatBytes(app.bg), style = MaterialTheme.typography.bodySmall.merge(Tnum), fontWeight = FontWeight.Medium)
                }
                if (loadAppDays != null && from != to) {
                    HorizontalDivider()
                    val loaded = appDays
                    if (loaded == null) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    } else if (loaded.isNotEmpty()) {
                        Text("Grafik harian", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        StackedBars(loaded, Modifier.fillMaxWidth().height(90.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(dayMonth(loaded.first().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(dayMonth(loaded.last().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun SummaryCard(days: List<DayUsage>, selected: Int?, onSelect: (Int) -> Unit) {
    val mobile = days.sumOf { it.usage.mobile }
    val wifi = days.sumOf { it.usage.wifi }
    AppCard(Modifier.fillMaxWidth()) {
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
private fun AppRow(a: AppUsage, max: Long, filter: AppFilter, appIcon: (String) -> ImageBitmap?, onClick: () -> Unit) {
    val icon = remember(a.pkg) { a.pkg?.let(appIcon) }
    val headline = when (filter) {
        AppFilter.ALL -> a.usage.total
        AppFilter.MOBILE -> a.usage.mobile
        AppFilter.WIFI -> a.usage.wifi
        AppFilter.BG -> a.bg
    }
    val barUsage = when (filter) {
        AppFilter.MOBILE -> Usage(a.usage.mobile, 0)
        AppFilter.WIFI -> Usage(0, a.usage.wifi)
        else -> a.usage
    }
    Column(Modifier.clickable(onClick = onClick)) {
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
                Text(
                    if (filter == AppFilter.BG) "${a.name} · latar" else a.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (filter == AppFilter.BG) "Latar belakang ${formatBytes(a.bg)} · Total ${formatBytes(a.usage.total)}"
                    else "Seluler ${formatBytes(a.usage.mobile)} · WiFi ${formatBytes(a.usage.wifi)}",
                    style = MaterialTheme.typography.bodySmall.merge(Tnum),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(formatBytes(headline), style = MaterialTheme.typography.bodyLarge.merge(Tnum), fontWeight = FontWeight.SemiBold)
        }
        // Panjang bilah = porsi dibanding aplikasi terboros di filter aktif.
        Box(Modifier.fillMaxWidth((headline.toFloat() / max).coerceIn(0f, 1f))) { SplitBar(barUsage, height = 4) }
        Spacer(Modifier.height(6.dp))
        HorizontalDivider()
    }
}
