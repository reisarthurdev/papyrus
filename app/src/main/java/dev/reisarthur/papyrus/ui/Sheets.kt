package dev.reisarthur.papyrus.ui

import dev.reisarthur.papyrus.R
import android.app.Activity
import android.app.Dialog
import android.content.DialogInterface
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

typealias DialogAction = (DialogInterface, Int) -> Unit

/**
 * Diálogo no estilo Material 3 (cantos de 28 dp, título grande, botões de texto na cor primária).
 * Tem a mesma "cara" de uso do AlertDialog.Builder, então as telas não precisam saber a diferença.
 */
class M3Alert(private val activity: Activity, private val dark: Boolean) {
    private val colors = AppColors(dark)
    private var title: CharSequence? = null
    private var message: CharSequence? = null
    private var content: View? = null
    private var items: Array<String>? = null
    private var itemAction: DialogAction? = null
    private val buttons = ArrayList<Triple<Int, String, DialogAction?>>()
    private var onDismiss: (() -> Unit)? = null
    private var focusView: android.widget.EditText? = null

    /** Ao abrir, foca este campo e já mostra o teclado. */
    fun showKeyboardFor(field: android.widget.EditText) = apply { focusView = field }

    fun setTitle(t: CharSequence) = apply { title = t }
    fun setMessage(m: CharSequence) = apply { message = m }
    fun setView(v: View) = apply { content = v }
    fun setItems(list: Array<String>, action: DialogAction) = apply { items = list; itemAction = action }
    fun setPositiveButton(label: String, action: DialogAction?) = apply { buttons += Triple(DialogInterface.BUTTON_POSITIVE, label, action) }
    fun setNegativeButton(label: String, action: DialogAction?) = apply { buttons += Triple(DialogInterface.BUTTON_NEGATIVE, label, action) }
    fun setNeutralButton(label: String, action: DialogAction?) = apply { buttons += Triple(DialogInterface.BUTTON_NEUTRAL, label, action) }
    fun setOnDismissListener(action: (DialogInterface) -> Unit) = apply { onDismiss = { action(dialogRef!!) } }

    private var dialogRef: Dialog? = null

    fun show(): Dialog {
        val a = activity
        val dialog = Dialog(a)
        dialogRef = dialog
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = a.vertical().apply {
            background = roundRect(colors.surfaceContainerHigh, a.dpf(28))
            setPadding(0, a.dp(24), 0, a.dp(18))
        }
        title?.let {
            root.addView(a.text(it, 22f, colors.onSurface).apply { setPadding(a.dp(24), 0, a.dp(24), a.dp(16)) })
        }
        val body = a.vertical()
        message?.let {
            body.addView(a.text(it, 14.5f, colors.onSurfaceVariant).apply {
                setPadding(a.dp(24), 0, a.dp(24), a.dp(8))
                setLineSpacing(0f, 1.2f)
            })
        }
        items?.forEachIndexed { i, label ->
            body.addView(a.text(label, 16f, colors.onSurface).apply {
                setPadding(a.dp(24), a.dp(14), a.dp(24), a.dp(14))
                ripple(colors.stateLayer(colors.onSurface))
                setOnClickListener { dialog.dismiss(); itemAction?.invoke(dialog, i) }
            })
        }
        content?.let { (it.parent as? ViewGroup)?.removeView(it); body.addView(it) }
        // altura "wrap" com peso 1: se o conteúdo for maior que a tela, só ele encolhe e rola
        root.addView(ScrollView(a).apply { addView(body); isVerticalScrollBarEnabled = false },
            LinearLayout.LayoutParams(-1, -2, 1f))

        if (buttons.isNotEmpty()) {
            val row = a.horizontal().apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(a.dp(12), a.dp(12), a.dp(12), 0)
            }
            // ordem do Material: neutro à esquerda, depois negativo e positivo
            val ordered = buttons.sortedBy { (which, _, _) ->
                when (which) { DialogInterface.BUTTON_NEUTRAL -> 0; DialogInterface.BUTTON_NEGATIVE -> 1; else -> 2 }
            }
            ordered.forEach { (which, label, action) ->
                if (which == DialogInterface.BUTTON_NEUTRAL) {
                    row.addView(a.flatButton(label, colors.primary) { dialog.dismiss(); action?.invoke(dialog, which) })
                    row.addView(a.spacer())
                } else {
                    row.addView(a.flatButton(label, colors.primary) { dialog.dismiss(); action?.invoke(dialog, which) })
                }
            }
            root.addView(row, matchWrap())
        }

