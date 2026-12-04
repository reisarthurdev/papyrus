package dev.reisarthur.papyrus.library

import dev.reisarthur.papyrus.ui.CoverZoom
import android.view.ViewGroup
import android.view.MotionEvent
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.reisarthur.papyrus.R
import dev.reisarthur.papyrus.data.Book
import dev.reisarthur.papyrus.data.Backup
import dev.reisarthur.papyrus.data.BookFiles
import dev.reisarthur.papyrus.data.BookStatus
import dev.reisarthur.papyrus.data.Database
import dev.reisarthur.papyrus.data.Prefs
import dev.reisarthur.papyrus.data.Shelf
import dev.reisarthur.papyrus.reader.ReaderActivity
import dev.reisarthur.papyrus.ui.LoadingIndicator
import dev.reisarthur.papyrus.ui.MenuEntry
import dev.reisarthur.papyrus.ui.alert
import dev.reisarthur.papyrus.ui.AppColors
import dev.reisarthur.papyrus.ui.CheckMark
import dev.reisarthur.papyrus.ui.appColors
import dev.reisarthur.papyrus.ui.crossfade
import dev.reisarthur.papyrus.ui.systemBarIcons
import dev.reisarthur.papyrus.ui.dp
import dev.reisarthur.papyrus.ui.dpf
import dev.reisarthur.papyrus.ui.flatButton
import dev.reisarthur.papyrus.ui.horizontal
import dev.reisarthur.papyrus.ui.isNightMode
import dev.reisarthur.papyrus.ui.oval
import dev.reisarthur.papyrus.ui.ripple
import dev.reisarthur.papyrus.ui.roundRect
import dev.reisarthur.papyrus.ui.showM3Menu
import dev.reisarthur.papyrus.ui.text
import dev.reisarthur.papyrus.ui.vertical
import dev.reisarthur.papyrus.ui.weight
import dev.reisarthur.papyrus.util.Bg
import dev.reisarthur.papyrus.ui.noScrollbars

/**
 * Tela inicial, com três abas na barra de baixo (Material 3):
 * - Biblioteca: livros lidos por último em destaque + todos os livros (ordenar/filtrar);
 * - Estantes: prateleiras do usuário, em carrosséis;
 * - Configurações: pasta, atualizar, tema do app e exportar dados.
 * Os livros vêm da pasta escolhida pelo usuário; nada é baixado da internet.
 */
class LibraryActivity : Activity(), LibraryManager.Listener, HomeHost {

