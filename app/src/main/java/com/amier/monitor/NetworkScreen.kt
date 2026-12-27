package com.amier.monitor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDateTime

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Kartu SIM lain: belum ada izin, atau daftar SIM selain SIM data. */
sealed interface SimView {
    data object NeedPermission : SimView
    data class Ready(val others: List<SimInfo>) : SimView
}

/** Status IP publik di tab Jaringan. */
sealed interface IpState {
    data object Loading : IpState
    data class Failed(val reason: String) : IpState
    data class Ready(val ip: PublicIp) : IpState
}

/** Tab Jaringan: kekuatan sinyal seluler & WiFi, koneksi aktif, ping, IP publik, dan pintasan kunci jaringan. */
@Composable
fun NetworkScreen(
    info: NetInfo?,
    ping: Long?,
    pingOn: Boolean,
    pingHost: String,
    ip: IpState?,
    onRefreshIp: () -> Unit,
    onOpenCellular: () -> Unit,
    onOpenBand: (() -> Unit)? = null,
    activeBands: String? = null,
    lastBandChange: BandChange? = null,
    bandLog: List<BandChange> = emptyList(),
    onClearBandLog: (() -> Unit)? = null,
    pingStats: PingStats? = null,
    onPickPingHost: ((String) -> Unit)? = null,
    sims: SimView? = null,
    onAllowSims: (() -> Unit)? = null,
    speedHistory: List<Speed>? = null,
    speedSeq: Long = 0L,
    signalLog: List<SignalHour>? = null,
    onClearSignalLog: (() -> Unit)? = null,
    now: LocalDateTime = LocalDateTime.now(),
    insets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
) {
    val shownBandLog = if (bandLog.isNotEmpty()) bandLog else listOfNotNull(lastBandChange)
    Scaffold(contentWindowInsets = insets, topBar = { BackBar("Jaringan", null) }) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SignalCard(
                title = "Sinyal seluler",
                subtitle = listOfNotNull(info?.operator, info?.cellType).joinToString(" · ").ifEmpty { "—" },
                dbm = info?.cellDbm,
                level = info?.cellLevel ?: 0,
                detail = info?.cellDetail.orEmpty(),
                bands = activeBands,
                lastBandChange = lastBandChange ?: shownBandLog.firstOrNull(),
                bandLog = shownBandLog,
                onClearBandLog = onClearBandLog,
            )
            when (sims) {
                null -> {}
                SimView.NeedPermission -> SimPermissionCard(onAllow = { onAllowSims?.invoke() })
                is SimView.Ready -> sims.others.forEach { sim ->
                    SignalCard(
                        title = "SIM ${sim.slot}",
                        subtitle = listOfNotNull(sim.operator, sim.type, "tidak dipakai data").joinToString(" · "),
                        dbm = sim.dbm,
                        level = sim.level,
                        detail = emptyList(),
                    )
                }
            }
            if (info?.active == "WiFi" || info?.wifiDbm != null) {
                val wifiSub = listOfNotNull(
                    "Terhubung",
                    info.wifiFreqMhz?.let(::formatWifiBand),
                    info.wifiLinkMbps?.let { "$it Mbps" },
                ).joinToString(" · ")
                SignalCard("WiFi", wifiSub, info.wifiDbm, info.wifiDbm?.let(::wifiLevel) ?: 0, emptyList(), wifi = true)
            }
            if (speedHistory != null) SpeedGraphCard(speedHistory, speedSeq)
            if (signalLog != null) SignalHistoryCard(signalLog, now, onClearSignalLog)
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp)) {
                    Text("Koneksi", style = MaterialTheme.typography.titleMedium)
                    KeyValue("Jaringan aktif", info?.active ?: "—")
                    KeyValue("VPN", if (info?.vpn == true) "Aktif" else "Tidak aktif")
                    if (pingOn) {
                        var pingHelp by remember { mutableStateOf(false) }
                        val st = pingStats
                        val spike = isPingSpike(ping, st?.avg)
                        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Kualitas koneksi", style = MaterialTheme.typography.titleSmall)
                            Icon(
                                Icons.Outlined.Info,
                                contentDescription = "Arti ping, jitter, dan packet loss",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 6.dp).size(18.dp).clickable { pingHelp = true },
                            )
                            if (spike) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "Lonjakan ping",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFE0A100),
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFFE0A100).copy(alpha = 0.15f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        if (onPickPingHost != null) {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                PING_PRESETS.forEach { preset ->
                                    FilterChip(
                                        selected = pingHost == preset,
                                        onClick = { onPickPingHost(preset) },
                                        label = { Text(preset) },
                                    )
                                }
                            }
                        }
                        val pingVal = when {
                            spike && st?.avg != null && ping != null -> "${st.avg} ms (terbaru $ping ms)"
                            else -> (st?.avg ?: ping)?.let { "$it ms" }
                        }
                        val pingGradeVal = (if (spike) ping else (st?.avg ?: ping))?.let(::pingGrade)
                        LowRow("Ping ke $pingHost", "Waktu bolak-balik data", pingVal, pingGradeVal)
                        LowRow("Jitter", "Naik-turunnya ping", st?.jitter?.let { "$it ms" }, st?.jitter?.let(::jitterGrade))
                        LowRow(
                            "Packet loss",
                            "Percobaan yang gagal tersambung",
                            st?.takeIf { it.count > 0 }?.let { "${it.lossPct}%" },
                            st?.takeIf { it.count > 0 }?.let { lossGrade(it.lossPct) },
                        )
                        Text(
                            "Dari ${st?.count ?: 0} percobaan terakhir (tiap 2 detik).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        if (pingHelp) {
                            AlertDialog(
                                onDismissRequest = { pingHelp = false },
                                confirmButton = { TextButton(onClick = { pingHelp = false }) { Text("Mengerti") } },
                                title = { Text("Arti ping, jitter & packet loss") },
                                text = { Text(PING_HELP, style = MaterialTheme.typography.bodyMedium) },
                            )
                        }
                    }
                    if (ip != null) {
                        var ipHidden by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                        HorizontalDivider(Modifier.padding(vertical = 12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("IP publik", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            if (ip is IpState.Ready) {
                                TextButton(onClick = { ipHidden = !ipHidden }) {
                                    Text(if (ipHidden) "Tampilkan" else "Sembunyikan")
                                }
                            }
                            IconButton(onClick = onRefreshIp) { Icon(Icons.Filled.Refresh, contentDescription = "Muat ulang IP publik") }
                        }
                        when (ip) {
                            IpState.Loading -> KeyValue("Status", "Memuat…")
                            is IpState.Failed -> KeyValue("Gagal dimuat", ip.reason)
                            is IpState.Ready -> {
                                KeyValue("Alamat IP", if (ipHidden) "•••.•••.•••.•••" else ip.ip.ip)
                                KeyValue("Penyedia", ip.ip.isp)
                                KeyValue("Lokasi", ip.ip.place)
                            }
                        }
                    }
                }
            }
            if (onOpenBand != null) {
                AppCard(Modifier.fillMaxWidth().clickable(onClick = onOpenBand)) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Lock band & jaringan", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Band aktif, kualitas 4G/5G, lock band & info radio",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            } else {
                AppCard(Modifier.fillMaxWidth().clickable(onClick = onOpenCellular)) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Kunci jaringan", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Info radio & menu jaringan seluler (pilih 4G/5G)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SignalCard(
    title: String,
    subtitle: String,
    dbm: Int?,
    level: Int,
    detail: List<Pair<String, String>>,
    bands: String? = null,
    lastBandChange: BandChange? = null,
    bandLog: List<BandChange> = emptyList(),
    onClearBandLog: (() -> Unit)? = null,
    wifi: Boolean = false,
) {
    var help by remember { mutableStateOf(false) }
    var showBandLog by remember { mutableStateOf(false) }
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = "Arti angka sinyal",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 6.dp).size(18.dp).clickable { help = true },
                        )
                    }
                    Text(
                        dbm?.let { "$it dBm" } ?: "—",
                        style = MaterialTheme.typography.displaySmall.merge(Tnum),
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        if (dbm != null) "${signalQuality(level)} · $subtitle" else subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (bands != null) {
                        Text(
                            "Band aktif: $bands",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                SignalBars(if (dbm != null) level else -1)
            }
            if (lastBandChange != null) {
                val timeStr = Instant.ofEpochMilli(lastBandChange.time)
                    .atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("HH.mm", ID_LOCALE))
                HorizontalDivider(Modifier.padding(top = 12.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { showBandLog = true }
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Perpindahan terakhir", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "$timeStr · ${lastBandChange.from} → ${lastBandChange.to}",
                        style = MaterialTheme.typography.bodySmall.merge(Tnum),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            if (detail.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                detail.forEach { (k, v) -> MetricRow(k, v) }
                Text(
                    "Ketuk ⓘ untuk arti angka, tanda minus, dan batas normalnya.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
    }
    if (help) SignalHelpDialog(wifi) { help = false }
    if (showBandLog) {
        val fmt = DateTimeFormatter.ofPattern("d MMM, HH.mm", ID_LOCALE)
        AlertDialog(
            onDismissRequest = { showBandLog = false },
            title = { Text("Riwayat perpindahan band") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (bandLog.isEmpty()) {
                        Text("Belum ada perpindahan band tercatat.", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        bandLog.forEachIndexed { i, entry ->
                            if (i > 0) HorizontalDivider()
                            val ts = Instant.ofEpochMilli(entry.time).atZone(ZoneId.systemDefault()).format(fmt)
                            val dur = if (i < bandLog.lastIndex) {
                                val diffSec = ((entry.time - bandLog[i + 1].time) / 1000L).coerceAtLeast(0L)
                                when {
                                    diffSec < 60L -> " · bertahan ${diffSec} dtk"
                                    diffSec < 3600L -> " · bertahan ${diffSec / 60L} mnt"
                                    else -> " · bertahan ${diffSec / 3600L} jam"
                                }
                            } else ""
                            Column {
                                Text("$ts$dur", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${entry.from} → ${entry.to}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            },
            dismissButton = if (onClearBandLog != null && bandLog.isNotEmpty()) {
                {
                    TextButton(onClick = { onClearBandLog(); showBandLog = false }) { Text("Hapus log") }
                }
            } else null,
            confirmButton = { TextButton(onClick = { showBandLog = false }) { Text("Tutup") } },
        )
    }
}

/** Satu angka sinyal: nama, arti singkat, nilai, dan penilaian berwarna (Bagus/Sedang/Lemah). */
@Composable
private fun MetricRow(key: String, value: String) {
    val m = metricOf(key)
    val v = value.substringBefore(' ').toIntOrNull()
    val grade = if (m != null && v != null) m.grade(v) else null
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(key, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (m != null) {
                Text(m.short, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(value, style = MaterialTheme.typography.bodyMedium.merge(Tnum), fontWeight = FontWeight.Medium)
            if (grade != null) {
                Text(grade.label, style = MaterialTheme.typography.labelSmall, color = gradeColor(grade), fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** Baris angka "makin kecil makin baik" (ping, jitter, loss) dengan penilaian berwarna. */
@Composable
private fun LowRow(key: String, short: String, value: String?, grade: Grade?) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(key, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(short, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f))
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(value ?: "—", style = MaterialTheme.typography.bodyMedium.merge(Tnum), fontWeight = FontWeight.Medium)
            if (grade != null) {
                Text(grade.label, style = MaterialTheme.typography.labelSmall, color = gradeColor(grade), fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun SimPermissionCard(onAllow: () -> Unit) {
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Text("Sinyal SIM lain", style = MaterialTheme.typography.titleMedium)
            Text(
                "Untuk menampilkan sinyal SIM kedua, Amier Monitor perlu izin membaca info SIM (operator & sinyal). Android menampilkannya sebagai izin \"Telepon\"; Amier Monitor tidak menelepon dan tidak membaca nomor.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
            )
            androidx.compose.material3.Button(onClick = onAllow) { Text("Izinkan") }
        }
    }
}

@Composable
private fun gradeColor(g: Grade) = when (g) {
    Grade.GOOD -> Color(0xFF22A559)
    Grade.MID -> Color(0xFFE0A100)
    Grade.BAD -> Color(0xFFE5484D)
}

/** Panduan arti angka sinyal (dibuka dari ikon ⓘ). */
@Composable
private fun SignalHelpDialog(wifi: Boolean, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Mengerti") } },
        title = { Text("Arti angka sinyal") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                HelpText("Kenapa angkanya minus?", SIGNAL_HELP_MINUS)
                HelpText("Bagaimana cara mengukurnya?", SIGNAL_HELP_HOW)
                if (wifi) {
                    HelpText("WiFi (dBm)", "Kekuatan sinyal router WiFi. Bagus: -60 ke atas · Sedang: -60 s/d -75 · Lemah: di bawah -75.")
                } else {
                    HelpText("4G atau 5G?", "Nama tanpa awalan (RSRP, RSRQ, SNR) adalah sinyal 4G. Nama berawalan SS- (SS-RSRP, SS-RSRQ, SS-SINR) adalah sinyal 5G. Di 5G NSA keduanya aktif bersamaan.")
                    SIGNAL_METRICS.distinctBy { it.title }.forEach { m -> HelpText(m.title, "${m.long}\n${m.ranges}") }
                    HelpText("Mana yang paling penting?", SIGNAL_HELP_PRIORITY)
                }
            }
        },
    )
}

@Composable
private fun HelpText(title: String, body: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
    Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
}

/** Grafik garis kecepatan unduh & unggah 60 detik terakhir (interaktif: ketuk titik untuk rincian). */
@Composable
private fun SpeedGraphCard(history: List<Speed>, speedSeq: Long = 0L) {
    val down = mobileColor()
    val up = wifiColor()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val max = (history.maxOfOrNull { maxOf(it.down, it.up) } ?: 0L).coerceAtLeast(125_000L) // min. skala 1 Mbps
    var selectedSeq by remember { mutableStateOf<Long?>(null) }
    val firstSeq = speedSeq - (history.size - 1).coerceAtLeast(0)
    val selIdx = selectedSeq?.let { (it - firstSeq).toInt() }?.takeIf { it in history.indices }
    val selSpeed = selIdx?.let { history[it] }
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Kecepatan 60 detik terakhir", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(
                    if (history.size >= 2) "Sentuh grafik" else "maks ${formatSpeed(max)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (history.size >= 2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(12.dp))
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .pointerInput(history.size, speedSeq) {
                        if (history.size < 2) return@pointerInput
                        detectTapGestures { offset ->
                            val step = size.width / (GRAPH_POINTS - 1f)
                            val x0 = size.width - (history.size - 1) * step
                            val idx = ((offset.x - x0) / step).toInt().coerceIn(0, history.lastIndex)
                            val tappedSeq = firstSeq + idx
                            selectedSeq = if (selectedSeq == tappedSeq) null else tappedSeq
                        }
                    },
            ) {
                for (i in 0..3) {
                    val y = size.height * i / 3f
                    drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                }
                val step = size.width / (GRAPH_POINTS - 1)
                val x0 = size.width - (history.size - 1) * step
                fun line(values: List<Long>, color: Color) {
                    if (values.size < 2) return
                    val path = Path()
                    values.forEachIndexed { i, v ->
                        val x = x0 + i * step
                        val y = size.height - (v.toFloat() / max) * size.height
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                line(history.map { it.up }, up)
                line(history.map { it.down }, down)
                if (selIdx != null && selSpeed != null) {
                    val sx = x0 + selIdx * step
                    val sy = size.height - (selSpeed.down.toFloat() / max) * size.height
                    drawLine(
                        color = down.copy(alpha = 0.6f),
                        start = Offset(sx, 0f),
                        end = Offset(sx, size.height),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                    )
                    drawCircle(color = down, radius = 4.dp.toPx(), center = Offset(sx, sy))
                }
            }
            if (selIdx != null && selSpeed != null) {
                val secAgo = history.lastIndex - selIdx
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (secAgo == 0) "Sekarang" else "$secAgo dtk lalu",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "↓ ${formatSpeed(selSpeed.down)} · ↑ ${formatSpeed(selSpeed.up)}",
                        style = MaterialTheme.typography.labelSmall.merge(Tnum),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    val last = history.lastOrNull() ?: Speed(0, 0)
                    Legend("Unduh", down, formatSpeed(last.down))
                    Legend("Unggah", up, formatSpeed(last.up))
                }
            }
        }
    }
}

/** Riwayat sinyal seluler 24 jam atau 7 hari terakhir: satu batang per jam, interaktif (ketuk untuk rincian). */
@Composable
private fun SignalHistoryCard(log: List<SignalHour>, now: LocalDateTime, onClear: (() -> Unit)? = null) {
    var weekMode by remember { mutableStateOf(false) }
    val curHour = hourKey(now)
    val count = if (weekMode) 168 else 24
    val (hours, slots, known) = remember(log, curHour, count) {
        val h = (count - 1 downTo 0).map { now.minusHours(it.toLong()) }
        val byHour = log.associateBy { it.hour }
        val s = h.map { byHour[hourKey(it)] }
        Triple(h, s, s.filterNotNull())
    }
    val good = mobileColor()
    val mid = Color(0xFFE0A100)
    val bad = MaterialTheme.colorScheme.error
    val empty = MaterialTheme.colorScheme.surfaceVariant
    var selected by remember(weekMode) { mutableStateOf<Int?>(null) }
    val selHour = selected?.let { slots.getOrNull(it) }
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (weekMode) "Riwayat sinyal 7 hari" else "Riwayat sinyal 24 jam",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (selHour != null) {
                    val label = if (weekMode) {
                        "${selHour.hour.substring(5, 10)} ${selHour.hour.takeLast(2)}.00"
                    } else "${selHour.hour.takeLast(2)}.00"
                    Text(
                        "$label · ${selHour.avgDbm} dBm",
                        style = MaterialTheme.typography.labelSmall.merge(Tnum),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(selected = !weekMode, onClick = { weekMode = false }, label = { Text("24 jam") })
                FilterChip(selected = weekMode, onClick = { weekMode = true }, label = { Text("7 hari") })
                Spacer(Modifier.weight(1f))
                if (onClear != null && log.isNotEmpty()) {
                    TextButton(onClick = onClear) { Text("Hapus") }
                }
            }
            Spacer(Modifier.height(8.dp))
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(90.dp)
                    .pointerInput(slots) {
                        detectTapGestures { offset ->
                            val idx = (offset.x / (size.width.toFloat() / slots.size)).toInt().coerceIn(0, slots.lastIndex)
                            selected = if (slots[idx] == null || selected == idx) null else idx
                        }
                    },
            ) {
                val slot = size.width / slots.size
                val bw = if (weekMode) slot else slot * 0.7f
                slots.forEachIndexed { i, h ->
                    val x = i * slot + (slot - bw) / 2
                    val alpha = if (selHour == null || selected == i) 1f else 0.35f
                    if (h == null) {
                        drawRect(empty, Offset(x, size.height - 3.dp.toPx()), Size(bw, 3.dp.toPx()), alpha = alpha)
                    } else {
                        // -125 dBm (sangat lemah) .. -65 dBm (sangat kuat)
                        val f = ((h.avgDbm + 125f) / 60f).coerceIn(0.08f, 1f)
                        val lv = cellLevelOf(h.avgDbm)
                        val color = if (lv >= 3) good else if (lv >= 2) mid else bad
                        drawRect(color, Offset(x, size.height * (1 - f)), Size(bw, size.height * f), alpha = alpha)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                val leftText = if (weekMode) dayMonth(hours.first().toLocalDate()) else String.format(ID_LOCALE, "%02d.00", hours.first().hour)
                Text(leftText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Ketuk batang untuk detail", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Sekarang", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (known.isEmpty()) {
                Text(
                    "Belum ada data. Riwayat terisi otomatis setiap menit saat pemantau berjalan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp),
                )
            } else {
                val best = known.maxBy { it.avgDbm }
                val worst = known.minBy { it.avgDbm }
                KeyValue("Terbaik", "pukul ${best.hour.takeLast(2)}.00 · ${best.avgDbm} dBm")
                KeyValue("Terburuk", "pukul ${worst.hour.takeLast(2)}.00 · ${worst.avgDbm} dBm")
            }
        }
    }
}

/** Lima batang sinyal; level -1 = tidak ada data. */
@Composable
private fun SignalBars(level: Int) {
    val on = when {
        level >= 3 -> mobileColor()
        level >= 2 -> Color(0xFFE0A100)
        level >= 0 -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val off = MaterialTheme.colorScheme.surfaceVariant
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        (0..4).forEach { i ->
            Box(
                Modifier
                    .width(8.dp)
                    .height((12 + i * 8).dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (i <= level) on else off),
            )
        }
    }
}

@Composable
private fun KeyValue(key: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(key, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium.merge(Tnum), fontWeight = FontWeight.Medium)
    }
}

// ───────────────────────────── Kunci jaringan ─────────────────────────────

/** Menu jaringan seluler (sama seperti di Amier Singbox): membuka layar tersembunyi Android untuk mengunci 4G/5G. */
@Composable
fun CellularScreen(
    onRadioInfoModern: () -> Unit,
    onRadioInfoLegacy: () -> Unit,
    onTestingMenu: () -> Unit,
    onStandardSettings: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(topBar = { BackBar("Kunci jaringan", onBack) }) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "Pilih \"Set Preferred Network Type\" di Info radio untuk mengunci jaringan, misalnya LTE only (4G) atau NR only (5G).",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
            MenuCard(R.drawable.ic_signal, "Info radio (Android 11 ke atas)", "Buka info radio tersembunyi dan pilihan tipe jaringan seluler.", onRadioInfoModern)
            MenuCard(R.drawable.ic_signal, "Info radio (Android lama)", "Buka menu RadioInfo lama di Pengaturan Android.", onRadioInfoLegacy)
            MenuCard(R.drawable.ic_tile, "Menu pengujian Android", "Buka menu pengujian sistem (*#*#4636#*#*).", onTestingMenu)
            MenuCard(R.drawable.ic_signal, "Pengaturan jaringan seluler standar", "Buka pengaturan jaringan seluler dan operator bawaan sistem.", onStandardSettings)
        }
    }
}

@Composable
private fun MenuCard(icon: Int, title: String, subtitle: String, onClick: () -> Unit) {
    AppCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

/** Jumlah titik grafik kecepatan (detik). */
const val GRAPH_POINTS = 60
