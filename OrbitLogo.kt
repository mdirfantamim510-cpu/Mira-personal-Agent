package com.example.mira

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

// Floating-logo style: character inside a glowing orbit, floating icon bubbles,
// a glow base and a status pill. Compact mode (for the floating bubble) skips the base and pill.
class OrbitLogo(context: Context, private val compact: Boolean, private val status: String = "") : View(context) {
    private val d = resources.displayMetrics.density
    private val avatar: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.mira_avatar)
    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 3000
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { t = it.animatedFraction * 2f * Math.PI.toFloat(); invalidate() }
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(90, 15, 30) }
    private val orbit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 3 * d; color = Color.argb(230, 94, 234, 212)
    }
    private val orbitGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 9 * d; color = Color.argb(80, 122, 160, 255)
    }
    private val bubbleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(180, 26, 42, 122) }
    private val bubbleLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * d; color = Color.argb(200, 94, 234, 212)
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(125, 211, 252) }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 13 * d }
    private val rect = RectF()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim.start()
    }

    override fun onDetachedFromWindow() {
        anim.cancel()
        super.onDetachedFromWindow()
    }

    private fun openAmount(): Float = when (Logo.mode) {
        Logo.Mode.SPEAK -> 0.5f + 0.5f * abs(sin(t * 6f))
        Logo.Mode.LIVE, Logo.Mode.LISTEN -> (0.15f + Logo.level * 1.2f).coerceIn(0f, 1f)
        Logo.Mode.IDLE -> 0f
    }

    // kind 0 = chat dots, 1 = voice bars, 2 = text lines
    private fun bubble(c: Canvas, x: Float, y: Float, s: Float, kind: Int) {
        rect.set(x - s, y - s, x + s, y + s)
        c.drawRoundRect(rect, s * 0.35f, s * 0.35f, bubbleFill)
        c.drawRoundRect(rect, s * 0.35f, s * 0.35f, bubbleLine)
        when (kind) {
            0 -> for (i in -1..1) c.drawCircle(x + i * s * 0.4f, y, s * 0.12f, iconPaint)
            1 -> for (i in -2..2) {
                val hh = s * (0.25f + 0.25f * abs(sin(t * 2 + i)))
                val bx = x + i * s * 0.2f
                rect.set(bx - s * 0.05f, y - hh, bx + s * 0.05f, y + hh)
                c.drawRoundRect(rect, s * 0.05f, s * 0.05f, iconPaint)
            }
            else -> for (i in -1..1) {
                val ly = y + i * s * 0.3f
                rect.set(x - s * 0.5f, ly - s * 0.06f, x + s * (if (i == 0) 0.2f else 0.5f), ly + s * 0.06f)
                c.drawRoundRect(rect, s * 0.06f, s * 0.06f, iconPaint)
            }
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) return
        val cx = w / 2f
        val cy = h * (if (compact) 0.5f else 0.42f)
        val r = min(w, h) * (if (compact) 0.30f else 0.27f)
        val pulse = when (Logo.mode) {
            Logo.Mode.SPEAK -> 1f + 0.05f * abs(sin(t * 4))
            Logo.Mode.LIVE, Logo.Mode.LISTEN -> 1f + 0.08f * Logo.level
            Logo.Mode.IDLE -> 1f + 0.01f * sin(t)
        }
        val tilt = -16f + 3f * sin(t)
        val rx = r * 1.5f * pulse
        val ry = r * 0.5f * pulse

        if (!compact) {
            paint.shader = RadialGradient(cx, h * 0.9f, r * 1.6f,
                Color.argb(160, 40, 90, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawOval(cx - r * 1.6f, h * 0.9f - r * 0.35f, cx + r * 1.6f, h * 0.9f + r * 0.35f, paint)
            paint.shader = null
        }

        // back half of the orbit, behind the character
        c.save()
        c.rotate(tilt, cx, cy)
        rect.set(cx - rx, cy - ry, cx + rx, cy + ry)
        c.drawArc(rect, 180f, 180f, false, orbitGlow)
        c.drawArc(rect, 180f, 180f, false, orbit)
        c.restore()

        // soft glow and the character
        paint.shader = RadialGradient(cx, cy, r * 1.25f,
            Color.argb(120, 60, 130, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * 1.25f, paint)
        paint.shader = null
        val ar = r * pulse
        val dst = RectF(cx - ar, cy - ar, cx + ar, cy + ar)
        c.drawBitmap(avatar, null, dst, paint)

        // mouth loop on the lips
        val open = openAmount()
        if (open > 0.05f) {
            val mx = dst.left + dst.width() * 0.49f
            val my = dst.top + dst.height() * 0.485f
            val mw = ar * 0.30f
            val mh = ar * 0.12f * (0.2f + 0.8f * open)
            rect.set(mx - mw / 2, my - mh / 2, mx + mw / 2, my + mh / 2)
            c.drawOval(rect, mouthPaint)
        }

        // front half of the orbit, in front of the character
        c.save()
        c.rotate(tilt, cx, cy)
        c.drawArc(rect.apply { set(cx - rx, cy - ry, cx + rx, cy + ry) }, 0f, 180f, false, orbitGlow)
        c.drawArc(rect, 0f, 180f, false, orbit)
        c.restore()

        // floating icon bubbles
        val bob = 4 * d
        bubble(c, cx - r * 1.45f, cy - r * 0.95f + bob * sin(t), r * 0.22f, 0)
        bubble(c, cx + r * 1.5f, cy - r * 0.6f + bob * sin(t + 1f), r * 0.25f, 1)
        if (!compact) bubble(c, cx + r * 1.35f, cy + r * 0.35f + bob * sin(t + 2f), r * 0.22f, 2)

        // status pill with a green dot
        if (!compact && status.isNotBlank()) {
            val pw = r * 2.6f
            val ph = 40 * d
            val py = h * 0.93f
            rect.set(cx - pw / 2, py - ph / 2, cx + pw / 2, py + ph / 2)
            paint.color = Color.argb(210, 14, 26, 79)
            c.drawRoundRect(rect, ph / 2, ph / 2, paint)
            paint.color = Color.rgb(34, 197, 94)
            c.drawCircle(cx - pw / 2 + ph * 0.6f, py, 6 * d, paint)
            c.drawText(status, cx - pw / 2 + ph * 1.1f, py + textPaint.textSize * 0.35f, textPaint)
        }
    }
}
