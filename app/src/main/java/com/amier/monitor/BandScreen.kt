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
import androidx.compose.material3.OutlinedButton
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
    val locked: Set<BandId> = emptySet(),
    val lockedAt: String? = null,
    /** Band 5G aktif yang nomornya disimpulkan dari band dikunci (HP tidak melaporkannya). */
    val inferred: BandId? = null,
    /** Asal tebakan band 5G, mis. "dari band dikunci". */
    val inferredBy: String? = null,
    /** Ada sinyal 5G aktif; null = belum dibaca. */
    val nrPresent: Boolean? = null,
    /** Jumlah putaran pembacaan sejak layar dibuka. */
    val rounds: Int = 0,
    /** true bila menu BandMode MediaTek tersedia di HP ini. */
    val isMediaTek: Boolean = true,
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
    onSaveLock: (List<BandId>) -> Unit,
    onClearLock: () -> Unit,
    onBack: () -> Unit,
    onOpenCellular: (() -> Unit)? = null,
    onTestSpeed: (() -> Unit)? = null,
) {
    // Pilihan dimulai dari band yang terakhir dikunci dan ikut tersinkron saat kunci dihapus/diubah.
    val selected = remember { mutableStateListOf<BandId>().apply { addAll(view.locked) } }
    androidx.compose.runtime.LaunchedEffect(view.locked) {
        selected.clear()
        selected.addAll(view.locked)
    }
    val best = bestPerRat(view.stats)
    val showAll = remember { mutableStateListOf<Rat>() }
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
                ActiveCard(view, onTestSpeed)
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
                    val list = view.stats.filter { it.band.rat == rat && !it.band.unknown }
                    val seen = list.map { it.band }.toSet()
                    val others = SUPPORTED_BANDS.filter { it.rat == rat && it !in seen }
                    // Band tidak terdeteksi: yang dicentang/dikunci selalu tampil, sisanya di "Tampilkan semua band".
                    val shownOthers = if (rat in showAll) others else others.filter { it in selected || it in view.locked }
                    Text(
                        rat.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                    )
                    AppCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(vertical = 4.dp)) {
                            if (list.isEmpty()) {
                                Text(
                                    "Tidak ada menara ${rat.label} terdeteksi di sekitar.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                            list.forEachIndexed { i, st ->
                                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                                BandRow(st.band, st, st.band in selected, st.band in best, view.inferredBy.takeIf { st.band == view.inferred }) { on ->
                                    if (on) selected += st.band else selected -= st.band
                                }
                            }
                            shownOthers.forEach { b ->
                                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                                BandRow(b, null, b in selected, false, null) { on ->
                                    if (on) selected += b else selected -= b
                                }
                            }
                            val hidden = others.size - shownOthers.size
                            if (rat !in showAll && hidden > 0) {
                                TextButton(onClick = { showAll += rat }, modifier = Modifier.padding(start = 8.dp)) {
                                    Text("Tampilkan semua band ${rat.label} (+$hidden tidak terdeteksi)")
                                }
                            } else if (rat in showAll) {
                                TextButton(onClick = { showAll -= rat }, modifier = Modifier.padding(start = 8.dp)) {
                                    Text("Sembunyikan band yang tidak terdeteksi")
                                }
                            }
                        }
                    }
                }
                Text(
                    "Bar dihitung dari kekuatan sinyal, kualitas (SINR/RSRQ), dan naik-turunnya sinyal selama ±1 menit. Hanya band yang menaranya terdeteksi di sekitar yang bisa dinilai. Menara 5G sekitar belum tentu melayani HP kamu, jadi hanya 5G yang aktif yang direkomendasikan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            StepsCard(
                sim = view.sim,
                selected = selected,
                canSave = view.permission,
                isMediaTek = view.isMediaTek,
                onSave = { onSaveLock(selected.toList()) },
                onOpenBandMode = { onOpenBandMode(selected.toList()) },
                onOpenCellular = onOpenCellular,
            )
            if (onOpenCellular != null) {
                AppCard(Modifier.fillMaxWidth().clickable(onClick = onOpenCellular)) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Kunci jaringan (Info radio)", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Buka menu tersembunyi *#*#4636#*#* untuk memilih 4G only / 5G only",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            TipsCard()
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Pilihan band terakhir yang dikunci + cek otomatis apakah HP sudah memakainya. */
@Composable
private fun LockedCard(view: BandView, onClear: () -> Unit) {
    val check = lockCheck(view.locked, view.stats)
    val hasInferredNr = view.stats.any { it.active && it.inferred && it.band.rat == Rat.G5 }
    val (color, title, note) = when (check) {
        is LockCheck.Ok -> {
            val extra = if (hasInferredNr && view.locked.any { it.rat == Rat.G5 }) {
                " Nomor band 5G tidak dilaporkan modem (5G NSA), jadi hanya 4G yang bisa dipastikan."
            } else ""
            Triple(Green, "Lock berhasil", "HP sedang memakai ${check.active.joinToString(", ") { it.name }}, sesuai pilihan.$extra")
        }
        is LockCheck.NotApplied -> Triple(
            Yellow,
            "Belum diterapkan",
            "HP masih memakai ${check.active.joinToString(", ") { it.name }}. Buka BandMode, centang sesuai petunjuk, lalu tekan SET.",
        )
        LockCheck.Unknown -> Triple(
            MaterialTheme.colorScheme.onSurfaceVariant,
            if (hasInferredNr) "Belum bisa dipastikan" else "Menunggu data band aktif",
            if (hasInferredNr) "Modem tidak melaporkan nomor band 5G NSA secara langsung, sehingga status lock tidak bisa dipastikan otomatis."
            else "Status dicek otomatis begitu band aktif terbaca.",
        )
    }
    val steps = bandModeSteps(view.locked)
    // Band 5G dikunci tapi sinyal 5G hilang: band itu tidak dipakai operator di lokasi ini.
    val nrLost = view.locked.any { it.rat == Rat.G5 } && view.nrPresent == false && view.rounds >= BandTracker.MIN_STABLE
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
            if (nrLost) {
                Column(
                    Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Yellow.copy(alpha = 0.12f))
                        .padding(12.dp),
                ) {
                    Text("5G hilang setelah lock", style = MaterialTheme.typography.titleSmall, color = Yellow, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Band 5G yang dipilih tidak dipakai operator di sini. Buka BandMode, tekan Select All di NR Mode (atau coba band 5G lain), lalu SET.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveCard(view: BandView, onTestSpeed: (() -> Unit)? = null) {
    val active = view.stats.filter { it.active }.sortedByDescending { it.band.rat }
    val unknownNr = active.any { it.band.unknown }
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Band aktif saat ini", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                view.sim?.let {
                    Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (active.isEmpty()) {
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
                            if (st.band.unknown) "5G · band ?" else "${st.band.rat.label} · ${st.band.name}",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            listOfNotNull(
                                st.band.mhz,
                                "${st.rsrp} dBm",
                                st.sinr?.let { "SINR $it dB" },
                                if (st.band == view.inferred) view.inferredBy else null,
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall.merge(Tnum),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    QualityBar(st, Modifier.width(110.dp))
                }
            }
            if (unknownNr) {
                Text(
                    "HP tidak melaporkan nomor band 5G-nya (umum di 5G NSA). Kunci 1 band 5G (mis. N40) lalu simpan sebagai band dikunci, maka nomornya tampil di sini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            if (onTestSpeed != null && active.isNotEmpty()) {
                OutlinedButton(onClick = onTestSpeed, modifier = Modifier.padding(top = 14.dp).fillMaxWidth()) {
                    Text("Tes kecepatan di band ini")
                }
            }
        }
    }
}

@Composable
private fun BandRow(band: BandId, st: BandStat?, checked: Boolean, best: Boolean, inferred: String?, onCheck: (Boolean) -> Unit) {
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
                Text(band.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (st?.active == true) Badge("Aktif", MaterialTheme.colorScheme.primary)
                if (best) Badge("Terbaik", Green)
            }
            // Menara 5G yang terdeteksi tapi tidak melayani HP diberi tanda supaya tidak dikira band yang dipakai.
            val note = when {
                inferred != null -> inferred
                st != null && band.rat == Rat.G5 && !st.active -> "menara sekitar"
                else -> null
            }
            Text(
                listOfNotNull(band.rat.label, band.mhz, band.duplex, st?.let { "${it.rsrp} dBm" }, note).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall.merge(Tnum),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (st != null) {
            QualityBar(st, Modifier.width(110.dp))
        } else {
            Text(
                "tidak terdeteksi",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(110.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
        }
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
private fun StepsCard(
    sim: String?,
    selected: List<BandId>,
    canSave: Boolean,
    isMediaTek: Boolean,
    onSave: () -> Unit,
    onOpenBandMode: () -> Unit,
    onOpenCellular: (() -> Unit)?,
) {
    val steps = bandModeSteps(selected)
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            if (!isMediaTek) {
                Text("Kunci band tidak tersedia di perangkat ini", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Menu BandMode hanya tersedia di HP berchipset MediaTek. Kamu tetap bisa memantau kualitas band di atas dan mengunci 4G/5G lewat menu Info radio (*#*#4636#*#*).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                if (onOpenCellular != null) {
                    Button(onClick = onOpenCellular, modifier = Modifier.padding(top = 14.dp).fillMaxWidth()) {
                        Text("Buka Info radio")
                    }
                }
                return@Column
            }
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
            if (canSave) {
                OutlinedButton(
                    onClick = onSave,
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.padding(top = 8.dp).fillMaxWidth(),
                ) { Text("Simpan sebagai band dikunci") }
                Text(
                    "Sudah mengatur langsung di BandMode? Centang band yang sama di atas lalu tekan Simpan, agar Amier Monitor bisa menampilkan & mengecek band yang dikunci.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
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
