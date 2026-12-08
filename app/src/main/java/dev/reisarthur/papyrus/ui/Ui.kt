package dev.reisarthur.papyrus.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Pequenos atalhos para montar interface em código (sem XML), mantendo tudo tipado.
 */
fun Context.dp(v: Number): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

fun Context.dpf(v: Number): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics)

/** Escuro ou claro conforme o tema escolhido nas Configurações (ou o do sistema). */
fun Context.isNightMode(): Boolean = when (dev.reisarthur.papyrus.data.Prefs.appTheme) {
    dev.reisarthur.papyrus.data.Prefs.AppTheme.LIGHT -> false
    dev.reisarthur.papyrus.data.Prefs.AppTheme.DARK -> true
    dev.reisarthur.papyrus.data.Prefs.AppTheme.SYSTEM ->
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
}

/** Ícones da barra de status/navegação escuros no tema claro e claros no escuro. */
fun android.view.Window.systemBarIcons(dark: Boolean) {
    if (android.os.Build.VERSION.SDK_INT >= 30) {
        val light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        insetsController?.setSystemBarsAppearance(if (dark) 0 else light, light)
    } else {
        @Suppress("DEPRECATION")
        decorView.systemUiVisibility = if (dark) decorView.systemUiVisibility and android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        else decorView.systemUiVisibility or android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
    }
}

/**
 * Papéis de cor do Material 3 (Material You).
 * No Android 12+ vêm das cores dinâmicas do sistema (derivadas do papel de parede);
 * antes disso, uma paleta fixa gerada a partir do vermelho do ícone.
 */
class AppColors(val dark: Boolean) {
    val primary: Int
    val onPrimary: Int
    val primaryContainer: Int
    val onPrimaryContainer: Int
    val secondaryContainer: Int
    val onSecondaryContainer: Int
    val surface: Int
    val surfaceContainerLow: Int
    val surfaceContainer: Int
    val surfaceContainerHigh: Int
    val surfaceContainerHighest: Int
    val onSurface: Int
    val onSurfaceVariant: Int
    val outline: Int
    val outlineVariant: Int

    init {
        val dynamic = supportsDynamic && dev.reisarthur.papyrus.data.Prefs.dynamicColors
        val scheme = when {
            // papel de parede sem cor (preto, cinza): o sistema inventa um azul acinzentado;
            // aqui ele vira cinza de verdade
            dynamic && Wallpaper.isColorless() -> if (dark) MONO_DARK else MONO_LIGHT
            dynamic -> systemScheme(dark)
            dark -> BLUE_DARK
            else -> BLUE_LIGHT
        }
        primary = scheme[0]; onPrimary = scheme[1]; primaryContainer = scheme[2]; onPrimaryContainer = scheme[3]
        secondaryContainer = scheme[4]; onSecondaryContainer = scheme[5]
        surface = scheme[6]; surfaceContainerLow = scheme[7]; surfaceContainer = scheme[8]
        surfaceContainerHigh = scheme[9]; surfaceContainerHighest = scheme[10]
        onSurface = scheme[11]; onSurfaceVariant = scheme[12]; outline = scheme[13]; outlineVariant = scheme[14]
    }

    // Nomes antigos, usados em toda a interface.
    val background get() = surface
    val text get() = onSurface
    val secondary get() = onSurfaceVariant
    val accent get() = primary
    val divider get() = outlineVariant

    /** Cor do "véu" de toque/seleção a partir de uma cor base (state layer do M3). */
    fun stateLayer(base: Int, alpha: Int = 0x1F) = (alpha shl 24) or (base and 0x00FFFFFF)

    /** Mesmo tema e mesmas cores (para saber se a tela precisa ser repintada). */
    fun sameAs(o: AppColors) = dark == o.dark && primary == o.primary && surface == o.surface

