package com.amier.monitor

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Rilis terbaru di GitHub. [apkUrl] null bila rilis tidak punya file APK. */
data class Release(val build: Int, val title: String, val pageUrl: String, val apkUrl: String?)

object UpdateChecker {
    const val REPO = "amiercassanova-21/My-Monitor"
    const val RELEASES_URL = "https://github.com/$REPO/releases"
    private const val INTERVAL_MS = 6 * 60 * 60 * 1000L

    /** Ambil rilis terbaru. Dipanggil dari thread latar; null bila gagal (tanpa internet, dsb.). */
    fun latest(): Release? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            parse(body)
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun parse(json: String): Release? {
        val o = JSONObject(json)
        val build = buildNumberOf(o.optString("tag_name")) ?: return null
        val assets = o.optJSONArray("assets")
        var apk: String? = null
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val url = assets.getJSONObject(i).optString("browser_download_url")
                if (url.startsWith("https://") && url.endsWith(".apk")) { apk = url; break }
            }
        }
        return Release(build, o.optString("name"), o.optString("html_url", RELEASES_URL), apk)
    }

    /** Rilis yang lebih baru dari aplikasi ini, atau null. Cek otomatis paling sering tiap 6 jam kecuali [force]. */
    fun newer(prefs: Prefs, force: Boolean = false): Release? {
        val now = System.currentTimeMillis()
        if (!force && now - prefs.lastUpdateCheck < INTERVAL_MS) return null
        val r = latest() ?: return null
        prefs.lastUpdateCheck = now
        return r.takeIf { it.build > BuildConfig.BUILD_NUMBER }
    }
}

