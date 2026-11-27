package dev.reisarthur.papyrus.library

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Páginas lado a lado que trocam deslizando o dedo na horizontal (as abas da tela inicial).
 *
 * Só "rouba" o toque num movimento claramente horizontal, e nunca de um conteúdo que ainda pode
 * rolar para aquele lado (a fileira de capas de "Continuar lendo" e as estantes rolam primeiro;
 * no fim delas, o arraste passa a trocar de aba).
 */
class SwipePager(context: Context) : FrameLayout(context) {

    private val pages = ArrayList<View>()
    var current = 0
        private set
    /** Chamado quando o usuário troca de página deslizando. */
    var onPageSelected: (Int) -> Unit = {}

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var blocked = false
    private var velocity: VelocityTracker? = null

    fun addPage(view: View) {
        pages += view
        addView(view, LayoutParams(-1, -1))
        view.visibility = if (pages.size - 1 == current) View.VISIBLE else View.GONE
    }

    /** Mostra a página [index]; com [animate], ela entra deslizando do lado certo. */
    fun select(index: Int, animate: Boolean) {
        if (index == current) return
        val from = pages[current]
        val to = pages[index]
        val dir = if (index > current) 1 else -1
        current = index
        if (!animate || width == 0) {
            pages.forEachIndexed { i, v -> v.visibility = if (i == index) View.VISIBLE else View.GONE; v.translationX = 0f }
            return
        }
        to.visibility = View.VISIBLE
        to.translationX = dir * width.toFloat()
        settle(from, to, -dir * width.toFloat(), 0f)
    }

    // ---------------- toque ----------------

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                dragging = false
                blocked = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain().apply { addMovement(e) }
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(e)
                if (dragging || blocked) return dragging
                val dx = e.x - downX
                val dy = e.y - downY
                if (abs(dy) > slop && abs(dy) > abs(dx)) blocked = true // rolagem vertical: não é comigo
                else if (abs(dx) > slop && abs(dx) > abs(dy) * 1.5f) {
                    // algo sob o dedo ainda rola para esse lado? então ele rola primeiro
                    val direction = if (dx < 0) 1 else -1
                    if (canChildScroll(pages[current], e.x, e.y, direction)) blocked = true
                    else {
                        dragging = true
                        downX = e.x // começa a contar daqui: a página não dá salto
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
            }
        }
        return dragging
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        velocity?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_MOVE -> if (dragging) drag(e.x - downX)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                val vt = velocity
                vt?.computeCurrentVelocity(1000)
                release(vt?.xVelocity ?: 0f)
            }
        }
        return true
    }

    private fun neighbor(offset: Float): Int? {
        val i = if (offset < 0) current + 1 else current - 1
        return i.takeIf { it in pages.indices }
    }

    /**
     * Na primeira/última aba a página só cede um pouquinho: quanto mais se puxa, menos ela anda,
     * sem passar de [MAX_EDGE_PULL_DP] (como um elástico).
     */
    private fun edgePull(raw: Float): Float {
        val max = MAX_EDGE_PULL_DP * resources.displayMetrics.density
        val pulled = abs(raw) * 0.25f
        return Math.signum(raw) * max * (1f - 1f / (1f + pulled / max))
    }

    /** Página atual acompanha o dedo; a vizinha aparece colada a ela. Sem vizinha, só resiste. */
    private fun drag(raw: Float) {
        val n = neighbor(raw)
        val offset = if (n == null) edgePull(raw) else raw
        pages[current].translationX = offset
        pages.forEachIndexed { i, v -> if (i != current && i != n) v.visibility = View.GONE }
        if (n != null) {
            val v = pages[n]
            v.visibility = View.VISIBLE
            v.translationX = offset + (if (offset < 0) width else -width)
        }
    }

    /** Soltou: troca se arrastou mais de um quarto da tela ou com um gesto rápido; senão volta. */
    private fun release(vx: Float) {
        val offset = pages[current].translationX
        val n = neighbor(offset)
        val fling = abs(vx) > 900 && (vx < 0) == (offset < 0)
        if (n != null && (abs(offset) > width * 0.25f || fling)) {
            val from = pages[current]
            val dir = if (offset < 0) 1 else -1
            current = n
            settle(from, pages[n], -dir * width.toFloat(), 0f)
            onPageSelected(n)
        } else {
            val back = n?.let { pages[it] }
            pages[current].animate().translationX(0f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
            back?.animate()?.translationX(if (offset < 0) width.toFloat() else -width.toFloat())?.setDuration(200)
                ?.withEndAction { back.visibility = View.GONE }?.start()
        }
    }

    /** Anima [from] até [fromTarget] e [to] até [toTarget]; no fim, só [to] fica visível. */
    private fun settle(from: View, to: View, fromTarget: Float, toTarget: Float) {
        from.animate().translationX(fromTarget).setDuration(220).setInterpolator(DecelerateInterpolator())
            .withEndAction { if (from !== pages[current]) { from.visibility = View.GONE; from.translationX = 0f } }.start()
        to.animate().translationX(toTarget).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
    }

    /** Alguma view sob (x, y) dentro de [v] ainda pode rolar na horizontal para [direction]? */
    private fun canChildScroll(v: View, x: Float, y: Float, direction: Int): Boolean {
        if (v !== pages[current] && v.canScrollHorizontally(direction)) return true
        if (v is ViewGroup) {
            for (i in v.childCount - 1 downTo 0) {
                val c = v.getChildAt(i)
                if (c.visibility != View.VISIBLE) continue
                val cx = x + v.scrollX - c.left
                val cy = y + v.scrollY - c.top
                if (cx >= 0 && cy >= 0 && cx < c.width && cy < c.height && canChildScroll(c, cx, cy, direction)) return true
            }
        }
        return false
    }

    private companion object {
        const val MAX_EDGE_PULL_DP = 24f
    }
}
