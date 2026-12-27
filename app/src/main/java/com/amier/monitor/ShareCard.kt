package com.amier.monitor

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.FileProvider
import java.io.File

/** Gambar ringkasan pemakaian siklus ini (1080×1350, tanpa daftar aplikasi), siap dibagikan ke WhatsApp/status. */
object ShareCard {

    fun render(snap: Snapshot, quotaGb: Float = 0f): Bitmap {
        val w = 1080
        val h = 1350
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF000000.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val bold = Typeface.create("sans-serif", Typeface.BOLD)
        val regular = Typeface.create("sans-serif", Typeface.NORMAL)
        fun text(s: String, x: Float, y: Float, size: Float, color: Int, tf: Typeface = regular, align: Paint.Align = Paint.Align.LEFT) {
            p.textSize = size; p.color = color; p.typeface = tf; p.textAlign = align
            c.drawText(s, x, y, p)
        }
        val teal = 0xFF5EEAD4.toInt()
        val violet = 0xFFB4A9F5.toInt()
        val white = 0xFFF2F5F4.toInt()
        val muted = 0xFF9AA6A4.toInt()

        text("Amier Monitor", 90f, 150f, 52f, teal, bold)
        text("Pemakaian sejak ${dayMonth(snap.cycleFrom)}", 90f, 260f, 40f, muted)
        text(formatBytes(snap.cycle.total), 90f, 400f, 140f, white, bold)

        // Bilah seluler vs WiFi
        val bar = RectF(90f, 460f, w - 90f, 500f)
        p.color = 0xFF263231.toInt(); c.drawRoundRect(bar, 20f, 20f, p)
        val total = snap.cycle.total.coerceAtLeast(1L)
        val mx = bar.left + bar.width() * snap.cycle.mobile / total
        c.save(); c.clipRect(bar.left, bar.top, mx, bar.bottom)
        p.color = teal; c.drawRoundRect(bar, 20f, 20f, p); c.restore()
        c.save(); c.clipRect(mx, bar.top, bar.right, bar.bottom)
        p.color = violet; c.drawRoundRect(bar, 20f, 20f, p); c.restore()

        text("Seluler", 90f, 590f, 40f, teal, bold)
        text(formatBytes(snap.cycle.mobile), w - 90f, 590f, 40f, white, bold, Paint.Align.RIGHT)
        text("WiFi", 90f, 660f, 40f, violet, bold)
        text(formatBytes(snap.cycle.wifi), w - 90f, 660f, 40f, white, bold, Paint.Align.RIGHT)

        // Hari ini
        p.color = 0xFF262626.toInt()
        c.drawLine(90f, 740f, w - 90f, 740f, p)
        text("Hari ini", 90f, 820f, 38f, muted)
        text(formatBytes(snap.today.total), w - 90f, 820f, 42f, white, bold, Paint.Align.RIGHT)
        text("Seluler ${formatBytes(snap.today.mobile)} · WiFi ${formatBytes(snap.today.wifi)}", 90f, 875f, 32f, muted)

        // Sisa kuota (bila diisi)
        val quota = quotaBytesOf(quotaGb)
        if (quota > 0L) {
            val pct = (snap.cycle.mobile * 100 / quota).coerceIn(0L, 999L)
            val left = (quota - snap.cycle.mobile).coerceAtLeast(0L)
            val qBar = RectF(90f, 960f, w - 90f, 990f)
            p.color = 0xFF262626.toInt(); c.drawRoundRect(qBar, 15f, 15f, p)
            val qFrac = (snap.cycle.mobile.toFloat() / quota).coerceIn(0f, 1f)
            p.color = if (qFrac >= 0.9f) 0xFFFF8A80.toInt() else teal
            c.drawRoundRect(RectF(qBar.left, qBar.top, qBar.left + qBar.width() * qFrac, qBar.bottom), 15f, 15f, p)
            text("Sisa kuota seluler", 90f, 1060f, 36f, muted)
            text(formatBytes(left), w - 90f, 1060f, 40f, white, bold, Paint.Align.RIGHT)
            text("Terpakai $pct% dari ${formatBytes(quota)}", 90f, 1110f, 30f, muted)
        }

        text("By: Amier Cassanova", w / 2f, h - 90f, 34f, muted, align = Paint.Align.CENTER)
        return bmp
    }

    /** Simpan bitmap ke file cache (panggil dari Dispatchers.IO). */
    fun writeFile(ctx: Context, bmp: Bitmap): android.net.Uri {
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "ringkasan-amier-monitor.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
    }

    /** Buka lembar "Bagikan" dari URI file (panggil dari thread utama). */
    fun launchShare(ctx: Context, uri: android.net.Uri) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Bagikan ringkasan"))
    }

    /** Simpan ke cache lalu buka lembar "Bagikan". */
    fun share(ctx: Context, bmp: Bitmap) {
        launchShare(ctx, writeFile(ctx, bmp))
    }
}