    companion object {
        // Esquemas fixos, na ordem dos campos: primary, onPrimary, primaryContainer,
        // onPrimaryContainer, secondaryContainer, onSecondaryContainer, surface,
        // surfaceContainerLow, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest,
        // onSurface, onSurfaceVariant, outline, outlineVariant.
        // Gerados com material-color-utilities: azul a partir do Material Blue (#2196F3, esquema
        // "fidelity", que mantém a cor viva) e cinza com o esquema monocromático.
        private val BLUE_LIGHT = argb(
            0xFF0061A4, 0xFFFFFFFF, 0xFF2196F3, 0xFF002C4F, 0xFFB4D4FE, 0xFF3C5C7F, 0xFFF8F9FF,
            0xFFF1F3FC, 0xFFEBEEF6, 0xFFE5E8F0, 0xFFDFE2EA, 0xFF181C22, 0xFF404752, 0xFF707883, 0xFFBFC7D4)
        private val BLUE_DARK = argb(
            0xFF9ECAFF, 0xFF003258, 0xFF2196F3, 0xFF002C4F, 0xFF2B4B6E, 0xFF9BBBE3, 0xFF0F1419,
            0xFF181C22, 0xFF1C2026, 0xFF262A30, 0xFF31353B, 0xFFDFE2EA, 0xFFBFC7D4, 0xFF89919D, 0xFF404752)
        private val MONO_LIGHT = argb(
            0xFF000000, 0xFFFFFFFF, 0xFF3B3B3B, 0xFFFFFFFF, 0xFFD4D4D4, 0xFF1B1B1B, 0xFFF9F9F9,
            0xFFF3F3F3, 0xFFEEEEEE, 0xFFE8E8E8, 0xFFE2E2E2, 0xFF1B1B1B, 0xFF474747, 0xFF777777, 0xFFC6C6C6)
        private val MONO_DARK = argb(
            0xFFFFFFFF, 0xFF1B1B1B, 0xFFD4D4D4, 0xFF000000, 0xFF474747, 0xFFE2E2E2, 0xFF131313,
            0xFF1B1B1B, 0xFF1F1F1F, 0xFF2A2A2A, 0xFF353535, 0xFFE2E2E2, 0xFFC6C6C6, 0xFF919191, 0xFF474747)

        private fun argb(vararg c: Long) = IntArray(c.size) { c[it].toInt() }

        /** Esquema a partir das cores do sistema (papel de parede), Android 12+. */
        private fun systemScheme(dark: Boolean): IntArray {
            val res = dev.reisarthur.papyrus.App.instance.resources
            fun c(id: Int) = res.getColor(id, null)
            val a1 = { tone: Int -> c(systemColor("accent1", tone)) }
            val a2 = { tone: Int -> c(systemColor("accent2", tone)) }
            val n1 = { tone: Int -> c(systemColor("neutral1", tone)) }
            val n2 = { tone: Int -> c(systemColor("neutral2", tone)) }
            return if (dark) intArrayOf(
                a1(200), a1(800), a1(700), a1(100), a2(700), a2(100), n1(900),
                blend(n1(900), n1(800), 0.25f), blend(n1(900), n1(800), 0.45f), blend(n1(900), n1(800), 0.7f), n1(800),
                n1(100), n2(200), n2(400), n2(700),
            ) else intArrayOf(
                a1(600), a1(0), a1(100), a1(900), a2(100), a2(900), n1(10),
                blend(n1(10), n1(50), 0.5f), n1(50), blend(n1(50), n1(100), 0.4f), n1(100),
                n1(900), n2(700), n2(500), n2(200),
            )
        }

        /** Cores dinâmicas existem a partir do Android 12. */
        val supportsDynamic get() = android.os.Build.VERSION.SDK_INT >= 31

        /** IDs das cores dinâmicas do sistema (android.R.color.system_*), só os tons usados. */
        @android.annotation.SuppressLint("InlinedApi")
        private fun systemColor(palette: String, tone: Int): Int = when ("$palette$tone") {
            "accent10" -> android.R.color.system_accent1_0
            "accent1100" -> android.R.color.system_accent1_100
            "accent1200" -> android.R.color.system_accent1_200
            "accent1600" -> android.R.color.system_accent1_600
            "accent1700" -> android.R.color.system_accent1_700
            "accent1800" -> android.R.color.system_accent1_800
            "accent1900" -> android.R.color.system_accent1_900
            "accent2100" -> android.R.color.system_accent2_100
            "accent2700" -> android.R.color.system_accent2_700
            "accent2900" -> android.R.color.system_accent2_900
            "neutral110" -> android.R.color.system_neutral1_10
            "neutral150" -> android.R.color.system_neutral1_50
            "neutral1100" -> android.R.color.system_neutral1_100
            "neutral1800" -> android.R.color.system_neutral1_800
            "neutral1900" -> android.R.color.system_neutral1_900
            "neutral2200" -> android.R.color.system_neutral2_200
            "neutral2400" -> android.R.color.system_neutral2_400
            "neutral2500" -> android.R.color.system_neutral2_500
            "neutral2700" -> android.R.color.system_neutral2_700
            else -> error("tom não mapeado: $palette $tone")
        }

        private fun blend(a: Int, b: Int, t: Float): Int {
            fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - t) + ((b shr shift) and 0xFF) * t).toInt()
            return Color.rgb(ch(16), ch(8), ch(0))
        }
    }
}

