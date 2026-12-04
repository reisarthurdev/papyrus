package dev.reisarthur.papyrus.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import kotlin.math.max

/**
 * Transição de abrir um livro: a capa cresce do lugar onde estava até ocupar a tela, o leitor abre
 * por baixo já mostrando a capa em tela cheia e, quando o livro termina de carregar, a capa some
 * num fade revelando o conteúdo.
 *
 * A capa passa de uma tela para a outra por [pending] (mesmo processo; só a imagem já carregada).
 */
object CoverZoom {
    /** Capa a mostrar quando o leitor abrir; o leitor consome com [take]. */
    @Volatile private var pending: Bitmap? = null

    fun take(): Bitmap? = pending.also { pending = null }

    /** Curva "emphasized" do Material 3: sai rápido e assenta devagar. */
    private val EMPHASIZED = PathInterpolator(0.2f, 0f, 0f, 1f)
    private const val GROW_MS = 380L
    private const val FADE_MS = 320L

    /**
     * Faz a capa [bitmap] crescer de [from] (retângulo na tela, cantos de [radius] px) até a tela
     * inteira, por cima de [host]. No fim chama [onFull] (abrir o leitor); a capa continua ali até
     * [clear] (quando a tela volta a aparecer).
     */
    fun grow(host: ViewGroup, bitmap: Bitmap, from: RectF, radius: Float, onFull: () -> Unit) {
        clear(host)
        pending = bitmap
        val origin = IntArray(2).also(host::getLocationOnScreen)
        val start = RectF(from).apply { offset(-origin[0].toFloat(), -origin[1].toFloat()) }
        val view = CoverView(host.context, bitmap).apply { tag = TAG; from.set(start); fromCorner = radius; progress(0f) }
        host.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = GROW_MS
            interpolator = EMPHASIZED
            addUpdateListener { view.progress(it.animatedValue as Float) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) = onFull()
            })
            start()
        }
    }

    /** Põe a capa de [host] no ponto [t] (0 = lugar original, 1 = tela cheia). Para testes. */
    internal fun seek(host: ViewGroup, t: Float) {
        (host.findViewWithTag<View>(TAG) as? CoverView)?.progress(t)
    }

    /** Tira a capa que ficou por cima de [host] (ao voltar do leitor). */
    fun clear(host: ViewGroup) {
        host.findViewWithTag<View>(TAG)?.let(host::removeView)
    }

    /** Capa em tela cheia por cima do leitor enquanto ele carrega. */
    fun cover(host: ViewGroup, bitmap: Bitmap, index: Int): View =
        CoverView(host.context, bitmap).apply {
            fullScreen = true
            host.addView(this, index, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }

    /** Fade da capa para o conteúdo; a view sai da tela no fim. */
    fun reveal(view: View) {
        view.animate().alpha(0f).setDuration(FADE_MS).withEndAction { (view.parent as? ViewGroup)?.removeView(view) }.start()
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private const val TAG = "cover_zoom"

    /** Desenha a capa "center crop" dentro de [rect], com cantos de [corner] px. */
    private class CoverView(context: Context, private val bitmap: Bitmap) : View(context) {
        val rect = RectF()
        var corner = 0f
        var fullScreen = false
        /** Onde a capa estava na biblioteca e o arredondamento dela lá. */
        val from = RectF()
        var fromCorner = 0f

        /** Do lugar original (0) até a tela cheia (1). */
        fun progress(t: Float) {
            val p = parent as? View
            val w = (p?.width ?: width).toFloat()
            val h = (p?.height ?: height).toFloat()
            rect.set(lerp(from.left, 0f, t), lerp(from.top, 0f, t), lerp(from.right, w, t), lerp(from.bottom, h, t))
            corner = lerp(fromCorner, 0f, t)
            invalidate()
        }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        private val matrix = Matrix()

        override fun onDraw(canvas: Canvas) {
            if (fullScreen) rect.set(0f, 0f, width.toFloat(), height.toFloat())
            if (rect.isEmpty) return
            // escala que cobre o retângulo inteiro, centralizada (o que sobra é cortado)
            val scale = max(rect.width() / bitmap.width, rect.height() / bitmap.height)
            matrix.setScale(scale, scale)
            matrix.postTranslate(rect.centerX() - bitmap.width * scale / 2, rect.centerY() - bitmap.height * scale / 2)
            paint.shader.setLocalMatrix(matrix)
            canvas.drawRoundRect(rect, corner, corner, paint)
        }
    }
}
