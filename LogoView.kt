package com.example.mira

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.abs
import kotlin.math.sin

// Shared state: the app and the floating logo both read it
object Logo {
    enum class Mode { IDLE, LISTEN, SPEAK, LIVE }
    @Volatile var mode = Mode.IDLE
    @Volatile var level = 0f   // voice loudness, 0..1
    fun set(m: Mode) { mode = m; if (m == Mode.IDLE) level = 0f }
}

// The logo in a glowing ring, with a pseudo-3D turn (perspective rotation) and pulse
class LogoView(context: Context, sizeDp: Int) : FrameLayout(context) {
    private val glow = View(context)
    private val logo = ImageView(context)
    private val mouth = View(context)
    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { t = it.animatedFraction * 2f * Math.PI.toFloat(); frame() }
    }

    init {
        val d = resources.displayMetrics.density
        val px = (sizeDp * d).toInt()
        cameraDistance = 12000f * d
        glow.visibility = View.GONE
        glow.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#22307A"))
            setStroke((2 * d).toInt(), Color.parseColor("#5EEAD4"))
        }
        addView(glow, LayoutParams(px, px, Gravity.CENTER))
        logo.setImageResource(R.drawable.mira_avatar)
        addView(logo, LayoutParams(px, px, Gravity.CENTER))
        // Mouth: a 2D dark shape on the lips, opened and closed in a loop while Mira talks or listens
        val mw = (px * 0.07f).toInt()
        val mh = (px * 0.028f).toInt()
        mouth.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#5A0F1E"))
        }
        mouth.alpha = 0f
        addView(mouth, LayoutParams(mw, mh, Gravity.TOP or Gravity.START).apply {
            leftMargin = (px * 0.643f - mw / 2f).toInt()
            topMargin = (px * 0.507f - mh / 2f).toInt()
        })
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim.start()
    }

    override fun onDetachedFromWindow() {
        anim.cancel()
        super.onDetachedFromWindow()
    }

    private fun frame() {
        val level = Logo.level
        val (scale, turn, glowAlpha) = when (Logo.mode) {
            Logo.Mode.LISTEN -> Triple(1f + 0.18f * level, 10f * sin(t), 0.6f + 0.4f * level)
            Logo.Mode.SPEAK -> Triple(1f + 0.08f + 0.08f * abs(sin(t * 4)), 18f * sin(t * 3), 1f)
            Logo.Mode.LIVE -> Triple(1f + 0.1f * level + 0.04f * sin(t * 5), 15f * sin(t * 2), 0.8f + 0.2f * level)
            Logo.Mode.IDLE -> Triple(1f + 0.02f * sin(t), 8f * sin(t * 0.5f), 0.6f)
        }
        logo.scaleX = scale
        logo.scaleY = scale
        logo.rotationY = turn
        logo.rotationX = turn * 0.5f
        glow.scaleX = scale * 1.04f
        glow.scaleY = scale * 1.04f
        glow.alpha = glowAlpha
        // Mouth loop: fully closed when idle, opening and closing with the voice
        val open = when (Logo.mode) {
            Logo.Mode.SPEAK -> 0.5f + 0.5f * abs(sin(t * 6f))
            Logo.Mode.LIVE, Logo.Mode.LISTEN -> (0.15f + level * 1.2f).coerceIn(0f, 1f)
            Logo.Mode.IDLE -> 0f
        }
        mouth.alpha = if (open > 0.05f) 1f else 0f
        mouth.scaleY = 0.2f + 0.8f * open
    }
}