/**
 * O papel de parede tem cor? Com um preto ou cinza, o Android gera a paleta a partir de um azul
 * padrão, e o app ficava azul acinzentado. Lido uma vez e de novo quando o papel de parede muda.
 */
private object Wallpaper {
    @Volatile private var colorless: Boolean? = null
    private var listening = false

    fun isColorless(): Boolean = colorless ?: read().also { colorless = it }

    private fun read(): Boolean {
        val wm = android.app.WallpaperManager.getInstance(dev.reisarthur.papyrus.App.instance)
        if (!listening) {
            listening = true
            runCatching {
                wm.addOnColorsChangedListener({ _, _ -> colorless = null }, android.os.Handler(android.os.Looper.getMainLooper()))
            }
        }
        val colors = runCatching { wm.getWallpaperColors(android.app.WallpaperManager.FLAG_SYSTEM) }.getOrNull()
            ?: return false // papel de parede animado sem cores informadas: usa o do sistema
        return listOfNotNull(colors.primaryColor, colors.secondaryColor, colors.tertiaryColor).none { isColorful(it.toArgb()) }
    }

    /** Saturação e brilho suficientes para contar como cor (preto, branco e cinzas não contam). */
    private fun isColorful(argb: Int): Boolean {
        val hsv = FloatArray(3)
        Color.colorToHSV(argb, hsv)
        return hsv[1] > 0.2f && hsv[2] > 0.15f
    }
}

val Context.appColors: AppColors get() = AppColors(isNightMode())

fun Context.text(
    value: CharSequence = "",
    sizeSp: Float = 16f,
    color: Int = appColors.text,
    bold: Boolean = false,
): TextView = TextView(this).apply {
    text = value
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    setTextColor(color)
    if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
}

fun Context.vertical(padding: Int = 0, block: LinearLayout.() -> Unit = {}): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(padding, padding, padding, padding)
        block()
    }

fun Context.horizontal(block: LinearLayout.() -> Unit = {}): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        block()
    }

/**
 * Espaço flexível que empurra os vizinhos numa linha horizontal.
 * Altura 0 de propósito: uma View vazia com WRAP_CONTENT ocupa toda a altura disponível.
 */
fun Context.spacer(): View = View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 0, 1f) }

fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
fun wrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
fun weight(w: Float = 1f) = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w)

fun roundRect(color: Int, radius: Float, strokeColor: Int = 0, strokeWidth: Int = 0) =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (strokeWidth > 0) setStroke(strokeWidth, strokeColor)
    }

fun oval(color: Int, strokeColor: Int = 0, strokeWidth: Int = 0) = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(color)
    if (strokeWidth > 0) setStroke(strokeWidth, strokeColor)
}

/** Aplica o efeito de toque (ripple) padrão do Material sobre um fundo opcional. */
fun View.ripple(rippleColor: Int, content: android.graphics.drawable.Drawable? = null, mask: android.graphics.drawable.Drawable? = null) {
    background = RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask ?: content ?: roundRect(Color.WHITE, 0f))
    isClickable = true
    isFocusable = true
}

/**
 * Material 3 Expressive: enquanto o botão está pressionado, os cantos de [shape] (o fundo dele)
 * diminuem até [pressedRadius] e voltam ao soltar. Não consome o toque (clique e ripple seguem).
 */
@android.annotation.SuppressLint("ClickableViewAccessibility")
fun View.squishCornersOnPress(shape: android.graphics.drawable.GradientDrawable, pressedRadius: Float) {
    val normal = shape.cornerRadius
    var anim: android.animation.ValueAnimator? = null
    fun animateTo(target: Float, ms: Long) {
        anim?.cancel()
        anim = android.animation.ValueAnimator.ofFloat(shape.cornerRadius, target).apply {
            duration = ms
            interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener { shape.cornerRadius = it.animatedValue as Float; invalidate() }
            start()
        }
    }
    setOnTouchListener { _, e ->
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> animateTo(pressedRadius, 120)
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> animateTo(normal, 320)
        }
        false
    }
}