        dialog.setContentView(root)
        dialog.setOnDismissListener { onDismiss?.invoke() }
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val width = minOf(a.resources.displayMetrics.widthPixels - a.dp(48), a.dp(560))
            setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.32f)
            if (focusView != null) {
                setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            }
        }
        dialog.show()
        focusView?.let { field ->
            field.requestFocus()
            // o pedido do teclado só funciona depois que a janela recebe foco
            field.postDelayed({
                val imm = a.getSystemService(Activity.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                imm.showSoftInput(field, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }, 120)
        }
        return dialog
    }
}

fun Activity.alert(dark: Boolean): M3Alert = M3Alert(this, dark)

/**
 * Folha inferior do Material 3: alça de arrastar, cantos de 28 dp e cor surfaceContainerLow.
 * - arrastar a aba para baixo fecha (ou volta, se o arrasto for curto);
 * - [setContent] e [recolor] trocam o conteúdo e as cores sem fechar a janela,
 *   então mudar o tema não faz o painel sumir e reaparecer.
 */
class BottomSheet(private val activity: Activity, dark: Boolean) {
    val dialog = Dialog(activity)
    private val handle = View(activity)
    private val scroll = ScrollView(activity).noScrollbars().noScrollbars()
    private val box: LinearLayout = activity.vertical().apply { gravity = Gravity.CENTER_HORIZONTAL }
    /** Envolve o painel (para o fade ao trocar o tema) e permite arrastá-lo de qualquer ponto. */
    private val frame = DragFrame().apply {
        addView(box, android.widget.FrameLayout.LayoutParams(-1, -2))
        // folga transparente acima do painel: ao puxar para cima ele "estica" para dentro dela.
        // Sem isso o painel crescia além do topo da janela e a borda de cima saía cortada.
        setPadding(0, activity.dp(STRETCH_ROOM_DP), 0, 0)
        clipToPadding = false
    }

