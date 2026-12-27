package com.amier.monitor

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telephony.CellInfo
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellSignalStrengthNr
import android.telephony.CellIdentityNr
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import kotlin.math.sqrt

// ───────────────────────────── Data band (murni, bisa dites tanpa HP) ─────────────────────────────

/** Jenis jaringan. Hanya 4G & 5G yang dinilai kualitasnya. */
enum class Rat(val label: String, val title: String) {
    G4("4G", "4G (LTE)"),
    G5("5G", "5G (NR)"),
}

/** Satu band seluler, mis. 4G B3 atau 5G n40. */
data class BandId(val rat: Rat, val num: Int) {
    /** Nama umum: "B3" untuk 4G, "n40" untuk 5G. */
    val name: String get() = if (rat == Rat.G5) (if (num == 0) "n?" else "n$num") else "B$num"

    /** num 0 = band 5G aktif yang nomornya tidak dilaporkan HP (5G NSA). */
    val unknown: Boolean get() = num == 0

    /** Nama yang sama persis dengan layar BandMode MediaTek: FDD3 / TDD40 / N40. */
    val emLabel: String get() = when (rat) {
        Rat.G5 -> "N$num"
        Rat.G4 -> if (num in LTE_TDD) "TDD$num" else "FDD$num"
    }

    /** Frekuensi kira-kira, mis. "1800 MHz". */
    val mhz: String? get() = (if (rat == Rat.G5) NR_MHZ[num] else LTE_MHZ[num])?.let { "$it MHz" }

    /** FDD atau TDD. */
    val duplex: String get() = if (num in (if (rat == Rat.G5) NR_TDD else LTE_TDD)) "TDD" else "FDD"
}

private val LTE_TDD = setOf(33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 43, 44, 45, 46, 47, 48)
private val NR_TDD = setOf(34, 38, 39, 40, 41, 46, 47, 48, 50, 51, 53, 77, 78, 79)

private val LTE_MHZ = mapOf(
    1 to 2100, 2 to 1900, 3 to 1800, 4 to 1700, 5 to 850, 7 to 2600, 8 to 900, 12 to 700, 13 to 700,
    17 to 700, 18 to 850, 19 to 850, 20 to 800, 25 to 1900, 26 to 850, 28 to 700, 32 to 1500,
    38 to 2600, 39 to 1900, 40 to 2300, 41 to 2500, 42 to 3500, 48 to 3600, 66 to 1700,
)
private val NR_MHZ = LTE_MHZ + mapOf(75 to 1500, 77 to 3700, 78 to 3500, 79 to 4700)

/** Rentang EARFCN unduh (3GPP TS 36.101) → nomor band LTE. Dipakai bila HP tidak melaporkan band langsung. */
private val EARFCN_DL = listOf(
    1 to 0..599, 2 to 600..1199, 3 to 1200..1949, 4 to 1950..2399, 5 to 2400..2649, 7 to 2750..3449,
    8 to 3450..3799, 12 to 5010..5179, 13 to 5180..5279, 17 to 5730..5849, 18 to 5850..5999,
    19 to 6000..6149, 20 to 6150..6449, 25 to 8040..8689, 26 to 8690..9039, 28 to 9210..9659,
    32 to 9920..10359, 38 to 37750..38249, 39 to 38250..38649, 40 to 38650..39649, 41 to 39650..41589,
    42 to 41590..43589, 48 to 55240..56739, 66 to 66436..67335,
)

fun lteBandOfEarfcn(earfcn: Int): Int? = EARFCN_DL.firstOrNull { earfcn in it.second }?.first

/** Rentang NR-ARFCN unduh (3GPP TS 38.104) → nomor band 5G umum. Dipakai bila HP tidak mengisi CellIdentityNr.bands. */
private val NR_ARFCN_DL = listOf(
    1 to 422000..434000,
    3 to 361000..376000,
    5 to 173800..178800,
    7 to 524000..538000,
    8 to 185000..192000,
    20 to 158200..164200,
    28 to 151600..160600,
    40 to 460000..480000,
    41 to 499200..537999,
    78 to 620000..653333,
    77 to 620000..680000,
    79 to 693334..733333,
)

fun nrBandOfArfcn(nrarfcn: Int): Int? = NR_ARFCN_DL.firstOrNull { nrarfcn in it.second }?.first

