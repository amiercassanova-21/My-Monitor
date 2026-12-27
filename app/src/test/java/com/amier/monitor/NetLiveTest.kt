package com.amier.monitor

import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Diagnostik: memanggil server sungguhan (tes kecepatan Cloudflare & sumber IP publik) memakai kode aplikasi.
 * Tidak menggagalkan build bila jaringan CI bermasalah; hasilnya ditulis ke build/screenshots/live.txt.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NetLiveTest {
    @Test fun serverSungguhan() = runBlocking {
        org.junit.Assume.assumeTrue("RUN_LIVE_TESTS=true untuk menjalankan tes server sungguhan", System.getenv("RUN_LIVE_TESTS") == "true")
        val out = StringBuilder()
        fun line(name: String, block: suspend () -> Any?) {
            val r = runCatching { runBlocking { block() } }
            out.append("$name: ").append(r.fold({ it.toString() }, { "GAGAL ${it.javaClass.simpleName}: ${it.message}" })).append('\n')
        }
        line("ping") { SpeedTest.ping() }
        line("unduh Mbps (urutan cadangan)") { SpeedTest.download {} }
        // Tiap server unduh diuji sendiri-sendiri.
        SpeedTest.DOWNLOAD_SOURCES.forEach { url -> line("unduh $url") { SpeedTest.download(listOf(url)) {} } }
        line("unggah Mbps") { SpeedTest.upload {} }
        line("ip publik") { fetchPublicIp() }
        File("build/screenshots").mkdirs()
        File("build/screenshots/live.txt").writeText(out.toString())
        println(out)
    }
}
