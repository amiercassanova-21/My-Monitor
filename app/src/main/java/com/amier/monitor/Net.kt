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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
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
)

class NetReader(ctx: Context) {
    private val tm = ctx.getSystemService(TelephonyManager::class.java)
    private val cm = ctx.getSystemService(ConnectivityManager::class.java)

    private fun valid(v: Int) = v != CellInfoUnavailable && v != Int.MIN_VALUE

    fun read(): NetInfo {
        val strengths: List<CellSignalStrength> = try {
            tm.signalStrength?.cellSignalStrengths ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        val nr = strengths.filterIsInstance<CellSignalStrengthNr>().firstOrNull()
        val lte = strengths.filterIsInstance<CellSignalStrengthLte>().firstOrNull()
        val main: CellSignalStrength? = nr ?: lte ?: strengths.firstOrNull()
        val type = when {
            nr != null && lte != null -> "5G NSA"
            nr != null -> "5G"
            lte != null -> "4G"
            main is CellSignalStrengthWcdma || main is CellSignalStrengthTdscdma -> "3G"
            main is CellSignalStrengthGsm || main is CellSignalStrengthCdma -> "2G"
            else -> null
        }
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

        @Suppress("DEPRECATION")
        val wifiCaps = cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) }
            .firstOrNull { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) }
        val wifiDbm = wifiCaps?.signalStrength?.takeIf { it in -127..-1 }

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

/** Ambil IP publik dari ipwho.is (gratis, tanpa kunci). Dipanggil dari thread latar; null bila gagal. */
fun fetchPublicIp(): PublicIp? = try {
    val c = URL("https://ipwho.is/?fields=success,ip,city,country,connection").openConnection() as HttpURLConnection
    c.connectTimeout = 8000
    c.readTimeout = 8000
    val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    c.disconnect()
    if (!o.optBoolean("success")) null
    else {
        val conn = o.optJSONObject("connection")
        val isp = conn?.optString("isp")?.takeIf { it.isNotBlank() } ?: conn?.optString("org") ?: "—"
        val place = listOf(o.optString("city"), o.optString("country")).filter { it.isNotBlank() }.joinToString(", ")
        PublicIp(o.optString("ip"), isp, place.ifEmpty { "—" })
    }
} catch (e: Exception) {
    null
}

/** Tes kecepatan ke server Cloudflare. Setiap tahap dibatasi waktu agar kuota tidak terkuras. */
object SpeedTest {
    private const val HOST = "speed.cloudflare.com"
    private const val PHASE_NANOS = 8_000_000_000L

    /** Ping: nilai terkecil dari 5 sambungan TCP. */
    suspend fun ping(): Long? {
        val all = (1..5).mapNotNull { tcpPing("$HOST:443") }
        return all.minOrNull()
    }

    /** Unduh selama ±8 detik; [onProgress] menerima Mbps sementara. */
    suspend fun download(onProgress: (Double) -> Unit): Double = withContext(Dispatchers.IO) {
        val c = URL("https://$HOST/__down?bytes=200000000").openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        val buf = ByteArray(64 * 1024)
        var total = 0L
        val start = System.nanoTime()
        var last = start
        try {
            c.inputStream.use { input ->
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    val now = System.nanoTime()
                    if (now - last > 250_000_000L) { onProgress(mbps(total, now - start)); last = now }
                    if (now - start > PHASE_NANOS) break
                }
            }
        } finally {
            c.disconnect()
        }
        mbps(total, System.nanoTime() - start)
    }

    /** Unggah selama ±8 detik (maks. 50 MB); [onProgress] menerima Mbps sementara. */
    suspend fun upload(onProgress: (Double) -> Unit): Double = withContext(Dispatchers.IO) {
        val c = URL("https://$HOST/__up").openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.requestMethod = "POST"
        c.doOutput = true
        c.setChunkedStreamingMode(64 * 1024)
        c.setRequestProperty("Content-Type", "application/octet-stream")
        val buf = ByteArray(64 * 1024)
        var total = 0L
        val start = System.nanoTime()
        var last = start
        try {
            c.outputStream.use { out ->
                while (total < 50_000_000L) {
                    coroutineContext.ensureActive()
                    out.write(buf)
                    total += buf.size
                    val now = System.nanoTime()
                    if (now - last > 250_000_000L) { onProgress(mbps(total, now - start)); last = now }
                    if (now - start > PHASE_NANOS) break
                }
            }
            val elapsed = System.nanoTime() - start
            c.responseCode
            mbps(total, elapsed)
        } finally {
            c.disconnect()
        }
    }
}
