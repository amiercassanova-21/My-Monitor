package com.amier.monitor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Status tes kecepatan. */
sealed interface TestState {
    data object Idle : TestState
    data class Running(val phase: String, val ping: Long?, val down: Double?, val up: Double?, val live: Double) : TestState
    data class Done(val result: SpeedResult) : TestState
    data class Failed(val reason: String) : TestState
}

private val TEST_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, HH.mm", ID_LOCALE)

@Composable
fun SpeedTestScreen(
    state: TestState,
    onCellular: Boolean,
    history: List<SpeedResult>,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onDelete: ((SpeedResult) -> Unit)? = null,
    onClearHistory: (() -> Unit)? = null,
    insets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
) {
    var confirmClear by remember { mutableStateOf(false) }
    Scaffold(contentWindowInsets = insets, topBar = { BackBar("Tes kecepatan", null) }) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val (label, big) = when (state) {
                        is TestState.Running -> state.phase to formatMbps(state.live)
                        is TestState.Done -> "Unduh" to formatMbps(state.result.down)
                        is TestState.Failed -> "Tes gagal" to "—"
                        TestState.Idle -> "Siap" to "—"
                    }
                    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(big, style = MaterialTheme.typography.displayMedium.merge(Tnum), fontWeight = FontWeight.SemiBold)
                    if (state is TestState.Running) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(16.dp))
                    val ping = (state as? TestState.Running)?.ping ?: (state as? TestState.Done)?.result?.pingMs?.takeIf { it >= 0L }
                    val down = (state as? TestState.Running)?.down ?: (state as? TestState.Done)?.result?.down
                    val up = (state as? TestState.Running)?.up ?: (state as? TestState.Done)?.result?.up
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Stat("Ping", ping?.let { "$it ms" })
                        Stat("Unduh", down?.let(::formatMbps))
                        Stat("Unggah", up?.let(::formatMbps))
                    }
                    if (state is TestState.Done) {
                        val meta = listOfNotNull(
                            state.result.jitterMs.takeIf { it >= 0L }?.let { "Jitter $it ms" },
                            state.result.server.ifBlank { null },
                        ).joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Text(
                                meta,
                                style = MaterialTheme.typography.labelSmall.merge(Tnum),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    if (state is TestState.Running) {
                        OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) { Text("Hentikan") }
                    } else {
                        Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) { Text("Mulai tes") }
                    }
                    if (state is TestState.Failed) {
                        Text(
                            "Alasan: ${state.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    if (onCellular) {
                        Text(
                            "Kamu memakai data seluler. Satu kali tes bisa memakai sekitar 50–300 MB kuota.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
            val perBand = bandAverages(history)
            if (perBand.isNotEmpty()) {
                AppCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp)) {
                        Text("Perbandingan per band", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Rata-rata hasil tes di data seluler, dikelompokkan menurut band yang aktif saat tes. Coba tes setelah lock band yang berbeda untuk membandingkan.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        val best = perBand.first().down
                        perBand.forEachIndexed { i, b ->
                            if (i > 0) HorizontalDivider()
                            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(b.band, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    val pingText = if (b.ping > 0L) "ping ${b.ping} ms" else "ping —"
                                    Text(
                                        "${b.count}× tes · $pingText" + if (i == 0 && perBand.size > 1) " · tercepat" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    LinearProgressIndicator(
                                        progress = { if (best > 0) (b.down / best).toFloat().coerceIn(0.03f, 1f) else 0f },
                                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("↓ ${formatMbps(b.down)}", style = MaterialTheme.typography.bodyMedium.merge(Tnum), fontWeight = FontWeight.Medium)
                                    Text("↑ ${formatMbps(b.up)}", style = MaterialTheme.typography.bodySmall.merge(Tnum), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
            if (history.isNotEmpty()) {
                AppCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Riwayat tes", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            if (onClearHistory != null) {
                                TextButton(onClick = { confirmClear = true }) { Text("Hapus semua") }
                            }
                        }
                        history.forEachIndexed { i, r ->
                            if (i > 0) HorizontalDivider()
                            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(Instant.ofEpochMilli(r.time).atZone(ZoneId.systemDefault()).format(TEST_TIME_FMT), style = MaterialTheme.typography.bodyMedium)
                                    val pingText = if (r.pingMs >= 0L) "ping ${r.pingMs} ms" else "ping —"
                                    val jitterText = r.jitterMs.takeIf { it >= 0L }?.let { "jitter $it ms" }
                                    Text(
                                        listOfNotNull(r.net, r.band.ifBlank { null }, pingText, jitterText, r.server.ifBlank { null }).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("↓ ${formatMbps(r.down)}", style = MaterialTheme.typography.bodyMedium.merge(Tnum), fontWeight = FontWeight.Medium)
                                    Text("↑ ${formatMbps(r.up)}", style = MaterialTheme.typography.bodySmall.merge(Tnum), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (onDelete != null) {
                                    IconButton(onClick = { onDelete(r) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Hapus hasil tes", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Text(
                "Server tes: Cloudflare (cadangan: Hetzner & SpeedyPage Singapura)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
        }
    }
    if (confirmClear && onClearHistory != null) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Hapus riwayat tes?") },
            text = { Text("Semua catatan hasil tes kecepatan dan perbandingan per band akan dihapus.") },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; onClearHistory() }) { Text("Hapus") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun Stat(label: String, value: String?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value ?: "—", style = MaterialTheme.typography.titleMedium.merge(Tnum), fontWeight = FontWeight.SemiBold)
    }
}
