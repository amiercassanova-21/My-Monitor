package com.amier.monitor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Isi layar Lock band. stats = band 4G/5G yang terlihat, urut skor. */
data class BandView(
    val permission: Boolean,
    val sim: String?,
    val stats: List<BandStat>,
    val nrNoBand: Boolean,
    val locked: Set<BandId> = emptySet(),
    val lockedAt: String? = null,
)

private val Green = Color(0xFF22A559)
private val Yellow = Color(0xFFE0A100)
private val Red = Color(0xFFE5484D)

private fun levelColor(l: BandLevel) = when (l) {
    BandLevel.GOOD -> Green
    BandLevel.MID -> Yellow
    BandLevel.BAD -> Red
}

/** Lock band: band aktif, kualitas tiap band (bar hijau/kuning/merah), lalu petunjuk & tombol ke menu BandMode. */
@Composable
fun BandScreen(
    view: BandView,
    onRequestPermission: () -> Unit,
    onOpenBandMode: (List<BandId>) -> Unit,
    onClearLock: () -> Unit,
    onBack: () -> Unit,
) {
    // Pilihan dimulai dari band yang terakhir dikunci.
    val selected = remember { mutableStateListOf<BandId>().apply { addAll(view.locked) } }
    val best = bestPerRat(view.stats)
    Scaffold(topBar = { BackBar("Lock band", onBack) }) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!view.permission) {
                AppCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp)) {
                        Text("Izin lokasi diperlukan", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Android hanya memberi info menara seluler (band & kualitasnya) ke aplikasi yang punya izin lokasi. Amier Monitor tidak menyimpan atau mengirim lokasi kamu.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
                        )
                        Button(onClick = onRequestPermission) { Text("Izinkan lokasi") }
                    }
                }
            } else {
                if (view.locked.isNotEmpty()) LockedCard(view, onClearLock)
                ActiveCard(view)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Pilih band",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).padding(start = 4.dp),
                    )
                    if (best.isNotEmpty()) {
                        TextButton(onClick = { selected.clear(); selected.addAll(best) }) { Text("Pilih yang terbaik") }
                    }
                }
                Rat.entries.reversed().forEach { rat ->
                    val list = view.stats.filter { it.band.rat == rat }
                    Text(
                        rat.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                    )
                    AppCard(Modifier.fillMaxWidth()) {
                        if (list.isEmpty()) {
                            Text(
                                "Tidak ada menara ${rat.label} terdeteksi di sekitar.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        } else {
                            Column(Modifier.padding(vertical = 4.dp)) {
                                list.forEachIndexed { i, st ->
                                    if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                                    BandRow(st, st.band in selected, st.band in best) { on ->
                                        if (on) selected += st.band else selected -= st.band
                                    }
                                }
                            }
                        }
                    }
                }
                Text(
                    "Bar dihitung dari kekuatan sinyal, kualitas (SINR/RSRQ), dan naik-turunnya sinyal selama ±1 menit. Hanya band yang menaranya terdeteksi di sekitar yang bisa dinilai.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            StepsCard(view.sim, selected) { onOpenBandMode(selected.toList()) }
            TipsCard()
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Pilihan band terakhir yang dikunci + cek otomatis apakah HP sudah memakainya. */
@Composable
private fun LockedCard(view: BandView, onClear: () -> Unit) {
    val check = lockCheck(view.locked, view.stats)
    val (color, title, note) = when (check) {
        is LockCheck.Ok -> Triple(Green, "Lock berhasil", "HP sedang memakai ${check.active.joinToString(", ") { it.name }}, sesuai pilihan.")
        is LockCheck.NotApplied -> Triple(
            Yellow,
            "Belum diterapkan",
            "HP masih memakai ${check.active.joinToString(", ") { it.name }}. Buka BandMode, centang sesuai petunjuk, lalu tekan SET.",
        )
        LockCheck.Unknown -> Triple(
            MaterialTheme.colorScheme.onSurfaceVariant,
            "Menunggu data band aktif",
            "Status dicek otomatis begitu band aktif terbaca.",
        )
    }
    val steps = bandModeSteps(view.locked)
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Band dikunci", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = onClear) { Text("Hapus") }
            }
            Text(
                view.locked.sortedWith(compareByDescending<BandId> { it.rat }.thenBy { it.num })
                    .joinToString(" + ") { "${it.rat.label} ${it.name}" },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                listOfNotNull(steps.joinToString(" · ").ifEmpty { null }, view.lockedAt?.let { "disimpan $it" }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(
                Modifier
                    .padding(top = 12.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(color.copy(alpha = 0.12f))
                    .padding(12.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = color, fontWeight = FontWeight.SemiBold)
                Text(note, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

@Composable
private fun ActiveCard(view: BandView) {
    val active = view.stats.filter { it.active }.sortedByDescending { it.band.rat }
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Band aktif saat ini", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                view.sim?.let {
                    Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (active.isEmpty() && !view.nrNoBand) {
                Text(
                    "Membaca band…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            active.forEach { st ->
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${st.band.rat.label} · ${st.band.name}",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            listOfNotNull(st.band.mhz, "${st.rsrp} dBm", st.sinr?.let { "SINR $it dB" }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall.merge(Tnum),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    QualityBar(st, Modifier.width(110.dp))
                }
            }
            if (view.nrNoBand) {
                Text(
                    "5G aktif, tapi HP tidak melaporkan nomor band 5G-nya (umum di 5G NSA).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun BandRow(st: BandStat, checked: Boolean, best: Boolean, onCheck: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onCheck(!checked) }
            .padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheck)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(st.band.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (st.active) Badge("Aktif", MaterialTheme.colorScheme.primary)
                if (best) Badge("Terbaik", Green)
            }
            Text(
                listOfNotNull(st.band.rat.label, st.band.mhz, st.band.duplex, "${st.rsrp} dBm").joinToString(" · "),
                style = MaterialTheme.typography.bodySmall.merge(Tnum),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        QualityBar(st, Modifier.width(110.dp))
    }
}

@Composable
private fun Badge(text: String, color: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.15f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** Bar memanjang ke samping: hijau = stabil, kuning = lumayan, merah = kacau. */
@Composable
private fun QualityBar(st: BandStat, modifier: Modifier = Modifier) {
    val color = levelColor(st.level)
    Column(modifier, horizontalAlignment = Alignment.End) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(st.score.coerceIn(4, 100) / 100f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(color),
            )
        }
        Text(
            if (st.measuring) "${st.level.label} · mengukur" else st.level.label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun StepsCard(sim: String?, selected: List<BandId>, onOpenBandMode: () -> Unit) {
    val steps = bandModeSteps(selected)
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Text("Kunci di menu BandMode", style = MaterialTheme.typography.titleMedium)
            val simText = sim ?: "SIM yang dipakai data"
            val lines = if (steps.isEmpty()) {
                listOf(
                    "Centang 1 atau beberapa band di atas, nanti petunjuknya muncul di sini.",
                    "Menu: EngineerMode → Connectivity → BandMode → $simText.",
                )
            } else {
                listOf("Di BandMode → $simText, biarkan tercentang hanya:") +
                    steps.map { "• $it" } +
                    listOf(
                        "Hilangkan centang band lain di kelompok yang sama, lalu tekan SET.",
                        "Kelompok yang tidak disebut (GSM/UMTS/LTE/NR) biarkan seperti semula.",
                    )
            }
            if (missingAnchor(selected)) {
                Text(
                    "Tambahkan minimal 1 band 4G sebagai jangkar. Tanpa 4G, sinyal 5G bisa hilang.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Red,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Red.copy(alpha = 0.12f))
                        .padding(10.dp),
                )
            }
            lines.forEach {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (it.startsWith("•")) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Button(onClick = onOpenBandMode, modifier = Modifier.padding(top = 14.dp).fillMaxWidth()) { Text("Buka BandMode") }
            Text(
                "Kalau menu menolak dibuka, aktifkan dulu Opsi pengembang (ketuk Versi OS 7 kali di Tentang ponsel).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun TipsCard() {
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Text("Penting", style = MaterialTheme.typography.titleMedium)
            listOf(
                "Jangan hilangkan centang semua band 4G. 5G umumnya butuh 4G sebagai jangkar, jadi 5G bisa ikut hilang.",
                "Sinyal hilang setelah lock? Buka BandMode, tekan Select All di tiap kelompok, lalu SET untuk kembali normal.",
            ).forEach {
                Text(
                    "• $it",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}
