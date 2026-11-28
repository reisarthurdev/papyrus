package dev.reisarthur.papyrus.library

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import dev.reisarthur.papyrus.ui.roundRect
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Estante em "sanfona" ligada à rolagem: um livro aberto (capa larga) e os outros como faixas
 * estreitas de pontas redondas. Arrastar para o lado vai abrindo o próximo livro enquanto o atual
 * fecha, na mesma medida do dedo; ao soltar, encaixa num livro. Tocar numa faixa abre aquele livro;
 * tocar no aberto lê o livro.
 *
 * Tudo sai de [pos] (0 = primeiro aberto, 1 = segundo…, frações no meio do arrasto): a largura de
 * cada capa é calculada dele, e a soma das larguras é sempre a mesma, então a fileira não "pula".
 */
class ShelfStrip(
    context: Context,
    private val shelfId: Long,
    private val items: List<Item>,
    newCover: (radius: Float) -> ImageView,
) : ViewGroup(context) {

    class Item(val id: Long, val title: String, val bindCover: (ImageView) -> Unit, val onOpen: () -> Unit, val onOptions: () -> Unit)

    private val d = resources.displayMetrics.density
    private val narrow = (52 * d).toInt()
    private val gap = (8 * d).toInt()
    private val stripHeight = (168 * d).toInt()
    /** Quanto o dedo anda para passar de um livro ao próximo. */
    private val step = 110 * d
    private val radius = narrow / 2f // ponta totalmente redonda nas faixas; cantos generosos no aberto
    private val easing = PathInterpolator(0.2f, 0f, 0f, 1f)

    private var pos = (lastOpen[shelfId] ?: 0).coerceIn(0, maxOf(0, items.lastIndex)).toFloat()
    private var openWidth = 0
    private var anim: ValueAnimator? = null
    /** Livros saindo da estante: quanto ainda resta de cada um (1 → 0) enquanto encolhem. */
    private val leaving = HashMap<Int, Float>()

    // arrasto
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var dragging = false
    private var velocity: VelocityTracker? = null

    init {
        setPadding((16 * d).toInt(), 0, (16 * d).toInt(), 0)
        clipToPadding = false
        items.forEachIndexed { i, item ->
            val cover = newCover(radius)
            item.bindCover(cover)
            addView(FrameLayout(context).apply {
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) =
                        outline.setRoundRect(0, 0, view.width, view.height, radius)
                }
                clipToOutline = true
                addView(cover, FrameLayout.LayoutParams(-1, -1))
                foreground = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x33FFFFFF), null, roundRect(Color.WHITE, radius))
                contentDescription = item.title
                setOnClickListener { if (abs(pos - i) < 0.01f) item.onOpen() else settleAt(i) }
                setOnLongClickListener { item.onOptions(); true }
            })
        }
    }

    /** Largura da capa [i] para a posição atual: aberta perto de [pos], faixa longe dele. */
    private fun widthOf(i: Int): Int {
        val openness = (1f - abs(i - pos)).coerceIn(0f, 1f)
        val w = narrow + ((openWidth - narrow) * openness).roundToInt()
        return leaving[i]?.let { (w * it).roundToInt() } ?: w
    }

    /**
     * Livros tirados desta estante: encolhem até sumir (largura e espaço ao lado vão a zero, e
     * a capa diminui e esmaece) enquanto os vizinhos se juntam. Depois chama [onEnd].
     */
    fun animateRemoval(ids: Set<Long>, onEnd: () -> Unit) {
        val gone = items.indices.filter { items[it].id in ids }
        if (gone.isEmpty()) { onEnd(); return }
        anim?.cancel()
        ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 320
            interpolator = easing
            addUpdateListener { a ->
                val f = a.animatedValue as Float
                for (i in gone) {
                    leaving[i] = f
                    getChildAt(i).apply { alpha = f; scaleX = 0.7f + 0.3f * f; scaleY = 0.7f + 0.3f * f }
                }
                requestLayout()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) = onEnd()
            })
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val available = w - paddingLeft - paddingRight
        // aberto = a capa inteira (proporção 2:3), sem cortar nada; se a tela for estreita demais,
        // o que couber. Com muitos livros a fileira passa da tela e desliza junto.
        openWidth = minOf(stripHeight * 2 / 3, available)
        for (i in 0 until childCount) {
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(widthOf(i), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(stripHeight, MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(w, stripHeight)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val available = width - paddingLeft - paddingRight
        val total = openWidth + (items.size - 1) * (narrow + gap)
        // fileira maior que a tela: desliza junto, para o livro aberto estar sempre à vista
        val shift = if (total > available && items.size > 1) ((total - available) * pos / items.lastIndex).roundToInt() else 0
        var x = paddingLeft - shift
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.layout(x, 0, x + c.measuredWidth, stripHeight)
            x += c.measuredWidth + ((leaving[i] ?: 1f) * gap).roundToInt()
        }
    }

    private fun setPos(p: Float) {
        pos = p.coerceIn(0f, maxOf(0, items.lastIndex).toFloat())
        requestLayout()
    }

    /** Termina num livro, com a mesma curva das outras animações do app. */
    private fun settleAt(i: Int) {
        anim?.cancel()
        val target = i.coerceIn(0, maxOf(0, items.lastIndex))
        lastOpen[shelfId] = target
        anim = ValueAnimator.ofFloat(pos, target.toFloat()).apply {
            duration = (220 + 120 * abs(target - pos)).toLong().coerceAtMost(520)
            interpolator = easing
            addUpdateListener { setPos(it.animatedValue as Float) }
            start()
        }
    }

    // ---- toque: só "rouba" o gesto quando é claramente horizontal (toques simples vão para as capas)

    override fun canScrollHorizontally(direction: Int) =
        if (direction > 0) pos < items.lastIndex else pos > 0f

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x; dragging = false
                anim?.cancel()
                velocity?.recycle(); velocity = VelocityTracker.obtain()
                velocity?.addMovement(e)
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(e)
                val dx = e.x - downX
                if (!dragging && abs(dx) > slop && abs(dx) > abs(e.y - downY)) startDrag(e)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (!dragging && abs(pos - pos.roundToInt()) > 0.001f) settleAt(pos.roundToInt())
        }
        return dragging
    }

    private fun startDrag(e: MotionEvent) {
        dragging = true
        lastX = e.x
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        velocity?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    if (abs(e.x - downX) > slop) startDrag(e) else return true
                }
                setPos(pos - (e.x - lastX) / step)
                lastX = e.x
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocity?.computeCurrentVelocity(1000)
                val vx = velocity?.xVelocity ?: 0f
                velocity?.recycle(); velocity = null
                dragging = false
                // impulso: um arremesso rápido avança mais de um livro
                settleAt((pos - vx / step * 0.18f).roundToInt())
            }
        }
        return true
    }

    private companion object {
        /** Livro aberto de cada estante (sobrevive a recarregar a lista e à troca de tema). */
        val lastOpen = HashMap<Long, Int>()
    }
}
