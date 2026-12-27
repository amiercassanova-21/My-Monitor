package com.amier.monitor

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.CellSignalStrength
import android.telephony.CellSignalStrengthCdma
import android.telephony.CellSignalStrengthGsm
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.CellSignalStrengthTdscdma
import android.telephony.CellSignalStrengthWcdma
import android.telephony.TelephonyManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/** Ping TCP (lama sambungan ke host:port, ms). Bekerja juga lewat VPN, tanpa izin root. Null bila gagal. */
suspend fun tcpPing(target: String, timeoutMs: Int = 2000): Long? = withContext(Dispatchers.IO) {
    val (host, port) = parseHostPort(target) ?: return@withContext null
    try {
        val addr = InetAddress.getByName(host)
        Socket().use { s ->
            val t = System.nanoTime()
            s.connect(InetSocketAddress(addr, port), timeoutMs)
            (System.nanoTime() - t) / 1_000_000
        }
    } catch (e: Exception) {
        null
    }
}

/** Info sinyal & koneksi saat ini. dBm null bila tidak tersedia. */
data class NetInfo(
    val operator: String,
    val cellType: String?,
    val cellDbm: Int?,
    val cellLevel: Int,
    val cellDetail: List<Pair<String, String>>,
    val wifiDbm: Int?,
    val active: String,
    val vpn: Boolean,
    val wifiFreqMhz: Int? = null,
    val wifiLinkMbps: Int? = null,
)

/** Label tipe jaringan seluler dari daftar sinyal Android. */
internal fun cellTypeLabel(nr: CellSignalStrengthNr?, lte: CellSignalStrengthLte?, main: CellSignalStrength?): String? = when {
    nr != null && lte != null -> "5G NSA"
    nr != null -> "5G"
    lte != null -> "4G"
    main is CellSignalStrengthWcdma || main is CellSignalStrengthTdscdma -> "3G"
    main is CellSignalStrengthGsm || main is CellSignalStrengthCdma -> "2G"
    else -> null
}

class NetReader(ctx: Context) {
    private val baseTm = ctx.getSystemService(TelephonyManager::class.java)
    private val cm = ctx.getSystemService(ConnectivityManager::class.java)
    private val wm = ctx.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)

    private fun valid(v: Int) = v != CellInfoUnavailable && v != Int.MIN_VALUE

    private fun dataTm(): TelephonyManager {
        val sub = android.telephony.SubscriptionManager.getDefaultDataSubscriptionId()
        return if (sub != android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            try {
                baseTm.createForSubscriptionId(sub)
            } catch (_: Exception) {
                baseTm
            }
        } else baseTm
    }

    @Suppress("DEPRECATION")
    fun read(): NetInfo {
        val tm = dataTm()
        val strengths: List<CellSignalStrength> = try {
            tm.signalStrength?.cellSignalStrengths ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        val nr = strengths.filterIsInstance<CellSignalStrengthNr>().firstOrNull()
        val lte = strengths.filterIsInstance<CellSignalStrengthLte>().firstOrNull()
        val main: CellSignalStrength? = nr ?: lte ?: strengths.firstOrNull()
        val type = cellTypeLabel(nr, lte, main)
        val detail = ArrayList<Pair<String, String>>()
        if (nr != null) {
            if (valid(nr.ssRsrp)) detail += "SS-RSRP" to "${nr.ssRsrp} dBm"
            if (valid(nr.ssRsrq)) detail += "SS-RSRQ" to "${nr.ssRsrq} dB"
            if (valid(nr.ssSinr)) detail += "SS-SINR" to "${nr.ssSinr} dB"
        }
        if (lte != null) {
            if (valid(lte.rsrp)) detail += "RSRP" to "${lte.rsrp} dBm"
            if (valid(lte.rsrq)) detail += "RSRQ" to "${lte.rsrq} dB"
            if (valid(lte.rssnr)) detail += "SNR" to "${lte.rssnr} dB"
        }
        // Dengan 5G NSA, kekuatan utama tetap LTE (jangkar), sama seperti ikon sinyal HP.
        val ref = lte ?: main
        val dbm = ref?.dbm?.takeIf { valid(it) && it < 0 }

        val wifiCaps = cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) }
            .firstOrNull { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) }
        val wifiInfo = (if (android.os.Build.VERSION.SDK_INT >= 29) wifiCaps?.transportInfo as? android.net.wifi.WifiInfo else null)
            ?: try { wm?.connectionInfo } catch (_: Exception) { null }
        val wifiDbm = wifiCaps?.signalStrength?.takeIf { it in -127..-1 }
            ?: wifiInfo?.rssi?.takeIf { it in -127..-1 }
        val wifiFreq = wifiInfo?.frequency?.takeIf { it > 0 }
        val wifiLink = wifiInfo?.linkSpeed?.takeIf { it > 0 }

        val activeCaps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val active = when {
            activeCaps == null -> "Tidak ada koneksi"
            activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"
            activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Seluler"
            activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Lainnya"
        }
        return NetInfo(
            operator = tm.networkOperatorName?.takeIf { it.isNotBlank() } ?: "—",
            cellType = type,
            cellDbm = dbm,
            cellLevel = ref?.level ?: 0,
            cellDetail = detail,
            wifiDbm = wifiDbm,
            active = active,
            vpn = activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true,
            wifiFreqMhz = if (active == "WiFi" || wifiDbm != null) wifiFreq else null,
            wifiLinkMbps = if (active == "WiFi" || wifiDbm != null) wifiLink else null,
        )
    }

    /** Jaringan aktif untuk dicatat di hasil tes kecepatan. */
    fun activeLabel(): String = read().active

    private companion object {
        const val CellInfoUnavailable = Int.MAX_VALUE
    }
}