/** Band yang ada di menu BandMode (sesuai band yang didukung HP, Xiaomi 14T Pro / MediaTek). */
val SUPPORTED_BANDS: List<BandId> =
    listOf(1, 2, 3, 4, 5, 7, 8, 12, 13, 17, 18, 19, 20, 25, 26, 28, 32, 38, 39, 40, 41, 42, 48, 66).map { BandId(Rat.G4, it) } +
        listOf(1, 2, 3, 5, 7, 8, 12, 20, 25, 26, 28, 38, 40, 41, 48, 66, 75, 77, 78).map { BandId(Rat.G5, it) }

/** Kualitas band untuk bar warna: hijau / kuning / merah. */
enum class BandLevel(val label: String) { GOOD("Stabil"), MID("Lumayan"), BAD("Kacau") }

fun bandLevel(score: Int): BandLevel = when {
    score >= 65 -> BandLevel.GOOD
    score >= 40 -> BandLevel.MID
    else -> BandLevel.BAD
}

/** Satu pengukuran sel: RSRP (dBm), SINR (dB, boleh null), RSRQ (dB, boleh null). */
data class BandSample(val rsrp: Int, val sinr: Int? = null, val rsrq: Int? = null)

/** Pengamatan satu sel dari HP. registered = sel yang sedang dipakai. inferred = nomor band ditebak (5G NSA). */
data class CellObs(val band: BandId, val registered: Boolean, val sample: BandSample, val inferred: Boolean = false)

/** Hasil penilaian satu band. score 0..100; samples = jumlah pengukuran (kestabilan dinilai mulai 3). */
data class BandStat(
    val band: BandId,
    val active: Boolean,
    val rsrp: Int,
    val sinr: Int?,
    val score: Int,
    val samples: Int,
    val inferred: Boolean = false,
) {
    val level: BandLevel get() = bandLevel(score)
    val measuring: Boolean get() = samples < BandTracker.MIN_STABLE
}

private fun frac(v: Double, worst: Double, best: Double) = ((v - worst) / (best - worst)).coerceIn(0.0, 1.0)

/**
 * Skor 0..100 dari riwayat pengukuran satu band:
 * kekuatan (RSRP -120..-80 dBm), kualitas (SINR -5..20 dB, atau RSRQ -20..-6 dB), dan
 * kestabilan (simpangan RSRP; 0 dB = stabil, 8 dB atau lebih = kacau) setelah ada 3 pengukuran.
 */
fun bandScore(history: List<BandSample>): Int {
    if (history.isEmpty()) return 0
    val rsrps = history.map { it.rsrp.toDouble() }
    val avg = rsrps.average()
    val strength = frac(avg, -120.0, -80.0)
    val sinrs = history.mapNotNull { it.sinr }
    val rsrqs = history.mapNotNull { it.rsrq }
    val quality = when {
        sinrs.isNotEmpty() -> frac(sinrs.average(), -5.0, 20.0)
        rsrqs.isNotEmpty() -> frac(rsrqs.average(), -20.0, -6.0)
        else -> strength
    }
    val s = if (history.size >= BandTracker.MIN_STABLE) {
        val sd = sqrt(rsrps.map { (it - avg) * (it - avg) }.average())
        val stability = 1 - (sd / 8.0).coerceIn(0.0, 1.0)
        0.45 * strength + 0.30 * quality + 0.25 * stability
    } else {
        0.55 * strength + 0.45 * quality
    }
    return (s * 100).toInt().coerceIn(0, 100)
}

/** Menyimpan pengukuran terakhir per band (default 30 = ±1 menit bila dibaca tiap 2 detik). */
class BandTracker(private val keep: Int = 30) {
    private val history = LinkedHashMap<BandId, ArrayDeque<BandSample>>()
    private val active = HashSet<BandId>()
    private val inferredActive = HashSet<BandId>()
    private val lastSeen = HashMap<BandId, Int>()
    private var round = 0

    /** Tambah satu putaran pembacaan. Sel terdaftar didahulukan; band yang hilang 15 putaran dibuang. */
    fun add(cells: List<CellObs>) {
        round++
        active.clear()
        inferredActive.clear()
        cells.groupBy { it.band }.forEach { (band, list) ->
            val best = list.filter { it.registered }.maxByOrNull { it.sample.rsrp } ?: list.maxBy { it.sample.rsrp }
            val q = history.getOrPut(band) { ArrayDeque() }
            q.addLast(best.sample)
            while (q.size > keep) q.removeFirst()
            lastSeen[band] = round
            val reg = list.filter { it.registered }
            if (reg.isNotEmpty()) {
                active += band
                if (reg.all { it.inferred }) inferredActive += band
            }
        }
        val stale = lastSeen.filterValues { round - it > 15 }.keys
        stale.forEach { history.remove(it); lastSeen.remove(it) }
    }

