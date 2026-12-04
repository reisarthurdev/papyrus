package dev.reisarthur.papyrus.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Indicador de carregamento do Material 3 Expressive: uma forma que gira e se transforma na
 * seguinte (explosão suave → biscoito de 9 → pentágono → pílula → sol → biscoito de 4 → oval).
 *
 * Cada forma é o raio em função do ângulo, amostrado em [SAMPLES] pontos. Como todas usam os
 * mesmos ângulos, a transição é só misturar os raios ponto a ponto, sem nenhuma biblioteca.
 */
class LoadingIndicator(context: Context) : View(context) {

    var color: Int
        get() = paint.color
        set(v) { paint.color = v; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private val start = SystemClock.uptimeMillis()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = (48 * resources.displayMetrics.density).toInt()
        setMeasuredDimension(resolveSize(size, widthMeasureSpec), resolveSize(size, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val t = SystemClock.uptimeMillis() - start
        val step = t / STEP_MS
        val progress = spring((t % STEP_MS) / MORPH_MS.toFloat())
        val from = SHAPES[(step % SHAPES.size).toInt()]
        val to = SHAPES[((step + 1) % SHAPES.size).toInt()]
        // gira 90° a cada troca (acompanhando a mola) e mais uma volta lenta contínua
        val rotation = ((step + progress) * 90f + t * 360f / SPIN_MS) % 360f

        // a forma ocupa ~79% do quadro, como no componente original (38 de 48 dp)
        val radius = min(width, height) * 0.395f
        val cx = width / 2f
        val cy = height / 2f
        path.rewind()
        for (i in 0 until SAMPLES) {
            val r = radius * (from[i] + (to[i] - from[i]) * progress)
            val a = ANGLES[i] + Math.toRadians(rotation.toDouble())
            val x = cx + r * cos(a).toFloat()
            val y = cy + r * sin(a).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, paint)
        if (isShown) postInvalidateOnAnimation()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (isShown) postInvalidateOnAnimation() // volta a animar ao reaparecer
    }

    private companion object {
        const val SAMPLES = 180
        const val STEP_MS = 650L   // uma forma nova a cada 650 ms
        const val MORPH_MS = 500L  // a transição ocupa o começo de cada passo
        const val SPIN_MS = 4_666f // volta lenta de fundo

        val ANGLES = DoubleArray(SAMPLES) { 2 * PI * it / SAMPLES }

        /** Mola levemente elástica: passa um pouco do alvo e assenta (como no Material 3). */
        fun spring(x: Float): Float {
            if (x >= 1f) return 1f
            val k = x * 7.0
            return (1 - exp(-k) * cos(k * 0.9)).toFloat()
        }

        /** Raios de uma forma, normalizados para o maior ser 1. */
        fun shape(radius: (Double) -> Double): FloatArray {
            val r = DoubleArray(SAMPLES) { radius(ANGLES[it]) }
            val max = r.max()
            return FloatArray(SAMPLES) { (r[it] / max).toFloat() }
        }

        /** Ondulação com [lobes] pontas suaves ("biscoito", "sol", "explosão"). */
        fun wavy(lobes: Int, depth: Double) = shape { a -> 1 + depth * cos(lobes * a) }

        /** Polígono regular de [sides] lados com cantos arredondados ([round] = quanto de círculo entra). */
        fun polygon(sides: Int, round: Double) = shape { a ->
            val sector = 2 * PI / sides
            val local = a - PI / 2 - floor((a - PI / 2) / sector) * sector - sector / 2
            val flat = cos(PI / sides) / cos(local)
            flat * (1 - round) + round
        }

        /** Elipse com proporção [ratio], inclinada em [tilt] radianos. */
        fun oval(ratio: Double, tilt: Double) = shape { a ->
            val c = cos(a - tilt)
            val s = sin(a - tilt) / ratio
            1 / sqrt(c * c + s * s)
        }

        val SHAPES = listOf(
            wavy(10, 0.09),        // explosão suave
            wavy(9, 0.07),         // biscoito de 9
            polygon(5, 0.25),      // pentágono
            oval(0.62, PI / 4),    // pílula
            wavy(8, 0.12),         // sol
            wavy(4, 0.11),         // biscoito de 4
            oval(0.8, -PI / 4),    // oval
        )
    }
}