    init {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        // área de toque da aba maior que o desenho dela, para ser fácil de pegar
        val handleArea = android.widget.FrameLayout(activity).apply {
            addView(handle, android.widget.FrameLayout.LayoutParams(activity.dp(32), activity.dp(4), Gravity.CENTER))
        }
        box.addView(handleArea, LinearLayout.LayoutParams(-1, activity.dp(36)))
        box.addView(scroll, matchWrap())
        recolor(dark)
        dialog.setContentView(frame)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.32f)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setWindowAnimations(dev.reisarthur.papyrus.R.style.SheetWindow)
            // o painel desce até a borda da tela (atrás da barra de navegação) em vez de parar
            // acima dela e deixar um "buraco"; o conteúdo recebe a altura da barra como margem
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                setDecorFitsSystemWindows(false)
                box.setOnApplyWindowInsetsListener { v, insets ->
                    v.setPadding(0, 0, 0, insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom)
                    insets
                }
            }
        }
    }

    /** Troca o conteúdo mantendo a rolagem (trocar o tema não volta o painel para o topo). */
    fun setContent(content: View) {
        val y = scroll.scrollY
        scroll.removeAllViews()
        scroll.addView(content)
        // antes do próximo desenho o conteúdo novo já foi medido e a rolagem pode voltar
        if (y > 0) scroll.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                scroll.viewTreeObserver.removeOnPreDrawListener(this)
                scroll.scrollTo(0, y)
                return true
            }
        })
    }

    fun recolor(dark: Boolean) {
        val colors = AppColors(dark)
        box.background = roundRect(colors.surfaceContainerLow, 0f).apply {
            cornerRadii = floatArrayOf(activity.dpf(28), activity.dpf(28), activity.dpf(28), activity.dpf(28), 0f, 0f, 0f, 0f)
        }
        handle.background = roundRect((colors.onSurfaceVariant and 0x00FFFFFF) or 0x66000000, activity.dpf(2))
        if (android.os.Build.VERSION.SDK_INT < 30) {
            @Suppress("DEPRECATION")
            dialog.window?.navigationBarColor = colors.surfaceContainerLow
        }
    }

    /** Troca cores/conteúdo com fade (mesma duração do fade do livro). */
    fun crossfade(change: () -> Unit) = crossfade(frame, box, change = change)

    /** O painel como área de fade, para trocar junto com outra (veja [crossfade] com lista). */
    val fadeTarget get() = FadeTarget(frame, box)

    fun setOnDismissListener(l: (() -> Unit)?) = dialog.setOnDismissListener(l?.let { f -> android.content.DialogInterface.OnDismissListener { f() } })
    fun show() = dialog.show()
    fun dismiss() = dialog.dismiss()

    /**
     * Arrasto do painel a partir de qualquer ponto dele. Toques e cliques continuam indo para os
     * botões; só um movimento vertical claro vira arrasto, e só quando a rolagem interna já está
     * no limite nessa direção (senão quem rola é o conteúdo).
     * Para baixo: o painel segue o dedo e fecha se desceu bastante (ou rápido). Para cima: o painel
     * não se move, só estica de leve a partir da base e volta, como o efeito de fim de rolagem.
     */
    private inner class DragFrame : android.widget.FrameLayout(activity) {
        private val slop = android.view.ViewConfiguration.get(activity).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var dragging = false
        private var velocity: android.view.VelocityTracker? = null
        /** O toque começou na folga acima do painel (conta como "tocar fora": fecha). */
        private var downOutside = false

        override fun onInterceptTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    dragging = false
                    box.animate().cancel()
                    velocity?.recycle()
                    velocity = android.view.VelocityTracker.obtain().apply { addMovement(e) }
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    velocity?.addMovement(e)
                    val dy = e.rawY - downY
                    val dx = e.rawX - downX
                    val vertical = kotlin.math.abs(dy) > slop && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.2f
                    val atLimit = if (dy > 0) !scroll.canScrollVertically(-1) else !scroll.canScrollVertically(1)
                    if (vertical && atLimit) {
                        dragging = true
                        downY = e.rawY // começa a contar daqui: o painel não dá salto
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
            }
            return dragging
        }

        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    // área vazia do painel (começa um possível arrasto) ou a folga acima dele
                    downOutside = e.y < box.top + box.translationY
                    return true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    velocity?.addMovement(e)
                    val dy = e.rawY - downY
                    if (!dragging && kotlin.math.abs(dy) > slop) { dragging = true; downY = e.rawY }
                    if (dragging) {
                        val d = e.rawY - downY
                        if (d >= 0) {
                            box.translationY = d
                            box.scaleY = 1f
                        } else {
                            // para cima o painel não sai do lugar: só "estica" um pouquinho a partir da
                            // base, como o efeito de fim de rolagem do Android (no máximo 3%)
                            box.translationY = 0f
                            box.pivotY = box.height.toFloat()
                            box.scaleY = 1f + 0.03f * (1f - 1f / (1f - d / activity.dpf(120)))
                        }
                    }
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    val vt = velocity
                    vt?.addMovement(e)
                    vt?.computeCurrentVelocity(1000)
                    if (downOutside && !dragging && e.actionMasked == android.view.MotionEvent.ACTION_UP) {
                        downOutside = false
                        vt?.recycle(); velocity = null
                        dialog.cancel() // toque fora do painel, como antes da folga existir
                        return true
                    }
                    downOutside = false
                    val fling = (vt?.yVelocity ?: 0f) > 1200f && box.translationY > 0f
                    box.pivotY = box.height.toFloat()
                    vt?.recycle()
                    velocity = null
                    dragging = false
                    if (box.translationY > box.height * 0.25f || fling) {
                        box.animate().translationY(box.height.toFloat()).setDuration(180).withEndAction {
                            // já saiu da tela pelo arrasto: fecha sem a animação de saída da janela
                            dialog.window?.setWindowAnimations(0)
                            dialog.dismiss()
                        }.start()
                    } else {
                        box.animate().translationY(0f).scaleY(1f).setDuration(220)
                            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                    }
                }
            }
            return true
        }
    }
}

/** Altura da folga acima do painel; cobre o "esticão" máximo (3% da altura do painel). */
private const val STRETCH_ROOM_DP = 32

fun Activity.bottomSheet(dark: Boolean, content: View): BottomSheet = BottomSheet(this, dark).apply { setContent(content) }