/** IP publik & penyedia internet saat ini. */
data class PublicIp(val ip: String, val isp: String, val place: String)

private const val UA = "Mozilla/5.0 (Linux; Android) AmierMonitor"

private fun httpConn(url: String, timeoutMs: Int = 8000): HttpURLConnection =
    (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
        setRequestProperty("User-Agent", UA)
    }

/** GET teks; melempar IOException berisi kode HTTP bila bukan 200. */
private fun getText(url: String): String {
    val c = httpConn(url)
    try {
        val code = c.responseCode
        if (code != 200) throw IOException("HTTP $code")
        return c.inputStream.bufferedReader().use { it.readText() }
    } finally {
        c.disconnect()
    }
}

/** Hasil IP publik: data, atau alasan gagal dari sumber terakhir. */
data class IpResult(val ip: PublicIp?, val error: String?)

/**
 * Ambil IP publik dari beberapa sumber berurutan (cadangan bila satu gagal):
 * Cloudflare /meta (IP + penyedia) → ipwho.is → Cloudflare trace (IP saja). Dipanggil dari thread latar.
 */
fun fetchPublicIp(): IpResult {
    var error = "Tidak ada sumber yang menjawab"
    val sources: List<() -> PublicIp?> = listOf(
        {
            val o = JSONObject(getText("https://speed.cloudflare.com/meta"))
            val ip = o.optString("clientIp")
            if (ip.isBlank()) null
            else PublicIp(
                ip,
                o.optString("asOrganization").ifBlank { "—" },
                listOf(o.optString("city"), o.optString("country")).filter { it.isNotBlank() }.joinToString(", ").ifEmpty { "—" },
            )
        },
        {
            val o = JSONObject(getText("https://ipwho.is/?fields=success,message,ip,city,country,connection"))
            if (!o.optBoolean("success")) throw IOException(o.optString("message").ifBlank { "ditolak" })
            val ip = o.optString("ip")
            if (ip.isBlank()) null
            else {
                val conn = o.optJSONObject("connection")
                val isp = conn?.optString("isp")?.takeIf { it.isNotBlank() } ?: conn?.optString("org")?.takeIf { it.isNotBlank() } ?: "—"
                val place = listOf(o.optString("city"), o.optString("country")).filter { it.isNotBlank() }.joinToString(", ")
                PublicIp(ip, isp, place.ifEmpty { "—" })
            }
        },
        {
            val lines = getText("https://1.1.1.1/cdn-cgi/trace").lines().associate { it.substringBefore('=') to it.substringAfter('=', "") }
            lines["ip"]?.takeIf { it.isNotBlank() }?.let { PublicIp(it, "—", lines["loc"]?.ifBlank { null } ?: "—") }
        },
    )
    for (src in sources) {
        try {
            src()?.let { return IpResult(it, null) }
        } catch (e: Exception) {
            error = e.message ?: e.javaClass.simpleName
        }
    }
    return IpResult(null, error)
}

/**
 * Tes kecepatan ke server Cloudflare (speed.cloudflare.com, endpoint resmi /__down & /__up).
 * Setiap tahap dibatasi ±8 detik agar kuota tidak terkuras; data dikirim/diunduh per potongan.
 */
object SpeedTest {
    private const val HOST = "speed.cloudflare.com"
    private const val PHASE_NANOS = 8_000_000_000L
    private const val DOWN_CHUNK = 25_000_000
    private const val UP_CHUNK = 2_000_000
    private const val UP_MAX = 40_000_000L

