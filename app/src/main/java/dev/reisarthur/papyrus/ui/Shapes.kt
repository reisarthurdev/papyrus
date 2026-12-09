package dev.reisarthur.papyrus.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.animation.Interpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Forma de "biscoito" do Material 3 Expressive: círculo com [lobes] ondas suaves na borda.
 * Serve de fundo de botão (e de máscara do ripple, que usa o mesmo desenho).
 */
class CookieDrawable(color: Int, private val lobes: Int = 9, private val depth: Float = 0.08f) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val path = Path()

    override fun onBoundsChange(bounds: Rect) {
        path.rewind()
        val r = min(bounds.width(), bounds.height()) / 2f / (1 + depth) // a onda não passa da borda
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        val steps = 180
        for (i in 0..steps) {
            val a = 2 * PI * i / steps - PI / 2
            val radius = r * (1 + depth * cos(lobes * a)).toFloat()
            val x = cx + radius * cos(a).toFloat()
            val y = cy + radius * sin(a).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }

    override fun draw(canvas: Canvas) = canvas.drawPath(path, paint)
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * Mola do Material 3 Expressive: passa um pouco do alvo e assenta (o "juice" das animações).
 * [bounce] controla quanto passa; o valor final é 1.
 */
class SpringInterpolator(private val bounce: Float = 1f) : Interpolator {
    override fun getInterpolation(x: Float): Float {
        if (x >= 1f) return 1f
        return (1 - exp(-5.0 * x) * cos(x * 11.0 * bounce.coerceAtLeast(0.1f))).toFloat()
    }
}

/**
 * "Esticadinha" do Material 3 Expressive para botões lado a lado num LinearLayout (pesos): enquanto
 * o dedo está em cima de um, ele alarga e os outros cedem espaço; ao soltar, todos voltam com uma
 * mola. Não consome o toque (o clique e o ripple seguem normais). Chamar depois de adicionar os
 * botões ao layout.
 */
@android.annotation.SuppressLint("ClickableViewAccessibility")
fun stretchOnPress(group: List<android.view.View>, grow: Float = 1.1f) {
    val n = group.size
    val weights = FloatArray(n) { 1f }
    val shrink = (n - grow) / (n - 1) // a soma dos pesos não muda
    var anim: android.animation.ValueAnimator? = null
    fun animateTo(target: FloatArray, curve: Interpolator, ms: Long) {
        anim?.cancel()
        val from = weights.copyOf()
        anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            interpolator = curve
            addUpdateListener { a ->
                val f = a.animatedValue as Float
                group.forEachIndexed { k, v ->
                    weights[k] = (from[k] + (target[k] - from[k]) * f).coerceAtLeast(0.5f)
                    (v.layoutParams as android.widget.LinearLayout.LayoutParams).weight = weights[k]
                }
                (group.first().parent as? android.view.View)?.requestLayout()
            }
            start()
        }
    }
    group.forEachIndexed { index, view ->
        view.setOnTouchListener(PressListener(
            press = { animateTo(FloatArray(n) { if (it == index) grow else shrink }, PRESS_CURVE, PRESS_MS) },
            release = { animateTo(FloatArray(n) { 1f }, SpringInterpolator(0.55f), RELEASE_MS) },
        ))
    }
}

/**
 * A mesma "esticadinha" para um botão sozinho (ex.: o "+" flutuante): cresce um pouco enquanto
 * pressionado e volta com mola. Não consome o toque.
 */
fun android.view.View.stretchOnPress(scale: Float = 1.1f) = setOnTouchListener(PressListener(
    press = { animate().scaleX(scale).scaleY(scale).setDuration(PRESS_MS).setInterpolator(PRESS_CURVE).start() },
    release = { animate().scaleX(1f).scaleY(1f).setDuration(RELEASE_MS).setInterpolator(SpringInterpolator(0.55f)).start() },
))

private const val PRESS_MS = 140L
private const val RELEASE_MS = 520L
private val PRESS_CURVE = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)

/**
 * Toque que anima ao apertar e ao soltar sem consumir o evento. Num toque rápido o dedo sai antes
 * da animação de apertar aparecer: aí a volta espera ela terminar, para o efeito ser visto sempre.
 */
private class PressListener(private val press: () -> Unit, private val release: () -> Unit) : android.view.View.OnTouchListener {
    private var downAt = 0L
    private val pendingRelease = Runnable { release() }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: android.view.View, e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                v.removeCallbacks(pendingRelease)
                downAt = android.os.SystemClock.uptimeMillis()
                press()
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                val held = android.os.SystemClock.uptimeMillis() - downAt
                v.postDelayed(pendingRelease, (PRESS_MS - held).coerceAtLeast(0))
            }
        }
        return false
    }
}