/** Uma opção de [showOptionsSheet]: ícone, título e (opcional) uma linha explicando. */
class SheetOption(val icon: Int, val title: String, val subtitle: String? = null, val action: () -> Unit)

/**
 * Painel de baixo com uma lista de opções em blocos separados por um vão fino (estilo Material 3
 * Expressive): o primeiro bloco arredondado em cima, o último embaixo, os do meio quase retos.
 */
fun Activity.showOptionsSheet(dark: Boolean, title: String, options: List<SheetOption>) {
    val colors = AppColors(dark)
    val outer = dpf(28)
    val inner = dpf(4)
    val list = vertical().apply { setPadding(dp(16), 0, dp(16), dp(16)) }
    val sheet = bottomSheet(dark, list)
    list.addView(text(title, 22f, colors.onSurface).apply {
        maxLines = 2
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(dp(8), dp(4), dp(8), dp(16))
    })
    options.forEachIndexed { i, option ->
        val top = if (i == 0) outer else inner
        val bottom = if (i == options.lastIndex) outer else inner
        val shape = roundRect(colors.surfaceContainerHigh, 0f).apply {
            cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
        }
        val row = horizontal().apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            minimumHeight = dp(60)
            setPadding(dp(22), dp(14), dp(20), dp(14))
            ripple(colors.stateLayer(colors.onSurface), shape)
            addView(android.widget.ImageView(context).apply {
                setImageResource(option.icon)
                setColorFilter(colors.onSurface)
            }, android.widget.LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(20) })
            addView(vertical().apply {
                addView(text(option.title, 16f, colors.onSurface).apply {
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                })
                option.subtitle?.let { addView(text(it, 14f, colors.onSurfaceVariant)) }
            }, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
            setOnClickListener { sheet.dismiss(); option.action() }
        }
        list.addView(row, android.widget.LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(2) })
    }
    sheet.show()
}

/** Diálogo de tela cheia (busca, sumário). */
fun Activity.fullScreenDialog(dark: Boolean, content: View): Dialog {
    val dialog = Dialog(
        this,
        if (dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar,
    )
    dialog.setContentView(content)
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(AppColors(dark).surface))
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        // entra pela direita e, ao voltar, sai deslizando para a direita
        setWindowAnimations(dev.reisarthur.papyrus.R.style.SlideWindow)
    }
    return dialog
}

/** Item de menu: ícone opcional, rótulo e ação. */
class MenuEntry(val icon: Int?, val label: String, val action: () -> Unit)

/**
 * Menu suspenso do Material 3 (surfaceContainer, cantos de 4 dp, itens de 48 dp),
 * aberto alinhado ao canto do botão que o chamou.
 */
fun Activity.showM3Menu(anchor: View, dark: Boolean, entries: List<MenuEntry>, width: Int? = null): PopupWindow {
    val colors = AppColors(dark)
    lateinit var popup: PopupWindow
    val list = vertical().apply {
        background = roundRect(colors.surfaceContainer, dpf(12))
        setPadding(0, dp(8), 0, dp(8))
        elevation = dpf(3)
    }
    entries.forEach { e ->
        val row = horizontal().apply {
            setPadding(dp(16), 0, dp(24), 0)
            minimumHeight = dp(48)
            ripple(colors.stateLayer(colors.onSurface))
            setOnClickListener { popup.dismiss(); e.action() }
        }
        if (e.icon != null) {
            row.addView(ImageView(this).apply {
                setImageResource(e.icon)
                setColorFilter(colors.onSurfaceVariant)
            }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(14) })
        }
        row.addView(text(e.label, 15f, colors.onSurface))
        list.addView(row, LinearLayout.LayoutParams(-1, -2))
    }
    list.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
    val menuWidth = width ?: maxOf(list.measuredWidth, dp(200))
    popup = PopupWindow(list, menuWidth, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        elevation = dpf(3)
        isOutsideTouchable = true
    }
    val loc = IntArray(2)
    anchor.getLocationInWindow(loc)
    val screenH = resources.displayMetrics.heightPixels
    val opensUp = loc[1] > screenH / 2
    // a janela em si só some num fade ao fechar; a abertura é animada no conteúdo (abaixo)
    popup.animationStyle = R.style.MenuFade
    revealMenu(list, opensUp, dpf(12))
    if (opensUp) {
        // botão na metade de baixo (barra inferior do leitor): o menu abre para cima
        val x = (loc[0] + anchor.width - menuWidth).coerceAtLeast(dp(8))
        val y = (loc[1] - list.measuredHeight - dp(8)).coerceAtLeast(dp(8))
        popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
    } else {
        popup.showAsDropDown(anchor, anchor.width - menuWidth, if (width != null) dp(4) else -anchor.height + dp(4))
    }
    return popup
}