    /** Semua band terlihat, urut skor tertinggi. */
    fun stats(): List<BandStat> = history.map { (band, q) ->
        val last = q.last()
        BandStat(band, band in active, last.rsrp, last.sinr, bandScore(q), q.size, inferred = band in inferredActive)
    }.sortedByDescending { it.score }

    companion object {
        const val MIN_STABLE = 3
    }
}

/**
 * Rekomendasi "Pilih yang terbaik": band 4G terbaik SELALU ikut (jangkar untuk 5G NSA, walau nilainya merah),
 * ditambah band 5G yang TERBUKTI dipakai HP (Aktif) bila nilainya minimal "Lumayan".
 * Menara 5G sekitar yang tidak melayani HP tidak direkomendasikan (di 5G NSA bisa membuat 5G hilang).
 */
fun bestPerRat(stats: List<BandStat>): Set<BandId> {
    val lte = stats.filter { it.band.rat == Rat.G4 }.maxByOrNull { it.score }?.band
    val nr = stats.filter { it.band.rat == Rat.G5 && it.active && !it.band.unknown }
        .maxByOrNull { it.score }?.takeIf { it.score >= 40 }?.band
    return setOfNotNull(lte, nr)
}

/** Ada band 5G dipilih tanpa satu pun band 4G (5G bisa hilang karena tidak ada jangkar). */
fun missingAnchor(selected: Collection<BandId>): Boolean =
    selected.any { it.rat == Rat.G5 } && selected.none { it.rat == Rat.G4 }

/** Simpan pilihan band sebagai teks, mis. "4:3,5:1". */
fun encodeBands(bands: Collection<BandId>): String =
    bands.sortedWith(compareBy({ it.rat }, { it.num })).joinToString(",") { "${it.rat.label.first()}:${it.num}" }

fun decodeBands(s: String): Set<BandId> = s.split(',').mapNotNull { part ->
    val (r, n) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
    val rat = when (r) { "4" -> Rat.G4; "5" -> Rat.G5; else -> return@mapNotNull null }
    n.toIntOrNull()?.let { BandId(rat, it) }
}.toSet()

/** Hasil cek apakah band aktif sesuai pilihan yang dikunci. */
sealed interface LockCheck {
    /** Belum bisa dicek (band aktif belum terbaca / jenis jaringannya tidak dikunci). */
    data object Unknown : LockCheck
    data class Ok(val active: List<BandId>) : LockCheck
    data class NotApplied(val active: List<BandId>) : LockCheck
}

/**
 * Bandingkan band aktif yang benar-benar dilaporkan modem dengan pilihan yang dikunci.
 * Band tebakan (inferred / 5G NSA tanpa nomor band) tidak dihitung agar tidak memicu "Lock berhasil" palsu.
 */
fun lockCheck(locked: Set<BandId>, stats: List<BandStat>): LockCheck {
    if (locked.isEmpty()) return LockCheck.Unknown
    val rats = locked.map { it.rat }.toSet()
    val active = stats.filter { it.active && !it.band.unknown && !it.inferred && it.band.rat in rats }.map { it.band }
    if (active.isEmpty()) return LockCheck.Unknown
    return if (active.all { it in locked }) LockCheck.Ok(active) else LockCheck.NotApplied(active.filter { it !in locked })
}

/** Petunjuk centang di layar BandMode, mis. "LTE Mode: FDD3, TDD40" dan "NR Mode: N40". */
fun bandModeSteps(selected: Collection<BandId>): List<String> {
    val lte = selected.filter { it.rat == Rat.G4 }.sortedBy { it.num }
    val nr = selected.filter { it.rat == Rat.G5 }.sortedBy { it.num }
    return listOfNotNull(
        lte.takeIf { it.isNotEmpty() }?.let { "LTE Mode (4G): " + it.joinToString(", ") { b -> b.emLabel } },
        if (nr.isNotEmpty()) "NR Mode (5G): " + nr.joinToString(", ") { b -> b.emLabel }
        else if (lte.isNotEmpty()) "NR Mode (5G): biarkan semua tercentang" else null,
    )
}