/** Catatan perubahan per versi (terbaru di atas). */
val CHANGELOG: List<Pair<String, List<String>>> = listOf(
    "1.6.3" to listOf(
        "Lock band: cegah false positive \"Lock berhasil\" pada 5G NSA, filter SIM data aktif, fallback NR-ARFCN 5G, refresh segar widget Band aktif, dan pintasan tes kecepatan per band",
        "Jaringan: auto-refresh IP publik saat ganti jaringan/VPN, info frekuensi & link speed WiFi, tampilan lonjakan ping, log 20 perpindahan band, kursor grafik kecepatan stabil, dan riwayat sinyal 24 jam / 7 hari",
        "Riwayat & tes kecepatan: dialog rincian harian per aplikasi, simpan jitter & server tes, hapus riwayat tes, tahan rotasi layar, dan batal instan",
        "Hemat baterai saat layar mati, tombol cepat \"Abaikan\" di notifikasi aplikasi boros, sisa kuota di gambar bagikan, dan cadangkan/pulihkan setelan JSON",
    ),
    "1.6.2" to listOf(
        "Perbaikan Riwayat: mengetuk batang tanggal (termasuk hari ini) kini memperbarui daftar & total per aplikasi",
        "Perbaikan stabilitas & akurasi: notifikasi selalu di atas, tes kecepatan paralel, ping gagal tidak lagi tampil 0 ms, speed meter melayang, dan daftar abaikan aplikasi",
    ),
    "1.6.1" to listOf(
        "Notifikasi kecepatan selalu di urutan atas, tidak lagi bertukar posisi dengan notifikasi lain",
        "Sakelar \"Notifikasi selalu di atas\" di Pengaturan → Notifikasi",
    ),
    "1.6.0" to listOf(
        "Grafik kecepatan 60 detik & riwayat sinyal 24 jam kini interaktif (sentuh untuk melihat detail)",
        "Cari aplikasi & filter cepat (Semua / Seluler / WiFi / Latar belakang) di tab Riwayat",
        "Log perpindahan band & deteksi 4G+ (Carrier Aggregation), plus tombol refresh di widget Band aktif",
        "Preset host ping cepat, penanda lonjakan ping, dan sembunyikan/tampilkan IP publik",
        "Kustomisasi speed meter melayang: mode ringkas, tampilkan ping, & auto-hide saat idle",
        "Jam hening notifikasi peringatan & daftar abaikan aplikasi boros",
        "Optimasi layanan, responsivitas UI, tes kecepatan paralel, dan ukuran APK lebih kecil (R8)",
    ),
    "1.5.0" to listOf(
        "Tes kecepatan mencatat band aktif + perbandingan rata-rata kecepatan per band",
        "Kualitas koneksi: ping, jitter, dan packet loss dengan penilaian & penjelasan",
        "Kartu sinyal SIM kedua di tab Jaringan",
        "Widget layar utama \"Band aktif\"",
    ),
    "1.4.3" to listOf(
        "Band 5G NSA ditebak dari menara yang sinyalnya cocok, jadi rekomendasi 5G muncul tanpa harus dikunci dulu",
        "Kartu Sinyal seluler menampilkan band aktif (mis. 5G n40 · 4G B3)",
        "Arti tiap angka sinyal (RSRP, RSRQ, SNR/SINR) + penilaian Bagus/Sedang/Lemah",
        "Panduan ⓘ: kenapa angka minus, cara mengukur, dan batas normalnya",
    ),
    "1.4.2" to listOf(
        "Lock band: semua band yang didukung HP bisa dipilih (termasuk yang tidak terdeteksi)",
        "Tombol \"Simpan sebagai band dikunci\" untuk lock yang diatur langsung di BandMode",
        "Band 5G aktif tampil dengan bar kualitas; nomornya diketahui dari band 5G yang dikunci",
        "Rekomendasi 5G hanya dari band yang benar-benar dipakai HP + peringatan \"5G hilang setelah lock\"",
    ),
    "1.4.1" to listOf(
        "Lock band: \"Pilih yang terbaik\" selalu menyertakan 1 band 4G sebagai jangkar",
        "Peringatan bila hanya band 5G yang dicentang",
        "Pilihan band disimpan & dicek otomatis: \"Lock berhasil\" atau \"Belum diterapkan\"",
        "Petunjuk BandMode lebih jelas",
    ),
    "1.4.0" to listOf(
        "Lock band di tab Jaringan: band 4G/5G yang sedang dipakai",
        "Kualitas tiap band dengan bar hijau (stabil), kuning (lumayan), merah (kacau) + rekomendasi band terbaik",
        "Pilih 1 atau beberapa band, lalu petunjuk & tombol ke menu BandMode HP",
        "Sakelar Lock band di Pengaturan → Jaringan",
    ),
    "1.3.0" to listOf(
        "Tema gelap pekat: hitam murni (AMOLED) dengan garis tepi tipis",
        "Grafik kecepatan live 60 detik di tab Jaringan",
        "Riwayat sinyal per jam di tab Jaringan (jam sinyal terbaik & terburuk)",
        "Catatan perubahan hanya menampilkan versi terbaru",
    ),
    "1.2.1" to listOf(
        "Perbaikan tes kecepatan: unduh & unggah per potongan, server cadangan bila Cloudflare menolak",
        "Perbaikan IP publik: tiga sumber cadangan",
        "Alasan gagal ditampilkan bila tes kecepatan atau IP publik gagal",
        "Gambar bagikan tanpa daftar aplikasi",
        "Kartu cek kuota operator dihapus",
    ),
    "1.2.0" to listOf(
        "Tab bawah: Beranda, Riwayat, Jaringan, dan Tes kecepatan",
        "Tab Jaringan: kekuatan sinyal seluler & WiFi, VPN, ping, dan IP publik",
        "Kunci jaringan (Info radio & menu jaringan seluler) di Pengaturan",
        "Ping live di notifikasi",
        "Tes kecepatan unduh, unggah, dan ping dengan riwayat",
        "Speed meter melayang di atas aplikasi lain (juga lewat tombol cepat)",
        "Peringatan aplikasi boros di latar belakang & ringkasan mingguan",
        "Kartu sisa kuota operator (Cassanova Kuota) & tombol bagikan ringkasan",
        "Widget mini 1×1 kecepatan",
        "Pengaturan lebih rapi; setiap fitur bisa dinyalakan/dimatikan",
    ),
    "1.1.1" to listOf(
        "Angka & satuan kecepatan di status bar lebih besar",
        "Halaman Tentang lebih ringkas",
    ),
    "1.1.0" to listOf(
        "Beranda baru: kartu ringkasan hari ini, bulan ini, dan grafik 7 hari",
        "Riwayat pemakaian per tanggal dan per aplikasi",
        "Batas kuota paket dengan peringatan 50%, 75%, 90%, dan 100%",
        "Widget layar utama dan tombol cepat (Quick Settings)",
        "Angka kecepatan di status bar lebih besar",
        "Kecepatan WiFi saat VPN aktif tidak lagi terhitung dobel (Android 12+)",
        "Cek update langsung dari aplikasi dan halaman Tentang",
    ),
    "1.0.0" to listOf(
        "Rilis pertama: pemakaian seluler & WiFi, notifikasi menetap, kecepatan di status bar",
    ),
)