/**
 * Abertura do menu como no Material 3: o cartão "desenrola" a partir do botão (cresce na altura
 * sem esticar o conteúdo, com a sombra acompanhando) e os itens aparecem em cascata.
 */
internal fun revealMenu(list: LinearLayout, fromBottom: Boolean, radius: Float) {
    var reveal = 0f
    list.outlineProvider = object : android.view.ViewOutlineProvider() {
        override fun getOutline(view: View, outline: android.graphics.Outline) {
            val h = (view.height * reveal).toInt().coerceAtLeast(1)
            if (fromBottom) outline.setRoundRect(0, view.height - h, view.width, view.height, radius)
            else outline.setRoundRect(0, 0, view.width, h, radius)
        }
    }
    list.clipToOutline = true
    android.animation.ValueAnimator.ofFloat(0.25f, 1f).apply {
        duration = 260
        interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
        addUpdateListener { reveal = it.animatedValue as Float; list.invalidateOutline() }
        start()
    }
    val shift = list.context.resources.displayMetrics.density * 6 * (if (fromBottom) 1 else -1)
    for (k in 0 until list.childCount) {
        // os itens mais perto do botão aparecem primeiro
        val order = if (fromBottom) list.childCount - 1 - k else k
        list.getChildAt(k).apply {
            alpha = 0f
            translationY = shift
            animate().alpha(1f).translationY(0f).setStartDelay(30L + order * 22L).setDuration(180)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
    }
}

/** Controle de um [segmented]: muda a seleção por código (com ou sem animação). */
class SegmentedState(val select: (index: Int, animate: Boolean) -> Unit)

/** Seleciona o botão [index] de um [segmented]. */
fun LinearLayout.selectSegment(index: Int, animate: Boolean = true) = (tag as? SegmentedState)?.select?.invoke(index, animate)

/**
 * ✓ que "nasce" do centro: a largura ocupada no botão e o tamanho do desenho crescem juntos
 * (de 0 a 1 em [t]), então o texto desliza para o lado em vez de pular.
 */
private class GrowingCheck(private val icon: android.graphics.drawable.Drawable, private val size: Int) : android.graphics.drawable.Drawable() {
    var t = 0f
        set(v) { field = v; setBounds(0, 0, (size * v).toInt(), size); invalidateSelf() }

    override fun draw(canvas: android.graphics.Canvas) {
        if (t <= 0f) return
        val cx = bounds.exactCenterX(); val cy = bounds.exactCenterY()
        canvas.save()
        canvas.scale(t, t, cx, cy)
        icon.setBounds((cx - size / 2f).toInt(), (cy - size / 2f).toInt(), (cx + size / 2f).toInt(), (cy + size / 2f).toInt())
        icon.alpha = (255 * t).toInt()
        icon.draw(canvas)
        canvas.restore()
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

/**
 * Botões segmentados do M3: o escolhido fica em secondaryContainer com um ✓. Ao trocar, o fundo e
 * o texto mudam de cor suavemente e o ✓ cresce no novo enquanto encolhe no antigo.
 */
fun Activity.segmented(
    dark: Boolean,
    options: List<String>,
    selected: Int,
    heightDp: Int = 40,
    onPick: (Int) -> Unit,
): LinearLayout {
    val colors = AppColors(dark)
    val row = horizontal()
    val views = ArrayList<TextView>()
    val fills = ArrayList<android.graphics.drawable.GradientDrawable>()
    val checks = ArrayList<GrowingCheck>()
    val argb = android.animation.ArgbEvaluator()
    var current = selected
    var running: android.animation.ValueAnimator? = null

    /** Botão [i] entre desligado (0) e ligado (1). */
    fun state(i: Int, t: Float) {
        fills[i].setColor(argb.evaluate(t, Color.TRANSPARENT, colors.secondaryContainer) as Int)
        views[i].setTextColor(argb.evaluate(t, colors.onSurface, colors.onSecondaryContainer) as Int)
        checks[i].t = t
        views[i].compoundDrawablePadding = (dp(8) * t).toInt()
        views[i].setCompoundDrawablesRelative(checks[i], null, null, null)
    }

    fun select(sel: Int, animate: Boolean) {
        running?.end()
        val old = current
        current = sel
        if (!animate || old == sel) {
            views.indices.forEach { state(it, if (it == sel) 1f else 0f) }
            return
        }
        running = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 250
            interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f) // "emphasized" do M3
            addUpdateListener { a ->
                val t = a.animatedValue as Float
                state(sel, t)
                state(old, 1f - t)
            }
            start()
        }
    }

    val r = dpf(heightDp / 2f)
    options.forEachIndexed { i, label ->
        val radii = when {
            options.size == 1 -> floatArrayOf(r, r, r, r, r, r, r, r)
            i == 0 -> floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
            i == options.lastIndex -> floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
            else -> FloatArray(8)
        }
        val fill = roundRect(Color.TRANSPARENT, 0f, colors.outline, dp(1)).apply { cornerRadii = radii }
        val icon = getDrawable(R.drawable.ic_check)!!.mutate().apply { setTint(colors.onSecondaryContainer) }
        val v = text(label, if (heightDp >= 48) 15f else 13.5f, colors.onSurface).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(dp(8), 0, dp(8), 0)
            // o toque acende só o botão (sem passar do contorno arredondado)
            foreground = android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(colors.stateLayer(colors.onSurface)), null,
                roundRect(Color.WHITE, 0f).apply { cornerRadii = radii })
            background = fill
            setOnClickListener {
                if (i == current) return@setOnClickListener
                select(i, animate = true)
                onPick(i)
            }
        }
        views += v
        fills += fill
        checks += GrowingCheck(icon, dp(18))
        row.addView(v, LinearLayout.LayoutParams(0, dp(heightDp), 1f).apply { if (i > 0) marginStart = -dp(1) })
    }
    select(selected, animate = false)
    row.tag = SegmentedState(::select)
    return row
}