// ───────────────────────────── Pembaca sel dari HP ─────────────────────────────

/**
 * Hasil satu pembacaan. nrUnreported = sinyal 5G aktif yang nomor bandnya tidak dilaporkan HP (5G NSA), null bila tidak ada.
 * nrPresent = ada sinyal 5G aktif sama sekali.
 */
data class BandRead(val cells: List<CellObs>, val nrUnreported: BandSample?, val nrPresent: Boolean)

/**
 * Tambahkan sinyal 5G NSA (band tidak dilaporkan) sebagai sel aktif. Bila band 5G yang dikunci hanya satu,
 * HP diasumsikan memakai band itu (ditandai inferred = true agar tidak memalsukan status Lock berhasil).
 */
fun withNsa(read: BandRead, locked: Set<BandId>): List<CellObs> {
    val s = read.nrUnreported ?: return read.cells
    val band = nsaGuess(read, locked)?.band ?: BandId(Rat.G5, 0)
    return read.cells + CellObs(band, true, s, inferred = true)
}

/** Tebakan band 5G NSA yang dipakai HP beserta asalnya. */
data class NsaGuess(val band: BandId, val source: String)

/**
 * Menebak band 5G NSA yang tidak dilaporkan HP:
 * 1) satu-satunya band 5G yang dikunci → kemungkinan band itu;
 * 2) sinyalnya sama (selisih ≤ 1 dB) dengan tepat satu band menara 5G yang terdeteksi → kemungkinan besar band itu.
 */
fun nsaGuess(read: BandRead, locked: Set<BandId>): NsaGuess? {
    val s = read.nrUnreported ?: return null
    locked.filter { it.rat == Rat.G5 }.singleOrNull()?.let { return NsaGuess(it, "dari band dikunci") }
    val match = read.cells
        .filter { it.band.rat == Rat.G5 && !it.registered && kotlin.math.abs(it.sample.rsrp - s.rsrp) <= 1 }
        .map { it.band }
        .distinct()
    return match.singleOrNull()?.let { NsaGuess(it, "cocok dengan sinyal 5G aktif") }
}

/**
 * Format band aktif untuk kartu Sinyal & widget, mendukung Carrier Aggregation (4G+ B3+B1).
 * Null bila belum ada band aktif terbaca.
 */
fun formatActiveBands(stats: List<BandStat>): String? {
    val active = stats.filter { it.active }
    if (active.isEmpty()) return null
    val parts = ArrayList<String>()
    val nr = active.filter { it.band.rat == Rat.G5 }.sortedBy { it.band.num }
    if (nr.isNotEmpty()) {
        val label = nr.joinToString("+") { if (it.band.unknown) "band ?" else it.band.name }
        parts += "5G $label"
    }
    val lte = active.filter { it.band.rat == Rat.G4 }.sortedBy { it.band.num }
    if (lte.isNotEmpty()) {
        val prefix = if (lte.size > 1) "4G+" else "4G"
        parts += "$prefix ${lte.joinToString("+") { it.band.name }}"
    }
    return parts.joinToString(" · ").ifEmpty { null }
}

/** true bila paket MediaTek EngineerMode terpasang di HP ini. */
fun hasMediaTekEngineerMode(ctx: Context): Boolean = try {
    ctx.packageManager.getPackageInfo("com.mediatek.engineermode", 0)
    true
} catch (_: Exception) {
    false
}

class BandReader(private val ctx: Context) {
    private val baseTm = ctx.getSystemService(TelephonyManager::class.java)

    private fun ok(v: Int) = v != CellInfo.UNAVAILABLE && v != Int.MIN_VALUE

    /** TelephonyManager untuk SIM data aktif (mencegah sel dual-SIM tercampur). */
    private fun dataTm(): TelephonyManager {
        val sub = SubscriptionManager.getDefaultDataSubscriptionId()
        return if (sub != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            try {
                baseTm.createForSubscriptionId(sub)
            } catch (_: Exception) {
                baseTm
            }
        } else {
            baseTm
        }
    }

    /** Slot SIM data aktif, mis. "SIM 1". */
    fun dataSim(): String? {
        val sub = SubscriptionManager.getDefaultDataSubscriptionId()
        if (sub == SubscriptionManager.INVALID_SUBSCRIPTION_ID) return null
        val slot = SubscriptionManager.getSlotIndex(sub)
        return if (slot >= 0) "SIM ${slot + 1}" else null
    }