    /** Ping: nilai terkecil dari 5 sambungan TCP; null bila semua gagal (tidak menggagalkan tes). */
    suspend fun ping(): Long? = pingWithJitter().first

    /** Ping (terkecil) & jitter (ms) dari 5 sambungan TCP. */
    suspend fun pingWithJitter(): Pair<Long?, Long?> {
        val samples = (1..5).map { tcpPing("$HOST:443") }
        val min = samples.filterNotNull().minOrNull()
        val jitter = pingStats(samples).jitter
        return min to jitter
    }

    /** Label singkat dari URL server unduh. */
    fun serverLabel(url: String): String = when {
        "hetzner" in url -> "Hetzner SG"
        "speedypage" in url -> "SpeedyPage SG"
        "cloudflare" in url -> "Cloudflare"
        else -> try { URL(url).host } catch (_: Exception) { url }
    }

    data class DownloadMeta(val mbps: Double, val server: String)

    /**
     * Server unduh berurutan. Cloudflare membatasi permintaan per IP (HTTP 429), dan IP seluler di Indonesia
     * dipakai bersama banyak pelanggan, jadi bila ditolak pindah ke server paralel Cloudflare lalu server Singapura.
     */
    val DOWNLOAD_SOURCES = listOf(
        "https://$HOST/__down?bytes=$DOWN_CHUNK",
        "https://t1.$HOST/__down?bytes=$DOWN_CHUNK",
        "https://t2.$HOST/__down?bytes=$DOWN_CHUNK",
        "https://sin-speed.hetzner.com/100MB.bin",
        "https://sg.lg.speedypage.com/100MB.test",
    )

    suspend fun download(
        sources: List<String> = DOWNLOAD_SOURCES,
        streams: Int = 2,
        onProgress: (Double) -> Unit,
    ): Double = downloadWithMeta(sources, streams, onProgress).mbps

    /**
     * Unduh selama ±8 detik; [onProgress] menerima Mbps sementara.
     * Koneksi aktif langsung diputus saat coroutine dibatalkan agar tombol "Hentikan" responsif.
     */
    suspend fun downloadWithMeta(
        sources: List<String> = DOWNLOAD_SOURCES,
        streams: Int = 2,
        onProgress: (Double) -> Unit,
    ): DownloadMeta = withContext(Dispatchers.IO) {
        val workerCount = streams.coerceIn(1, sources.size.coerceAtLeast(1))
        val total = java.util.concurrent.atomic.AtomicLong(0L)
        val started = java.util.concurrent.atomic.AtomicBoolean(false)
        val lastProgress = java.util.concurrent.atomic.AtomicLong(System.nanoTime())
        val start = java.util.concurrent.atomic.AtomicLong(System.nanoTime())
        val lastError = java.util.concurrent.atomic.AtomicReference("")
        val usedServer = java.util.concurrent.atomic.AtomicReference("")
        val activeConns = java.util.concurrent.ConcurrentHashMap.newKeySet<HttpURLConnection>()
        val cancelHandle = currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion {
            activeConns.forEach { c -> try { c.disconnect() } catch (_: Exception) {} }
        }

        suspend fun runStream(initialIdx: Int) {
            val buf = ByteArray(64 * 1024)
            var idx = initialIdx % sources.size
            var tried = 0
            while (!started.get() || System.nanoTime() - start.get() < PHASE_NANOS) {
                currentCoroutineContext().ensureActive()
                val curUrl = sources[idx]
                val failure: String? = try {
                    val c = httpConn(curUrl, 10_000)
                    activeConns += c
                    try {
                        val code = c.responseCode
                        if (code != 200) {
                            "HTTP $code"
                        } else {
                            c.inputStream.use { input ->
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    val now = System.nanoTime()
                                    if (started.compareAndSet(false, true)) {
                                        start.set(now)
                                        lastProgress.set(now)
                                        usedServer.set(serverLabel(curUrl))
                                    }
                                    val curTotal = total.addAndGet(n.toLong())
                                    val prev = lastProgress.get()
                                    if (now - prev > 250_000_000L && lastProgress.compareAndSet(prev, now)) {
                                        onProgress(mbps(curTotal, now - start.get()))
                                    }
                                    if (now - start.get() > PHASE_NANOS) break
                                }
                            }
                            null
                        }
                    } finally {
                        activeConns -= c
                        try { c.disconnect() } catch (_: Exception) {}
                    }
                } catch (e: IOException) {
                    currentCoroutineContext().ensureActive()
                    e.message ?: e.javaClass.simpleName
                }
                if (failure != null) {
                    lastError.set(failure)
                    tried++
                    if (tried >= sources.size) break
                    idx = (idx + 1) % sources.size
                }
            }
        }