/** Pinta o Switch com as cores primárias do tema. */
fun Switch.tintM3(colors: AppColors) {
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    thumbTintList = ColorStateList(states, intArrayOf(colors.onPrimary, colors.outline))
    trackTintList = ColorStateList(states, intArrayOf(colors.primary, colors.surfaceContainerHighest))
}

/**
 * Interruptor do Material 3 (o Switch do Android é o antigo, fininho): trilho de 52×32dp e uma
 * bolinha com ícone (X desligado, ✓ ligado) que desliza ao ligar, com as cores passando suavemente.
 */
class M3Switch(context: android.content.Context, private val colors: AppColors) : View(context) {
    var isChecked = false
        private set
    var onChange: ((Boolean) -> Unit)? = null
    private var t = 0f // 0 = desligado, 1 = ligado (anima entre os dois)
    private var anim: android.animation.ValueAnimator? = null
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val argb = android.animation.ArgbEvaluator()
    private val d = context.resources.displayMetrics.density

    init {
        isClickable = true
        setOnClickListener { setChecked(!isChecked, animate = true, notify = true) }
    }

    fun setChecked(on: Boolean, animate: Boolean = false, notify: Boolean = false) {
        if (on == isChecked && !animate) { t = if (on) 1f else 0f; invalidate(); return }
        isChecked = on
        anim?.cancel()
        if (!animate) { t = if (on) 1f else 0f; invalidate() } else {
            anim = android.animation.ValueAnimator.ofFloat(t, if (on) 1f else 0f).apply {
                duration = 220
                interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
                addUpdateListener { t = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        if (notify) onChange?.invoke(on)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension((52 * d).toInt(), (32 * d).toInt())

    override fun onDraw(canvas: android.graphics.Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = h / 2
        // trilho: contorno quando desligado, preenchido com a cor principal quando ligado
        paint.style = android.graphics.Paint.Style.FILL
        paint.color = argb.evaluate(t, colors.surfaceContainerHighest, colors.primary) as Int
        canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
        if (t < 1f) {
            paint.style = android.graphics.Paint.Style.STROKE
            paint.strokeWidth = 2 * d
            paint.color = colors.outline
            paint.alpha = (255 * (1 - t)).toInt()
            canvas.drawRoundRect(d, d, w - d, h - d, r - d, r - d, paint)
            paint.alpha = 255
        }
        // bolinha com ícone (variante do M3 com ícones): 24dp nos dois estados, da esquerda para
        // a direita; dentro, o X (desligado) se desfaz enquanto o ✓ (ligado) aparece
        paint.style = android.graphics.Paint.Style.FILL
        val cx = r + (w - 2 * r) * t
        val cy = h / 2
        paint.color = argb.evaluate(t, colors.outline, colors.onPrimary) as Int
        canvas.drawCircle(cx, cy, 12 * d, paint)

        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = 2 * d
        paint.strokeCap = android.graphics.Paint.Cap.ROUND
        paint.strokeJoin = android.graphics.Paint.Join.ROUND
        paint.color = argb.evaluate(t, colors.surfaceContainerHighest, colors.onPrimaryContainer) as Int
        val color = paint.color
        if (t < 1f) {
            paint.alpha = (255 * (1 - t)).toInt()
            val s = 4 * d * (1 - 0.4f * t) // encolhe enquanto some
            canvas.drawLine(cx - s, cy - s, cx + s, cy + s, paint)
            canvas.drawLine(cx + s, cy - s, cx - s, cy + s, paint)
        }
        if (t > 0f) {
            paint.color = color
            paint.alpha = (255 * t).toInt()
            icon.rewind()
            val k = d * (0.6f + 0.4f * t) // cresce enquanto aparece
            icon.moveTo(cx - 4.5f * k, cy + 0.2f * k)
            icon.lineTo(cx - 1.3f * k, cy + 3.4f * k)
            icon.lineTo(cx + 4.8f * k, cy - 3.2f * k)
            canvas.drawPath(icon, paint)
        }
        paint.alpha = 255
    }

    private val icon = android.graphics.Path()
}

/**
 * Caixa de marcar do Material 3: quadradinho de 18dp com borda quando vazio; marcado, ele se
 * preenche com a cor principal e o ✓ "cresce" do centro.
 */
class CheckMark(context: android.content.Context, private val colors: AppColors) : View(context) {
    private var t = 0f // 0 = vazio, 1 = marcado
    private val d = resources.displayMetrics.density
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val rect = android.graphics.RectF()
    private val check = android.graphics.Path()
    private val argb = android.animation.ArgbEvaluator()

    fun setChecked(on: Boolean, animate: Boolean = true) {
        val target = if (on) 1f else 0f
        if (!animate) { t = target; invalidate(); return }
        android.animation.ValueAnimator.ofFloat(t, target).apply {
            duration = 180
            interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val size = 18 * d
        val l = (width - size) / 2
        val tp = (height - size) / 2
        rect.set(l, tp, l + size, tp + size)
        val r = 2 * d
        // fundo: transparente → cor principal
        if (t > 0f) {
            paint.style = android.graphics.Paint.Style.FILL
            paint.color = colors.primary
            paint.alpha = (255 * t).toInt()
            canvas.drawRoundRect(rect, r, r, paint)
        }
        // borda: só enquanto vazio (some ao preencher)
        if (t < 1f) {
            paint.style = android.graphics.Paint.Style.STROKE
            paint.strokeWidth = 2 * d
            paint.color = argb.evaluate(t, colors.onSurfaceVariant, colors.primary) as Int
            rect.inset(d, d)
            canvas.drawRoundRect(rect, r, r, paint)
            rect.inset(-d, -d)
        }
        // ✓ crescendo do centro
        if (t > 0f) {
            paint.style = android.graphics.Paint.Style.STROKE
            paint.strokeWidth = 2 * d
            paint.strokeCap = android.graphics.Paint.Cap.ROUND
            paint.strokeJoin = android.graphics.Paint.Join.ROUND
            paint.color = colors.onPrimary
            paint.alpha = 255
            canvas.save()
            canvas.scale(t, t, rect.centerX(), rect.centerY())
            check.reset()
            check.moveTo(l + size * 0.22f, tp + size * 0.52f)
            check.lineTo(l + size * 0.42f, tp + size * 0.72f)
            check.lineTo(l + size * 0.78f, tp + size * 0.32f)
            canvas.drawPath(check, paint)
            canvas.restore()
        }
    }
}