/** Botão de texto simples no estilo "flat" do Material. */
fun Context.flatButton(label: String, color: Int = appColors.accent, onClick: () -> Unit): TextView =
    text(label, 14f, color, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(10), dp(14), dp(10))
        ripple(0x33000000 or (color and 0xFFFFFF), mask = roundRect(Color.WHITE, dpf(20)))
        setOnClickListener { onClick() }
    }

/** Uma área a trocar com fade: [target] dentro de [container] (veja [crossfade]). */
class FadeTarget(val container: android.widget.FrameLayout, val target: View, val keep: View? = null)

/**
 * Transição em fade: tira uma "foto" de [target], cobre a tela com ela, aplica [change] por baixo
 * e faz a foto sumir aos poucos. Serve para qualquer troca visual brusca (ex.: tema).
 * [container] precisa ser um FrameLayout que contém [target] (ou o próprio [target]).
 */
fun crossfade(container: android.widget.FrameLayout, target: View, durationMs: Long = 220, keep: View? = null, change: () -> Unit) =
    crossfade(listOf(FadeTarget(container, target, keep)), durationMs, change)

/**
 * Fade de várias áreas ao mesmo tempo (ex.: o livro e o painel de tema, que são janelas
 * diferentes). Todas as "fotos" são tiradas antes de [change], que roda uma vez só (o trabalho
 * pesado fica antes da animação começar), e um único animador apaga todas juntas: nenhuma área
 * troca um quadro antes da outra.
 */
fun crossfade(targets: List<FadeTarget>, durationMs: Long = 220, change: () -> Unit) {
    val covers = targets.mapNotNull { coverFor(it) }
    change()
    if (covers.isEmpty()) return
    android.animation.ValueAnimator.ofFloat(1f, 0f).apply {
        duration = durationMs
        interpolator = android.view.animation.DecelerateInterpolator()
        addUpdateListener { a -> covers.forEach { it.second.alpha = a.animatedValue as Float } }
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                covers.forEach { (shot, cover) -> (cover.parent as? ViewGroup)?.removeView(cover); shot.recycle() }
            }
        })
        start()
    }
}

/** Põe por cima do alvo uma "foto" dele como está agora (null se ainda não tem tamanho). */
private fun coverFor(t: FadeTarget): Pair<android.graphics.Bitmap, android.widget.ImageView>? {
    val target = t.target
    val container = t.container
    val keep = t.keep
    if (target.width == 0 || target.height == 0) return null
    val shot = android.graphics.Bitmap.createBitmap(target.width, target.height, android.graphics.Bitmap.Config.ARGB_8888)
    target.draw(android.graphics.Canvas(shot))
    // [keep]: um "buraco" na foto onde está essa view; a versão nova dela aparece direto, sem
    // misturar com a antiga (ela mesma anima a mudança)
    if (keep != null && keep.isShown && keep.width > 0) {
        val at = IntArray(2).also(keep::getLocationInWindow)
        val origin = IntArray(2).also(target::getLocationInWindow)
        val x = (at[0] - origin[0]).toFloat()
        val y = (at[1] - origin[1]).toFloat()
        val r = keep.height / 2f
        android.graphics.Canvas(shot).drawRoundRect(x, y, x + keep.width, y + keep.height, r, r,
            android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
            })
    }
    // a "foto" é filha do container, que a posiciona já dentro do recuo (padding) dele: desconta
    // o recuo para ela cair exatamente em cima do alvo (senão ficava deslocada e "pulava")
    val cover = android.widget.ImageView(container.context).apply {
        setImageBitmap(shot)
        translationX = if (target === container) 0f else target.left + target.translationX - container.paddingLeft
        translationY = if (target === container) 0f else target.top + target.translationY - container.paddingTop
        scaleType = android.widget.ImageView.ScaleType.FIT_XY
        // mesma escala do alvo (o painel "estica" ao puxar): a foto acompanha
        pivotX = target.pivotX; pivotY = target.pivotY
        scaleX = target.scaleX; scaleY = target.scaleY
    }
    container.addView(cover, android.widget.FrameLayout.LayoutParams(target.width, target.height))
    return shot to cover
}

/** Sem barras de rolagem (o app não mostra nenhuma; o tema já as deixa invisíveis, isto garante). */
fun <T : View> T.noScrollbars(): T = apply {
    isVerticalScrollBarEnabled = false
    isHorizontalScrollBarEnabled = false
}