        try {
            coroutineScope {
                val jobs = (0 until workerCount).map { i -> launch { runStream(i) } }
                jobs.forEach { it.join() }
            }
        } finally {
            cancelHandle?.dispose()
            activeConns.forEach { c -> try { c.disconnect() } catch (_: Exception) {} }
        }
        val measured = total.get()
        if (measured <= 0L) throw IOException("Unduh: semua server gagal (${lastError.get().ifBlank { "tidak terhubung" }})")
        DownloadMeta(mbps(measured, System.nanoTime() - start.get()), usedServer.get())
    }

    /** Unggah selama ±8 detik (maks. 40 MB) per potongan 2 MB; [onProgress] menerima Mbps sementara. */
    suspend fun upload(onProgress: (Double) -> Unit): Double = withContext(Dispatchers.IO) {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        val start = System.nanoTime()
        var lastError = ""
        val activeConn = java.util.concurrent.atomic.AtomicReference<HttpURLConnection?>(null)
        val cancelHandle = currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion {
            try { activeConn.get()?.disconnect() } catch (_: Exception) {}
        }
        try {
            while (System.nanoTime() - start < PHASE_NANOS && total < UP_MAX) {
                coroutineContext.ensureActive()
                val c = httpConn("https://$HOST/__up?bytes=$UP_CHUNK", 15_000)
                activeConn.set(c)
                try {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.setFixedLengthStreamingMode(UP_CHUNK)
                    c.setRequestProperty("Content-Type", "application/octet-stream")
                    c.outputStream.use { out ->
                        var left = UP_CHUNK
                        while (left > 0) {
                            coroutineContext.ensureActive()
                            val n = minOf(left, buf.size)
                            out.write(buf, 0, n)
                            left -= n
                        }
                    }
                    val code = c.responseCode
                    if (code != 200) throw IOException("Unggah: HTTP $code")
                    total += UP_CHUNK
                    onProgress(mbps(total, System.nanoTime() - start))
                } catch (e: IOException) {
                    coroutineContext.ensureActive()
                    lastError = e.message ?: e.javaClass.simpleName
                    if (total > 0L) break // pertahankan hasil terukur bila gagal di tengah jalan
                    throw e
                } finally {
                    activeConn.compareAndSet(c, null)
                    try { c.disconnect() } catch (_: Exception) {}
                }
            }
        } finally {
            cancelHandle?.dispose()
        }
        if (total <= 0L && lastError.isNotBlank()) throw IOException(lastError)
        mbps(total, System.nanoTime() - start)
    }
}

// ───────────────────────────── Sinyal semua SIM ─────────────────────────────

/** Sinyal satu SIM. isData = SIM yang dipakai data seluler. */
data class SimInfo(val slot: Int, val operator: String, val type: String?, val dbm: Int?, val level: Int, val isData: Boolean)

/** Membaca sinyal semua SIM aktif. Butuh izin READ_PHONE_STATE (melempar SecurityException bila belum ada). */
class SimReader(ctx: Context) {
    private val tm = ctx.getSystemService(TelephonyManager::class.java)
    private val sm = ctx.getSystemService(android.telephony.SubscriptionManager::class.java)

    private fun valid(v: Int) = v != Int.MAX_VALUE && v != Int.MIN_VALUE

    @android.annotation.SuppressLint("MissingPermission")
    fun read(): List<SimInfo> {
        val dataSub = android.telephony.SubscriptionManager.getDefaultDataSubscriptionId()
        val subs = sm.activeSubscriptionInfoList ?: return emptyList()
        return subs.map { info ->
            val t = tm.createForSubscriptionId(info.subscriptionId)
            val strengths = try {
                t.signalStrength?.cellSignalStrengths ?: emptyList()
            } catch (e: Exception) {
                emptyList()
            }
            val nr = strengths.filterIsInstance<CellSignalStrengthNr>().firstOrNull()
            val lte = strengths.filterIsInstance<CellSignalStrengthLte>().firstOrNull()
            val main: CellSignalStrength? = lte ?: nr ?: strengths.firstOrNull()
            SimInfo(
                slot = info.simSlotIndex + 1,
                operator = t.networkOperatorName?.takeIf { it.isNotBlank() } ?: info.carrierName?.toString() ?: "—",
                type = cellTypeLabel(nr, lte, main),
                dbm = main?.dbm?.takeIf { valid(it) && it < 0 },
                level = main?.level ?: 0,
                isData = info.subscriptionId == dataSub,
            )
        }.sortedBy { it.slot }
    }
}
