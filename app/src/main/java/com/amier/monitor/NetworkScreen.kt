package com.amier.monitor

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
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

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
    insets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
) {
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
            )
            if (info?.wifiDbm != null) {
                SignalCard("WiFi", "Terhubung", info.wifiDbm, wifiLevel(info.wifiDbm), emptyList())
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp)) {
                    Text("Koneksi", style = MaterialTheme.typography.titleMedium)
                    KeyValue("Jaringan aktif", info?.active ?: "—")
                    KeyValue("VPN", if (info?.vpn == true) "Aktif" else "Tidak aktif")
                    if (pingOn) KeyValue("Ping ke $pingHost", ping?.let { "$it ms" } ?: "—")
                    if (ip != null) {
                        HorizontalDivider(Modifier.padding(vertical = 12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("IP publik", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            IconButton(onClick = onRefreshIp) { Icon(Icons.Filled.Refresh, contentDescription = "Muat ulang IP publik") }
                        }
                        when (ip) {
                            IpState.Loading -> KeyValue("Status", "Memuat…")
                            is IpState.Failed -> KeyValue("Gagal dimuat", ip.reason)
                            is IpState.Ready -> {
                                KeyValue("Alamat IP", ip.ip.ip)
                                KeyValue("Penyedia", ip.ip.isp)
                                KeyValue("Lokasi", ip.ip.place)
                            }
                        }
                    }
                }
            }
            Card(Modifier.fillMaxWidth().clickable(onClick = onOpenCellular)) {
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
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SignalCard(title: String, subtitle: String, dbm: Int?, level: Int, detail: List<Pair<String, String>>) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                }
                SignalBars(if (dbm != null) level else -1)
            }
            if (detail.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                detail.forEach { (k, v) -> KeyValue(k, v) }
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
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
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
