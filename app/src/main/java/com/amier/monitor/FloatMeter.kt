package com.amier.monitor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView

/**
 * Speed meter melayang di atas aplikasi lain (butuh izin "Tampilkan di atas aplikasi lain").
 * Bisa digeser; posisinya diingat. Semua method dipanggil dari thread utama.
 */
class FloatMeter(private val ctx: Context, private val prefs: Prefs) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var view: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var idleTicks = 0
    private var dragging = false
    private var touchDisabled = false

    fun canShow() = Settings.canDrawOverlays(ctx)

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (view != null || !canShow()) return
        val dm = ctx.resources.displayMetrics
        val density = dm.density
        val tv = TextView(ctx).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 12f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            val h = (10 * density).toInt()
            val v = (5 * density).toInt()
            setPadding(h, v, h, v)
            background = GradientDrawable().apply {
                cornerRadius = 14 * density
                setColor(0xE6000000.toInt())
                setStroke((1 * density).toInt().coerceAtLeast(1), 0xFF262626.toInt())
            }
            text = "↓ 0 KB/s  ↑ 0 KB/s"
        }
        val maxX = (dm.widthPixels - (80 * density).toInt()).coerceAtLeast(0)
        val maxY = (dm.heightPixels - (40 * density).toInt()).coerceAtLeast(0)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.floatX.coerceIn(0, maxX)
            y = prefs.floatY.coerceIn(0, maxY)
        }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        tv.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { dragging = true; downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y }
                MotionEvent.ACTION_MOVE -> {
                    val curDm = ctx.resources.displayMetrics
                    val curMaxX = (curDm.widthPixels - v.width.coerceAtLeast(1)).coerceAtLeast(0)
                    val curMaxY = (curDm.heightPixels - v.height.coerceAtLeast(1)).coerceAtLeast(0)
                    lp.x = (startX + (e.rawX - downX).toInt()).coerceIn(0, curMaxX)
                    lp.y = (startY + (e.rawY - downY).toInt()).coerceIn(0, curMaxY)
                    try {
                        wm.updateViewLayout(v, lp)
                    } catch (_: Exception) {
                        // Izin dicabut atau view sudah dilepas.
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    prefs.floatX = lp.x
                    prefs.floatY = lp.y
                }
            }
            true
        }
        try {
            wm.addView(tv, lp)
            view = tv
            params = lp
            idleTicks = 0
            touchDisabled = false
        } catch (e: Exception) {
            // Izin dicabut di tengah jalan.
        }
    }

    fun update(speed: Speed, ping: Long? = null, compact: Boolean = false, showPing: Boolean = false, autoHide: Boolean = false) {
        val tv = view ?: return
        val speedText = if (compact) {
            "↓ ${compactSpeed(speed.down)} ↑ ${compactSpeed(speed.up)}"
        } else {
            "↓ ${formatSpeed(speed.down)}  ↑ ${formatSpeed(speed.up)}"
        }
        val pingSuffix = if (showPing && ping != null) " · $ping ms" else ""
        tv.textSize = if (compact) 11f else 12f
        tv.text = speedText + pingSuffix

        if (speed.total < 1000L && !dragging) idleTicks++ else idleTicks = 0
        val shouldHide = autoHide && idleTicks >= 3
        val targetAlpha = if (shouldHide) 0f else 1f
        if (tv.alpha != targetAlpha) {
            tv.animate().alpha(targetAlpha).setDuration(200).start()
        }
        // Jangan tangkap sentuhan aplikasi di bawahnya saat sedang disembunyikan otomatis.
        if (touchDisabled != shouldHide) {
            params?.let { lp ->
                lp.flags = if (shouldHide) {
                    lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                } else {
                    lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                }
                try {
                    wm.updateViewLayout(tv, lp)
                    touchDisabled = shouldHide
                } catch (_: Exception) {
                }
            }
        }
    }

    fun hide() {
        view?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        view = null
        params = null
        idleTicks = 0
        dragging = false
        touchDisabled = false
    }
}
