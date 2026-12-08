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