    /** Membaca sel 4G/5G secara segar (menunggu callback modem hingga [timeoutMs], fallback ke cache). */
    @SuppressLint("MissingPermission")
    fun readFresh(timeoutMs: Long = 2500L): BandRead {
        val tm = dataTm()
        if (Build.VERSION.SDK_INT >= 29) {
            val latch = java.util.concurrent.CountDownLatch(1)
            var freshInfos: List<CellInfo>? = null
            val exec = java.util.concurrent.Executors.newSingleThreadExecutor()
            try {
                tm.requestCellInfoUpdate(exec, object : TelephonyManager.CellInfoCallback() {
                    override fun onCellInfo(cellInfo: MutableList<CellInfo>) {
                        freshInfos = cellInfo
                        latch.countDown()
                    }

                    override fun onError(errorCode: Int, detail: Throwable?) {
                        latch.countDown()
                    }
                })
                latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (_: Exception) {
            } finally {
                exec.shutdown()
            }
            if (freshInfos != null) return parse(tm, freshInfos!!)
        }
        return parse(tm, tm.allCellInfo ?: emptyList())
    }

    /** Membaca sel 4G/5G di sekitar. Melempar SecurityException bila izin lokasi belum ada. */
    @SuppressLint("MissingPermission")
    fun read(): BandRead {
        val tm = dataTm()
        val infos: List<CellInfo> = tm.allCellInfo ?: emptyList()
        // Minta data baru untuk putaran berikutnya (allCellInfo bisa berupa cache).
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                tm.requestCellInfoUpdate(ctx.mainExecutor, object : TelephonyManager.CellInfoCallback() {
                    override fun onCellInfo(cellInfo: MutableList<CellInfo>) {}
                })
            } catch (_: Exception) {
            }
        }
        return parse(tm, infos)
    }

    private fun parse(tm: TelephonyManager, infos: List<CellInfo>): BandRead {
        val out = ArrayList<CellObs>()
        var nrUnreported: BandSample? = null
        for (c in infos) {
            when (c) {
                is CellInfoLte -> {
                    val id = c.cellIdentity
                    val s = c.cellSignalStrength
                    if (!ok(s.rsrp)) continue
                    val band = (if (Build.VERSION.SDK_INT >= 30) id.bands.firstOrNull() else null)
                        ?: id.earfcn.takeIf(::ok)?.let(::lteBandOfEarfcn)
                        ?: continue
                    out += CellObs(
                        BandId(Rat.G4, band),
                        c.isRegistered,
                        BandSample(s.rsrp, s.rssnr.takeIf { ok(it) && it in -20..40 }, s.rsrq.takeIf { ok(it) && it in -34..3 }),
                    )
                }
                is CellInfoNr -> {
                    val s = c.cellSignalStrength as? CellSignalStrengthNr ?: continue
                    if (!ok(s.ssRsrp)) continue
                    val id = c.cellIdentity as? CellIdentityNr
                    val band = (if (Build.VERSION.SDK_INT >= 30) id?.bands?.firstOrNull() else null)
                        ?: id?.nrarfcn?.takeIf(::ok)?.let(::nrBandOfArfcn)
                    if (band == null) {
                        if (c.isRegistered) nrUnreported = nrSample(s)
                        continue
                    }
                    out += CellObs(
                        BandId(Rat.G5, band),
                        c.isRegistered,
                        nrSample(s),
                    )
                }
            }
        }
        // 5G NSA: sel 5G aktif sering tidak masuk daftar sel; ambil sinyalnya dari kekuatan sinyal HP.
        val nrActive = out.any { it.band.rat == Rat.G5 && it.registered }
        if (!nrActive && nrUnreported == null) {
            val nr = try {
                tm.signalStrength?.cellSignalStrengths?.filterIsInstance<CellSignalStrengthNr>()?.firstOrNull { ok(it.ssRsrp) }
            } catch (_: Exception) {
                null
            }
            if (nr != null) nrUnreported = nrSample(nr)
        }
        return BandRead(out, nrUnreported, nrActive || nrUnreported != null)
    }

    private fun nrSample(s: CellSignalStrengthNr) =
        BandSample(s.ssRsrp, s.ssSinr.takeIf { ok(it) && it in -23..40 }, s.ssRsrq.takeIf { ok(it) && it in -43..20 })
}