    /** Cores do tema atual; trocadas (junto com todas as views) quando o tema do app muda. */
    override var colors = AppColors(false)
        private set
    override val covers by lazy { Covers(this) }
    private val db get() = Database.instance
    private var data = HomeData(emptyList(), emptyList(), emptyMap())
    private lateinit var status: TextView
    private lateinit var statusBar: LinearLayout
    private lateinit var title: TextView
    /** Segundo título, usado só durante o deslize entre abas. */
    private lateinit var spareTitle: TextView
    private lateinit var titleBar: FrameLayout
    private lateinit var empty: LinearLayout
    /** Rolagem em volta da tela vazia: só existe para dar a "esticadinha" ao puxar, como na lista. */
    private lateinit var emptyScroll: ScrollView
    private lateinit var pager: SwipePager
    private lateinit var nav: LinearLayout
    /** Lupa da Biblioteca e o campo de busca que toma o lugar do título. */
    private lateinit var searchButton: ImageView
    /** Botão "+" (nova estante), só na aba Estantes. */
    private lateinit var addShelfButton: ImageView
    private lateinit var searchBox: LinearLayout
    private lateinit var searchInput: android.widget.EditText
    /** Busca aberta (ou abrindo): o campo está visível e não está no meio do fechamento. */
    private var searching = false
    private lateinit var tabs: List<HomeTab>
    private var current = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = savedInstanceState?.getInt(STATE_TAB) ?: 0
        colors = appColors
        setContent()
        selectTab(current, animate = false)
        LibraryManager.addListener(this)
        // importação que já estava rodando (app reaberto no meio dela): mostra o progresso atual
        showStatus(LibraryManager.status)
        if (Prefs.libraryTreeUri != null) LibraryManager.scan(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_TAB, current)
    }

    override fun onResume() {
        super.onResume()
        CoverZoom.clear(window.decorView as ViewGroup) // capa da abertura do livro, se sobrou
        openingFromCover = false
        showStatus(LibraryManager.status)
        reload()
    }

    override fun onDestroy() {
        super.onDestroy()
        LibraryManager.removeListener(this)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // voltar fecha a busca; nas outras abas, leva para a Biblioteca antes de sair
        if (searching) closeSearch() else if (current != 0) selectTab(0) else @Suppress("DEPRECATION") super.onBackPressed()
    }

    override fun onLibraryChanged(status: String?, listChanged: Boolean) {
        showStatus(status)
        if (listChanged) reload()
    }

    /** Lê livros e estantes de uma vez e atualiza as abas. */
    private fun reload() {
        Bg.load({ HomeData(db.books(), db.shelves(), db.shelvesOfBooks()) }) { r ->
            data = r.getOrNull() ?: return@load
            bindAll()
        }
    }

    private fun bindAll() {
        tabs.forEach { it.bind(data) }
        updateEmptyState()
    }

    // ---------------- Interface ----------------

    /** Põe a tela montada e acerta os ícones das barras do sistema (precisa da janela já com conteúdo). */
    private fun setContent() {
        setContentView(buildViews())
        window.systemBarIcons(colors.dark)
    }

    /** Monta a tela toda com as [colors] atuais (de novo a cada troca de tema). */
    private fun buildViews(): View {
        tabs = listOf(LibraryTab(this, this), ShelvesTab(this, this), SettingsTab(this, this))
        navItems.clear()
        val root = vertical().apply { setBackgroundColor(colors.surface) }

        // barra superior: título da aba (desliza para o lado ao trocar de aba)
        val bar = FrameLayout(this).apply {
            minimumHeight = dp(64)
            setPadding(dp(20), dp(8), dp(20), dp(8))
            clipToPadding = false // o campo de busca ocupa um pouco do recuo das laterais
        }
        // dois títulos: na troca de aba um sai e o outro entra, deslizando juntos
        title = text(TAB_TITLES[current], 30f, colors.onSurface)
        spareTitle = text("", 30f, colors.onSurface).apply { visibility = View.INVISIBLE }
        for (t in listOf(title, spareTitle)) {
            t.maxLines = 1
            bar.addView(t, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.START))
        }
        titleBar = bar
        searchButton = ImageView(this).apply {
            setImageResource(R.drawable.ic_search)
            setColorFilter(colors.onSurfaceVariant)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            ripple(colors.stateLayer(colors.onSurface), mask = oval(Color.WHITE))
            contentDescription = "Pesquisar livros"
            setOnClickListener { openSearch() }
        }
        bar.addView(searchButton, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = -dp(12) })
        searchBox = buildSearchBox()
        // 48dp = altura útil da barra: abrir a busca não muda a altura dela (antes, 52dp faziam a
        // tela inteira descer 4dp por um instante, o "flicker")
        bar.addView(searchBox, FrameLayout.LayoutParams(-1, dp(48), Gravity.CENTER_VERTICAL).apply { marginStart = -dp(8); marginEnd = -dp(8) })
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))

        statusBar = horizontal().apply {
            setPadding(dp(16), dp(10), dp(16), dp(10))
            visibility = View.GONE
            background = roundRect(colors.secondaryContainer, dpf(16))
            addView(LoadingIndicator(context).apply { color = colors.onSecondaryContainer },
                LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(12) })
        }
        status = text("", 13f, colors.onSecondaryContainer).apply { maxLines = 2 }
        statusBar.addView(status, weight())
        root.addView(statusBar, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), 0, dp(16), dp(8)) })

        empty = buildEmptyState()
        emptyScroll = ScrollView(this).noScrollbars().apply {
            overScrollMode = View.OVER_SCROLL_ALWAYS // estica mesmo sem nada para rolar
            isFillViewport = true                    // ocupa a tela toda: o conteúdo fica centralizado
            isVerticalScrollBarEnabled = false
            setBackgroundColor(colors.surface)
            addView(FrameLayout(context).apply {
                addView(empty, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
            }, FrameLayout.LayoutParams(-1, -1))
        }
        // abas lado a lado: tocar na barra de baixo ou deslizar o dedo troca de aba.
        // A tela de "escolher pasta" faz parte da página da Biblioteca (desliza junto com ela).
        pager = SwipePager(this).apply {
            setBackgroundColor(colors.surface)
            addPage(FrameLayout(context).apply {
                addView(tabs[0].view, FrameLayout.LayoutParams(-1, -1))
                addView(emptyScroll, FrameLayout.LayoutParams(-1, -1))
            })
            tabs.drop(1).forEach { addPage(it.view) }
            onPageSelected = { selectTab(it, animate = false) }
        }
        // botão "+" das Estantes, por cima das páginas no canto de baixo
        addShelfButton = ImageView(this).apply {
            setImageResource(R.drawable.ic_add)
            setColorFilter(colors.onPrimaryContainer)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            ripple(colors.stateLayer(colors.onPrimaryContainer), roundRect(colors.primaryContainer, dpf(16)))
            elevation = dpf(3)
            contentDescription = "Nova estante"
            visibility = if (current == SHELVES) View.VISIBLE else View.INVISIBLE
            setOnClickListener { newShelf() }
        }
        root.addView(FrameLayout(this).apply {
            addView(pager, FrameLayout.LayoutParams(-1, -1))
            addView(addShelfButton, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(16), dp(16)) })
        }, LinearLayout.LayoutParams(-1, 0, 1f))

        nav = buildNavBar()
        root.addView(nav, LinearLayout.LayoutParams(-1, -2))

        // conteúdo desenha atrás das barras do sistema: compensa com padding (a barra de
        // navegação do app fica sobre a área dos gestos, com a cor dela)
        root.setOnApplyWindowInsetsListener { v, insets ->
            val (top, bottom) = systemBarInsets(insets)
            v.setPadding(0, top, 0, 0)
            nav.setPadding(0, 0, 0, bottom)
            insets
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            // Android 8 a 10: desenha atrás da barra de status, como no 11+
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(colors.surface))
        return root
    }

    // ---------------- Barra de navegação (abas) ----------------

    private class NavItem(val pill: View, val icon: ImageView, val label: TextView) {
        /** Cor atual do ícone (o ImageView não devolve o filtro aplicado; a animação parte dela). */
        var iconColor = 0
    }
    private val navItems = ArrayList<NavItem>()

    /**
     * Barra de navegação do Material 3: ícone sobre uma "pílula" que acende na aba ativa.
     * Cada item ocupa a altura toda da barra (dá para tocar em qualquer ponto dele); ao tocar,
     * o ícone afunda um pouco e volta, e a pílula da aba escolhida cresce a partir do centro.
     */
    private fun buildNavBar(): LinearLayout = horizontal().apply {
        setBackgroundColor(colors.surfaceContainer)
        listOf(
            R.drawable.ic_book to "Biblioteca",
            R.drawable.ic_shelves to "Estantes",
            R.drawable.ic_settings to "Configurações",
        ).forEachIndexed { i, (iconRes, label) ->
            val pill = View(context).apply { background = roundRect(colors.secondaryContainer, dpf(16)) }
            val icon = ImageView(context).apply { setImageResource(iconRes) }
            val indicator = FrameLayout(context).apply {
                addView(pill, FrameLayout.LayoutParams(-1, -1))
                addView(icon, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
                // a ondinha do toque fica só dentro da pílula (não enche o item inteiro) e acende
                // quando o item é pressionado em qualquer ponto
                ripple(colors.stateLayer(colors.onSurface), mask = roundRect(Color.WHITE, dpf(16)))
                // só desenha a ondinha: o toque é do item. (ripple() deixa a view clicável, e aí a
                // pílula "engolia" o toque sem fazer nada; só tocar no texto trocava de aba)
                isClickable = false
                isFocusable = false
                isDuplicateParentStateEnabled = true
            }
            val text = text(label, 12f, colors.onSurfaceVariant).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
            }
            val item = vertical().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(12), 0, dp(16))
                addView(indicator, LinearLayout.LayoutParams(dp(64), dp(32)))
                addView(text, LinearLayout.LayoutParams(-2, -2))
                // o toque é tratado aqui mesmo (sem depender do "clique" do Android, que se perdia
                // quando o dedo escorregava um pouco ou segurava mais tempo): soltou dentro do
                // botão, troca de aba. O ícone afunda ao encostar e volta com um quique.
                setOnTouchListener { v, e ->
                    when (e.actionMasked) {
                        android.view.MotionEvent.ACTION_DOWN -> {
                            v.isPressed = true
                            indicator.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).start()
                        }
                        android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                            v.isPressed = false
                            indicator.animate().scaleX(1f).scaleY(1f).setDuration(160)
                                .setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
                            val inside = e.x >= 0 && e.y >= 0 && e.x < v.width && e.y < v.height
                            if (e.actionMasked == android.view.MotionEvent.ACTION_UP && inside) {
                                v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                                selectTab(i)
                            }
                        }
                    }
                    true
                }
            }
            navItems += NavItem(pill, icon, text)
            addView(item, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun selectTab(index: Int, animate: Boolean = true) {
        val changed = index != current
        val direction = index.compareTo(current)
        val old = current
        if (changed) closeSearch()
        current = index
        if (changed && (old == 0 || index == 0)) {
            swapSearchIcon(entering = index == 0, direction)
        } else {
            // invisível (não "sumida"): a barra não muda de altura entre as abas
            searchButton.visibility = if (index == 0 && !searching) View.VISIBLE else View.INVISIBLE
        }
        if (changed && (old == SHELVES || index == SHELVES)) swapAddButton(entering = index == SHELVES)
        else addShelfButton.visibility = if (index == SHELVES) View.VISIBLE else View.INVISIBLE
        if (changed) slideTitle(TAB_TITLES[index], direction) else title.text = TAB_TITLES[index]
        if (changed) tabs[index].view.restartMarquees()
        pager.select(index, animate)
        navItems.forEachIndexed { i, item ->
            val active = i == index
            if (active && changed) {
                // a pílula cresce a partir do centro, como no Material 3
                item.pill.scaleX = 0.4f
                item.pill.alpha = 0f
                item.pill.animate().scaleX(1f).alpha(1f).setDuration(220)
                    .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            } else if (!active && changed && i == old) {
                // a pílula da aba que saiu encolhe de volta para o centro e some
                item.pill.animate().cancel()
                item.pill.animate().scaleX(0.4f).alpha(0f).setDuration(180)
                    .setInterpolator(android.view.animation.AccelerateInterpolator()).start()
            } else if (!active) {
                item.pill.animate().cancel()
                item.pill.alpha = 0f
            } else {
                item.pill.alpha = 1f
            }
            showLabel(item, active, animate = changed && (active || i == old))
            val iconColor = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant
            val labelColor = if (active) colors.onSurface else colors.onSurfaceVariant
            if (changed && (i == old || active)) fadeColors(item, iconColor, labelColor)
            else { item.iconColor = iconColor; item.icon.setColorFilter(iconColor); item.label.setTextColor(labelColor) }
            item.label.typeface = if (active) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
        }
        updateEmptyState()
    }

    // ---------------- Busca ----------------

    /** Campo arredondado: lupa, texto e um X que fecha a busca. */
    private fun buildSearchBox() = horizontal().apply {
        visibility = View.INVISIBLE // sempre ocupa o lugar (nada se mexe ao abrir)
        gravity = Gravity.CENTER_VERTICAL
        background = roundRect(colors.surfaceContainerHighest, dpf(24))
        setPadding(dp(16), 0, dp(4), 0)
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_search)
            setColorFilter(colors.onSurfaceVariant)
        }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(12) })
        searchInput = android.widget.EditText(context).apply {
            hint = "Pesquisar livros"
            setHintTextColor(colors.onSurfaceVariant)
            setTextColor(colors.onSurface)
            textSize = 17f
            background = null
            setPadding(0, 0, 0, 0)
            setSingleLine()
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) { library.search(s?.toString().orEmpty()) }
            })
            // "pesquisar" no teclado só esconde o teclado: a lista já filtra enquanto digita
            setOnEditorActionListener { v, _, _ -> keyboard(v, false); true }
        }
        addView(searchInput, weight())
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(colors.onSurfaceVariant)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            ripple(colors.stateLayer(colors.onSurface), mask = oval(Color.WHITE))
            contentDescription = "Fechar busca"
            setOnClickListener { closeSearch() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
    }

    private val library get() = tabs[0] as LibraryTab

    /** O campo cresce a partir da lupa enquanto o título some. */
    private fun openSearch() {
        if (searching) return
        searching = true
        searchBox.animate().cancel()
        searchBox.alpha = 1f
        searchBox.visibility = View.VISIBLE
        revealSearchBox()
        title.animate().alpha(0f).setDuration(120).start()
        searchButton.animate().alpha(0f).setDuration(120).withEndAction { searchButton.visibility = View.INVISIBLE }.start()
        searchInput.requestFocus()
        keyboard(searchInput, true)
    }

    private fun closeSearch() {
        if (!searching) return
        searching = false
        keyboard(searchInput, false)
        searchInput.setText("") // limpa o filtro
        searchInput.clearFocus()
        // como os menus ao fechar: só some, rápido
        searchBox.animate().alpha(0f).setDuration(110)
            .setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction { searchBox.visibility = View.INVISIBLE }.start()
        title.animate().alpha(1f).setStartDelay(60).setDuration(180).withEndAction { title.animate().startDelay = 0 }.start()
        if (current == 0) {
            searchButton.visibility = View.VISIBLE
            searchButton.animate().alpha(1f).setStartDelay(60).setDuration(180).withEndAction { searchButton.animate().startDelay = 0 }.start()
        }
    }

    /**
     * Abertura no mesmo estilo dos menus: o campo "desenrola" a partir da lupa (cresce para a
     * esquerda sem esticar o conteúdo) e os itens aparecem em cascata, do mais perto da lupa.
     */
    private fun revealSearchBox() {
        var reveal = 0f
        searchBox.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                val w = (view.width * reveal).toInt().coerceAtLeast(view.height)
                outline.setRoundRect(view.width - w, 0, view.width, view.height, view.height / 2f)
            }
        }
        searchBox.clipToOutline = true
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260
            interpolator = EMPHASIZED
            addUpdateListener { reveal = it.animatedValue as Float; searchBox.invalidateOutline() }
            start()
        }
        val n = searchBox.childCount
        for (k in 0 until n) {
            searchBox.getChildAt(k).apply {
                animate().cancel()
                alpha = 0f
                translationX = dpf(8)
                animate().alpha(1f).translationX(0f).setStartDelay(30L + (n - 1 - k) * 22L).setDuration(180)
                    .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            }
        }
    }

    private fun keyboard(v: View, show: Boolean) {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        if (show) v.post { imm.showSoftInput(v, 0) } else imm.hideSoftInputFromWindow(v.windowToken, 0)
    }

    /**
     * Troca do título no padrão "eixo compartilhado" (shared axis X) do Material 3: o título atual
     * anda um pouco para o lado e some rápido; o novo vem do outro lado, um pouco depois, e
     * assenta devagar. Nunca aparecem os dois de uma vez nem atravessam a tela inteira.
     */
    private fun slideTitle(text: String, direction: Int) {
        val outgoing = title
        val incoming = spareTitle
        incoming.text = text
        sharedAxisOut(outgoing, direction)
        sharedAxisIn(incoming, direction)
        title = incoming
        spareTitle = outgoing
    }

    /** Saída do eixo compartilhado: ~30dp para o lado, sumindo em 90ms. */
    private fun sharedAxisOut(v: View, direction: Int) {
        v.animate().cancel()
        v.animate().translationX(-AXIS_SHIFT_DP * resources.displayMetrics.density * direction).alpha(0f)
            .setStartDelay(0).setDuration(90).setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction { v.visibility = View.INVISIBLE; v.translationX = 0f }.start()
    }

    /** Entrada do eixo compartilhado: vem de ~30dp do outro lado, depois que o antigo saiu. */
    private fun sharedAxisIn(v: View, direction: Int) {
        v.animate().cancel()
        v.visibility = View.VISIBLE
        v.alpha = 0f
        v.translationX = AXIS_SHIFT_DP * resources.displayMetrics.density * direction
        v.animate().translationX(0f).alpha(1f).setStartDelay(90).setDuration(210)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.5f)).withEndAction(null).start()
    }

    /**
     * Só a aba atual mostra o nome. Nas outras o ícone fica centralizado no botão; ao ser
     * escolhida, o ícone sobe um pouco abrindo espaço e o nome aparece embaixo; ao sair, o nome
     * some e o ícone desce de volta. O nome continua ocupando o lugar (invisível): a barra não
     * muda de altura.
     */
    private fun showLabel(item: NavItem, show: Boolean, animate: Boolean) {
        val icon = item.pill.parent as View
        val shift = (if (item.label.height > 0) item.label.height + dp(4) else dp(20)) / 2f
        val iconY = if (show) 0f else shift
        val labelAlpha = if (show) 1f else 0f
        val labelY = if (show) 0f else -dpf(6)
        icon.animate().cancel(); item.label.animate().cancel()
        if (!animate) {
            icon.translationY = iconY
            item.label.alpha = labelAlpha
            item.label.translationY = labelY
            return
        }
        icon.animate().translationY(iconY).setDuration(260).setInterpolator(EMPHASIZED).start()
        // o nome entra um instante depois de o ícone começar a subir, e sai antes de ele descer
        item.label.animate().alpha(labelAlpha).translationY(labelY)
            .setStartDelay(if (show) 60 else 0).setDuration(if (show) 200 else 120).start()
    }

    /** Ícone e texto de um botão da barra de baixo mudam de cor suavemente (entrando e saindo). */
    private fun fadeColors(item: NavItem, icon: Int, label: Int) {
        val argb = android.animation.ArgbEvaluator()
        val fromIcon = item.iconColor
        val fromLabel = item.label.currentTextColor
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 200
            addUpdateListener {
                val t = it.animatedValue as Float
                item.iconColor = argb.evaluate(t, fromIcon, icon) as Int
                item.icon.setColorFilter(item.iconColor)
                item.label.setTextColor(argb.evaluate(t, fromLabel, label) as Int)
            }
            start()
        }
    }

    /** A lupa fica na barra do título: entra e sai junto com ele, no mesmo eixo compartilhado. */
    private fun swapSearchIcon(entering: Boolean, direction: Int) =
        if (entering) sharedAxisIn(searchButton, direction) else sharedAxisOut(searchButton, direction)

    /**
     * O "+" das Estantes faz como os botões flutuantes do Material 3: encolhe até sumir ao sair da
     * aba e cresce do centro ao entrar (não desliza: ele não faz parte do título).
     */
    private fun swapAddButton(entering: Boolean) {
        val b = addShelfButton
        b.animate().cancel()
        if (entering) {
            b.visibility = View.VISIBLE
            b.scaleX = 0.4f; b.scaleY = 0.4f; b.alpha = 0f
            b.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(60).setDuration(220).setInterpolator(EMPHASIZED)
                .withEndAction(null).start()
        } else {
            b.animate().scaleX(0.4f).scaleY(0.4f).alpha(0f).setStartDelay(0).setDuration(120)
                .setInterpolator(android.view.animation.AccelerateInterpolator())
                .withEndAction { b.visibility = View.INVISIBLE; b.scaleX = 1f; b.scaleY = 1f; b.alpha = 1f }.start()
        }
    }

    /** Tema que os botões mostravam antes da troca (a aba nova anima dele para o atual). */
    override var themeShownBefore: Prefs.AppTheme? = null
        private set

    override fun changeAppTheme(theme: Prefs.AppTheme) {
        val before = Prefs.appTheme
        Prefs.appTheme = theme
        repaint(themeBefore = before)
    }

    override fun setDynamicColors(on: Boolean) {
        Prefs.dynamicColors = on
        repaint(themeBefore = null)
    }

    /**
     * Remonta a tela com as cores atuais, na mesma transição (e duração) da troca de tema dentro do
     * livro: uma "foto" da tela antiga cobre tudo, a tela nova é montada por baixo (tudo muda no
     * mesmo quadro) e a foto some num fade. Sem atraso: começa no mesmo toque.
     */
    private fun repaint(themeBefore: Prefs.AppTheme?) {
        val next = appColors
        if (next.sameAs(colors)) return // ex.: "Sistema" com o sistema já no mesmo tema
        val decor = window.decorView as FrameLayout
        // cada aba volta para o mesmo ponto da rolagem (remontar a tela levava todas ao topo)
        val scrolls = tabs.map { it.saveScroll() }
        // os botões de tema não entram no fade: a versão nova deles anima sozinha (o ✓ cresce e o
        // texto desliza para o lado), sem ficar misturada com a imagem dos botões antigos
        val keep = (tabs.firstOrNull { it is SettingsTab } as SettingsTab?)?.themeButtons?.takeIf { themeBefore != null }
        crossfade(decor, decor, keep = keep) {
            colors = next
            themeShownBefore = themeBefore
            setContent()
            themeShownBefore = null
            selectTab(current, animate = false)
            showStatus(LibraryManager.status, immediate = true)
            bindAll()
            tabs.forEachIndexed { i, tab -> tab.restoreScroll(scrolls.getOrNull(i)) }
        }
    }

    // ---------------- Exportar ----------------

    /**
     * Caminho "de verdade" da pasta, a partir do id do SAF: "primary:Livros/Ficção" vira
     * "/storage/emulated/0/Livros/Ficção"; cartão SD ("1A2B-3C4D:Livros") vira "/storage/1A2B-3C4D/Livros".
     */
    override val folderPath: String?
        get() = Prefs.libraryTreeUri?.let { uri ->
            val id = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(uri)) }.getOrNull() ?: return@let null
            val volume = id.substringBefore(':')
            val root = if (volume == "primary") "/storage/emulated/0" else "/storage/$volume"
            "$root/${id.substringAfter(':', "")}".trimEnd('/')
        }

    override fun exportData() {
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "papyrus-backup-$day.json")
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_EXPORT)
    }

    override fun importData() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            // alguns gerenciadores de arquivos não reconhecem .json como JSON
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream"))
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_IMPORT)
    }

    /** Lê o backup em segundo plano, junta aos dados daqui e mostra o que entrou. */
    private fun readImport(uri: Uri) {
        Bg.load({
            val text = contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
            Backup.import(db, org.json.JSONObject(text))
        }) { r ->
            val result = r.getOrNull()
            if (result == null) {
                Toast.makeText(this, "Esse arquivo não é um backup do papyrus.", Toast.LENGTH_LONG).show()
                return@load
            }
            val parts = buildList {
                add(if (result.books == 1) "1 livro" else "${result.books} livros")
                if (result.notes > 0) add(if (result.notes == 1) "1 nota" else "${result.notes} notas")
                if (result.bookmarks > 0) add(if (result.bookmarks == 1) "1 marcador" else "${result.bookmarks} marcadores")
            }
            val skipped = if (result.missing > 0) " (${result.missing} fora da pasta)" else ""
            Toast.makeText(this, "Importado: ${parts.joinToString(", ")}$skipped.", Toast.LENGTH_LONG).show()
            reload()
            repaint(themeBefore = null) // o tema do app pode ter vindo no backup
        }
    }

    private fun writeExport(uri: Uri) {
        Bg.load({
            val json = Backup.export(db)
            contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toString(2).toByteArray()) }
        }) { r ->
            Toast.makeText(this, if (r.isSuccess) "Dados exportados." else "Não foi possível exportar.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun systemBarInsets(insets: WindowInsets): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= 30) {
            insets.getInsets(WindowInsets.Type.systemBars()).let { it.top to it.bottom }
        } else {
            @Suppress("DEPRECATION")
            insets.systemWindowInsetTop to insets.systemWindowInsetBottom
        }

    private fun buildEmptyState() = vertical(dp(32)).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_folder)
            setColorFilter(colors.onPrimaryContainer)
            setPadding(dp(20), dp(20), dp(20), dp(20))
            background = oval(colors.primaryContainer)
        }, LinearLayout.LayoutParams(dp(88), dp(88)))
        addView(text("", 16f, colors.secondary).apply {
            gravity = Gravity.CENTER
            tag = "msg"
            setPadding(0, dp(16), 0, dp(16))
        })
        addView(flatButton("Escolher pasta de livros") { pickFolder() }.apply {
            setTextColor(colors.onPrimary)
            ripple(colors.stateLayer(colors.onPrimary), roundRect(colors.primary, dpf(24)))
            setPadding(dp(24), dp(12), dp(24), dp(12))
        })
    }

    /** Sem livros: a tela de escolher a pasta cobre a Biblioteca (as outras abas mostram o próprio vazio). */
    private fun updateEmptyState() {
        val hasFolder = Prefs.libraryTreeUri != null
        emptyScroll.visibility = if (data.books.isEmpty()) View.VISIBLE else View.GONE
        empty.findViewWithTag<TextView>("msg").text = if (!hasFolder) {
            "Escolha a pasta onde ficam seus livros (PDF, EPUB e TXT).\nSubpastas também são lidas."
        } else if (LibraryManager.status != null) {
            "Procurando livros…"
        } else {
            "Nenhum PDF, EPUB ou TXT encontrado nessa pasta.\nCopie seus livros para lá e toque em Reescanear nas Configurações."
        }
    }

    // ---------------- Aviso de progresso ----------------

    private var statusShownAt = 0L
    private val revealStatus = Runnable { setStatusVisible(true) }
    private val hideStatus = Runnable { setStatusVisible(false) }

    /**
     * Mostra o aviso de progresso sem "piscar": tarefas rápidas (menos de [STATUS_DELAY_MS]) não
     * mostram nada; e, depois de aparecer, ele fica pelo menos [STATUS_MIN_MS] na tela. Entrar e
     * sair são animados (o conteúdo abaixo desliza junto).
     */
    private fun showStatus(msg: String?, immediate: Boolean = false) {
        if (msg != null) status.text = msg
        statusBar.removeCallbacks(hideStatus)
        if (msg != null) {
            if (statusBar.visibility == View.VISIBLE) return
            if (immediate) { statusBar.removeCallbacks(revealStatus); setStatusVisible(true, animate = false) }
            else { statusBar.removeCallbacks(revealStatus); statusBar.postDelayed(revealStatus, STATUS_DELAY_MS) }
        } else {
            statusBar.removeCallbacks(revealStatus)
            if (statusBar.visibility != View.VISIBLE) return
            if (immediate) setStatusVisible(false, animate = false)
            else statusBar.postDelayed(hideStatus, (STATUS_MIN_MS - (android.os.SystemClock.uptimeMillis() - statusShownAt)).coerceAtLeast(0))
        }
    }

    private fun setStatusVisible(show: Boolean, animate: Boolean = true) {
        if (show) statusShownAt = android.os.SystemClock.uptimeMillis()
        if (animate) {
            android.transition.TransitionManager.beginDelayedTransition(statusBar.parent as android.view.ViewGroup,
                android.transition.AutoTransition().setDuration(220).setInterpolator(EMPHASIZED))
        }
        statusBar.visibility = if (show) View.VISIBLE else View.GONE
    }

    override fun rescan() {
        if (Prefs.libraryTreeUri == null) pickFolder() else LibraryManager.scan(this)
    }

    override fun openBook(book: Book) = openBook(book, contents = false)

    /** A capa está crescendo para abrir um livro (ignora outros toques até voltar). */
    private var openingFromCover = false

    /**
     * Retângulo de [v] na tela já com escala/translação dela e dos pais (getLocationOnScreen
     * ignora a escala, e as capas das estantes ficam menores fora do centro).
     */
    private fun screenRect(v: View): android.graphics.RectF {
        val r = android.graphics.RectF(0f, 0f, v.width.toFloat(), v.height.toFloat())
        var cur = v
        while (true) {
            cur.matrix.mapRect(r)
            r.offset(cur.left.toFloat(), cur.top.toFloat())
            val parent = cur.parent as? View ?: break
            r.offset(-parent.scrollX.toFloat(), -parent.scrollY.toFloat())
            cur = parent
        }
        val origin = IntArray(2).also(window.decorView::getLocationOnScreen)
        r.offset(origin[0].toFloat(), origin[1].toFloat())
        return r
    }

    /** Onde o dedo tocou por último (na tela): diz qual capa do livro foi tocada. */
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) { lastTouchX = ev.rawX; lastTouchY = ev.rawY }
        return super.dispatchTouchEvent(ev)
    }

    /**
     * [contents]: abre direto no painel "Sumário, marcadores e notas" (deslizando da direita).
     * Tocando num livro, a capa tocada cresce até a tela inteira e o leitor abre a partir dela.
     */
    private fun openBook(book: Book, contents: Boolean) {
        when (book.status) {
            BookStatus.READY -> {
                val intent = Intent(this, ReaderActivity::class.java)
                    .putExtra(ReaderActivity.EXTRA_BOOK_ID, book.id)
                    .putExtra(ReaderActivity.EXTRA_OPEN_CONTENTS, contents)
                val cover = if (contents) null else touchedCover(book)
                val bitmap = (cover?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                if (cover != null && bitmap != null) {
                    if (openingFromCover) return // segundo toque durante a animação
                    openingFromCover = true
                    val rect = screenRect(cover)
                    // nas estantes a capa pode estar reduzida (carrossel): o canto acompanha a escala
                    val radius = ((cover as? Covers.RoundedCover)?.radius ?: 0f) * rect.width() / cover.width
                    CoverZoom.grow(window.decorView as ViewGroup, bitmap, rect, radius) {
                        startActivity(intent.putExtra(ReaderActivity.EXTRA_COVER_ZOOM, true))
                        @Suppress("DEPRECATION")
                        overridePendingTransition(0, 0) // o leitor abre por baixo da capa, sem deslizar
                    }
                    return
                }
                startActivity(intent)
                if (Build.VERSION.SDK_INT < 34) {
                    @Suppress("DEPRECATION")
                    overridePendingTransition(R.anim.slide_in_right, R.anim.hold)
                }
            }
            BookStatus.IMPORTING -> Toast.makeText(this, "Ainda importando este livro…", Toast.LENGTH_SHORT).show()
            else -> bookOptions(book)
        }
    }

    /**
     * A capa de [book] que o dedo tocou (biblioteca, recentes ou estante). A mesma capa pode estar
     * em vários lugares; vale a que contém o toque, ou a visível mais próxima dele.
     */
    private fun touchedCover(book: Book): ImageView? {
        val found = ArrayList<ImageView>()
        fun walk(v: View) {
            if (v is ImageView && v.getTag(R.id.cover_book) == book.id && v.isShown && v.width > 0) found += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(window.decorView)
        val at = IntArray(2)
        return found.minByOrNull { v ->
            v.getLocationOnScreen(at)
            val dx = maxOf(at[0] - lastTouchX, 0f, lastTouchX - (at[0] + v.width))
            val dy = maxOf(at[1] - lastTouchY, 0f, lastTouchY - (at[1] + v.height))
            dx * dx + dy * dy
        }
    }

    /**
     * Opções ao segurar um livro. "Tentar importar de novo" só aparece num livro cuja importação
     * falhou (é o único jeito de recuperá-lo); nos outros, as opções são as do dia a dia.
     */
    override fun bookOptions(book: Book) {
        val options = buildList<Pair<String, () -> Unit>> {
            add("Renomear" to { showRename(book) })
            add("Adicionar à estante" to { chooseShelf(book) })
            if (book.status == BookStatus.FAILED) add("Tentar importar de novo" to { LibraryManager.reimport(this@LibraryActivity, book.id) })
            if (book.status == BookStatus.READY) add("Sumário, marcadores e notas" to { openBook(book, contents = true) })
            add("Excluir" to { confirmDelete(book) })
        }
        alert(isNightMode())
            .setTitle(book.title)
            .setItems(options.map { it.first }.toTypedArray()) { _, which -> options[which].second() }
            .show()
    }

    /** Menu do ⋮ de cada linha da lista. */
    override fun bookMenu(anchor: View, book: Book) {
        showM3Menu(anchor, isNightMode(), listOf(
            MenuEntry(R.drawable.ic_text, "Renomear") { showRename(book) },
            MenuEntry(R.drawable.ic_shelves, "Adicionar à estante") { chooseShelf(book) },
            // um livro ainda importando (ou com falha) não tem o que mostrar: openBook avisa
            MenuEntry(R.drawable.ic_toc, "Sumário, marcadores e notas") { openBook(book, contents = true) },
            MenuEntry(R.drawable.ic_delete, "Excluir") { confirmDelete(book) },
        ))
    }

    // ---------------- Renomear ----------------

    /** "Renomear": título e autor no mesmo diálogo. Mudar o título renomeia também o arquivo. */
    private fun showRename(book: Book) {
        val titleField = inputField(book.title)
        val authorField = inputField(book.author)
        val box = vertical().apply {
            setPadding(dp(24), 0, dp(24), 0)
            addView(text("Título", 13f, colors.onSurfaceVariant).apply { setPadding(dp(4), 0, 0, dp(6)) })
            addView(titleField, LinearLayout.LayoutParams(-1, -2))
            addView(text("Autor", 13f, colors.onSurfaceVariant).apply { setPadding(dp(4), dp(16), 0, dp(6)) })
            addView(authorField, LinearLayout.LayoutParams(-1, -2))
        }
        alert(isNightMode())
            .setTitle("Renomear livro")
            .setView(box)
            .setPositiveButton("Salvar") { _, _ ->
                val title = titleField.text.toString().trim()
                val author = authorField.text.toString().trim()
                if (author != book.author) Bg.load({ db.setAuthor(book.id, author) }) { reload() }
                if (title.isNotEmpty() && title != book.title) rename(book, title)
            }
            .setNegativeButton("Cancelar", null)
            .showKeyboardFor(titleField)
            .show()
    }

    /** Campo de texto de uma linha no estilo dos diálogos do app. */
    private fun inputField(initial: String) = android.widget.EditText(this).apply {
        setText(initial)
        setSingleLine()
        setTextColor(colors.onSurface)
        background = roundRect(colors.surfaceContainerHighest, dpf(12))
        setPadding(dp(16), dp(14), dp(16), dp(14))
    }

    /** Diálogo com um campo de texto (teclado já aberto); [onSave] recebe o texto sem espaços nas pontas. */
    private fun prompt(title: String, message: String?, initial: String, onSave: (String) -> Unit) {
        val input = inputField(initial).apply { setSelectAllOnFocus(true) }
        val box = vertical().apply { setPadding(dp(24), 0, dp(24), 0); addView(input, LinearLayout.LayoutParams(-1, -2)) }
        alert(isNightMode())
            .setTitle(title)
            .apply { if (message != null) setMessage(message) }
            .setView(box)
            .setPositiveButton("Salvar") { _, _ -> input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onSave) }
            .setNegativeButton("Cancelar", null)
            .showKeyboardFor(input)
            .show()
    }

    // ---------------- Estantes ----------------

    override fun newShelf() {
        prompt("Nova estante", null, "") { name -> Bg.load({ db.createShelf(name) }) { reload() } }
    }

    override fun shelfMenu(anchor: View, shelf: Shelf) {
        showM3Menu(anchor, isNightMode(), listOf(
            MenuEntry(R.drawable.ic_text, "Renomear") {
                prompt("Renomear estante", null, shelf.name) { name -> Bg.load({ db.renameShelf(shelf.id, name) }) { reload() } }
            },
            MenuEntry(R.drawable.ic_delete, "Excluir") {
                alert(isNightMode())
                    .setTitle("Excluir a estante \"${shelf.name}\"?")
                    .setMessage("Os livros dela continuam na biblioteca. Nenhum arquivo é apagado.")
                    .setPositiveButton("Excluir") { _, _ -> Bg.load({ db.deleteShelf(shelf.id) }) { reload() } }
                    .setNegativeButton("Cancelar", null)
                    .show()
            },
        ))
    }

    /**
     * "Adicionar à estante": uma lista de marcar com todas as estantes. Marcar põe o livro na
     * estante, desmarcar tira; "Salvar" aplica tudo de uma vez. "Criar estante" cria uma nova e já
     * põe o livro nela (junto com o que estiver marcado).
     */
    internal fun chooseShelf(book: Book) {
        val checked = data.shelvesOf[book.id].orEmpty().toMutableSet()
        lateinit var dialog: android.app.Dialog

        val list = vertical()
        for (shelf in data.shelves) {
            val box = checkMark(shelf.id in checked)
            list.addView(horizontal().apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(52)
                setPadding(dp(12), 0, dp(12), 0)
                ripple(colors.stateLayer(colors.onSurface), mask = roundRect(Color.WHITE, dpf(12)))
                addView(box, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(16) })
                addView(text(shelf.name, 16f, colors.onSurface).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, weight())
                setOnClickListener {
                    val on = shelf.id !in checked
                    if (on) checked += shelf.id else checked -= shelf.id
                    box.setChecked(on)
                }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        if (data.shelves.isEmpty()) {
            list.addView(text("Nenhuma estante ainda.", 15f, colors.onSurfaceVariant).apply { setPadding(dp(12), dp(8), dp(12), dp(8)) })
        }
        // muitas estantes: a lista rola sem empurrar os botões para fora da tela
        val scroll = ScrollView(this).noScrollbars().apply {
            overScrollMode = View.OVER_SCROLL_ALWAYS
            addView(list)
        }

        fun pillButton(label: String, filled: Boolean, onClick: () -> Unit) = text(label, 15f, if (filled) colors.onPrimary else colors.onSurface).apply {
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            ripple(colors.stateLayer(if (filled) colors.onPrimary else colors.onSurface),
                if (filled) roundRect(colors.primary, dpf(28)) else roundRect(Color.TRANSPARENT, dpf(28), colors.outline, dp(1)))
            setOnClickListener { onClick() }
        }
        val create = pillButton("Criar estante", filled = false) {
            dialog.dismiss()
            prompt("Nova estante", null, "") { name ->
                Bg.load({ val id = db.createShelf(name); db.setShelves(book.id, checked + id) }) { reload() }
            }
        }
        val save = pillButton("Salvar", filled = true) {
            dialog.dismiss()
            setBookShelves(book.id, checked.toSet())
        }
        val content = vertical().apply {
            setPadding(dp(12), 0, dp(12), 0)
            addView(scroll, LinearLayout.LayoutParams(-1, -2, 1f))
            addView(horizontal().apply {
                setPadding(dp(12), 0, dp(12), 0)
                addView(create, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(12) })
                addView(save, LinearLayout.LayoutParams(0, -2, 1f))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16); bottomMargin = dp(6) })
        }
        dialog = alert(isNightMode()).setTitle("Adicionar à estante").setView(content).show()
    }

    /** Caixa de marcar do Material 3 (quadrado arredondado; marcada = preenchida com o ✓). */
    private fun checkMark(on: Boolean) = CheckMark(this, colors).apply { setChecked(on, animate = false) }

    override fun setBookShelves(bookId: Long, shelfIds: Set<Long>) {
        if (data.shelvesOf[bookId].orEmpty() == shelfIds) return // nada mudou
        Bg.load({ db.setShelves(bookId, shelfIds) }) { reload() }
    }

    private fun rename(book: Book, title: String) {
        Bg.load({
            val ext = book.fileName.substringAfterLast('.', "")
            val wanted = safeFileName(title) + if (ext.isNotEmpty()) ".$ext" else ""
            var uri = Uri.parse(book.uri)
            if (wanted != book.fileName) {
                uri = DocumentsContract.renameDocument(contentResolver, uri, wanted) ?: error("renomear falhou")
            }
            // o sistema pode ajustar o nome (ex.: "Livro (1).epub" se já existir): usa o nome real
            val finalName = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: wanted
            val size = book.key.substringAfterLast('|')
            db.renameBook(book.id, title, finalName, uri.toString(), "$finalName|$size")
        }) { r ->
            if (r.isFailure) Toast.makeText(this, "Não foi possível renomear o arquivo.", Toast.LENGTH_LONG).show()
            reload()
        }
    }

    /** Remove caracteres proibidos em nomes de arquivo. */
    private fun safeFileName(title: String): String =
        title.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "-").trim().trimEnd('.').take(150).ifEmpty { "Livro" }

    private fun confirmDelete(book: Book) {
        alert(isNightMode())
            .setTitle("Excluir \"${book.title}\"?")
            .setMessage("O arquivo será apagado da pasta, junto com notas e marcadores deste livro.")
            .setPositiveButton("Excluir") { _, _ ->
                Bg.load({
                    DocumentsContract.deleteDocument(contentResolver, Uri.parse(book.uri))
                    db.deleteBook(book.id)
                    BookFiles.dir(filesDir, book.id).deleteRecursively()
                }) { r ->
                    if (r.isFailure) Toast.makeText(this, "Não foi possível apagar o arquivo.", Toast.LENGTH_LONG).show()
                    reload()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------------- Pasta (SAF) ----------------

    override fun pickFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_FOLDER)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            REQ_FOLDER -> {
                val uri = data.data ?: return
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
                    .onFailure { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                Prefs.libraryTreeUri = uri.toString()
                bindAll()
                LibraryManager.scan(this)
            }
            REQ_EXPORT -> data.data?.let(::writeExport)
            REQ_IMPORT -> data.data?.let(::readImport)
        }
    }

    private companion object {
        const val REQ_FOLDER = 10
        const val REQ_EXPORT = 11
        const val REQ_IMPORT = 12
        /** Distância que título e lupa andam na troca de aba (eixo compartilhado do Material 3). */
        const val AXIS_SHIFT_DP = 30f
        const val SHELVES = 1
        const val STATUS_DELAY_MS = 400L
        const val STATUS_MIN_MS = 1200L
        /** Curva "emphasized" do Material 3: sai rápido e assenta devagar. */
        val EMPHASIZED = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
        const val STATE_TAB = "tab"
        val TAB_TITLES = listOf("Biblioteca", "Estantes", "Configurações")
    }
}
