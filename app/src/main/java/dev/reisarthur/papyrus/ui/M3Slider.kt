package dev.reisarthur.papyrus.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/**
 * Slider do Material 3 (versão "expressive"): trilho grosso e arredondado, a parte já percorrida na
 * cor principal, a alça como uma barrinha vertical com um respiro de cada lado, e um pontinho no
 * fim do trilho. Ao segurar, a alça afina, como no padrão.
 */
class M3Slider(context: Context) : View(context) {

    var max = 100
        set(v) { field = maxOf(0, v); progress = progress }
    var progress = 0
        set(v) { field = v.coerceIn(0, max); invalidate() }

    /** Valor mudou (durante o arrasto [fromUser] é true). */
    var onChange: ((value: Int, fromUser: Boolean) -> Unit)? = null
    /** Soltou a alça: hora de ir de fato para o valor escolhido. */
    var onRelease: ((value: Int) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private var activeColor = 0
    private var inactiveColor = 0
    private var stopColor = 0
    /** Largura atual da alça (4dp parada, 2dp segurando; anima entre as duas). */
    private var handleWidth = 4 * d
    private var dragging = false

    fun setColors(colors: AppColors) {
        activeColor = colors.primary
        inactiveColor = colors.secondaryContainer
        stopColor = colors.primary
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, widthMeasureSpec), (44 * d).toInt())

    /** Centro da alça para o valor atual. */
    private fun handleX(): Float {
        val span = width - 2 * EDGE * d
        return EDGE * d + if (max == 0) 0f else span * progress / max
    }

    override fun onDraw(canvas: Canvas) {
        val trackH = 16 * d
        val cy = height / 2f
        val top = cy - trackH / 2
        val bottom = cy + trackH / 2
        val outer = trackH / 2      // pontas de fora: totalmente redondas
        val inner = 2 * d           // pontas junto da alça: quase retas
        val gap = 6 * d
        val hx = handleX()

        // trilho percorrido (some quando está no começo)
        val activeEnd = hx - handleWidth / 2 - gap
        if (activeEnd > 0f) {
            paint.color = activeColor
            roundedBar(canvas, 0f, top, activeEnd, bottom, outer, inner)
        }
        // trilho que falta
        val restStart = hx + handleWidth / 2 + gap
        if (restStart < width) {
            paint.color = inactiveColor
            roundedBar(canvas, restStart, top, width.toFloat(), bottom, inner, outer)
            // pontinho que marca o fim (some quando a alça chega perto dele)
            val stopX = width - outer
            if (stopX - restStart > 4 * d) {
                paint.color = stopColor
                canvas.drawCircle(stopX, cy, 2 * d, paint)
            }
        }
        // alça
        paint.color = activeColor
        val hh = 44 * d
        rect.set(hx - handleWidth / 2, cy - hh / 2, hx + handleWidth / 2, cy + hh / 2)
        canvas.drawRoundRect(rect, handleWidth / 2, handleWidth / 2, paint)
    }

    /** Barra com raio [left] nos cantos da esquerda e [right] nos da direita. */
    private fun roundedBar(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, left: Float, right: Float) {
        val w = r - l
        val rl = minOf(left, w / 2)
        val rr = minOf(right, w / 2)
        rect.set(l, t, r, b)
        path.reset()
        path.addRoundRect(rect, floatArrayOf(rl, rl, rr, rr, rr, rr, rl, rl), Path.Direction.CW)
        canvas.drawPath(path, paint)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                animateHandle(2 * d)
                moveTo(e.x)
            }
            MotionEvent.ACTION_MOVE -> if (dragging) moveTo(e.x)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                animateHandle(4 * d)
                onRelease?.invoke(progress)
            }
        }
        return true
    }

    private fun moveTo(x: Float) {
        val span = (width - 2 * EDGE * d).coerceAtLeast(1f)
        val value = Math.round((x - EDGE * d) / span * max).coerceIn(0, max)
        if (value != progress) {
            progress = value
            onChange?.invoke(value, true)
        }
    }

    private fun animateHandle(to: Float) {
        android.animation.ValueAnimator.ofFloat(handleWidth, to).apply {
            duration = 150
            addUpdateListener { handleWidth = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private companion object {
        /** Margem dos dois lados para a alça não sair do trilho nos extremos. */
        const val EDGE = 2f
    }
}
