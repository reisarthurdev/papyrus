package dev.reisarthur.papyrus.library

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import dev.reisarthur.papyrus.R
import dev.reisarthur.papyrus.data.Book
import dev.reisarthur.papyrus.data.BookStatus
import dev.reisarthur.papyrus.data.Prefs
import dev.reisarthur.papyrus.data.Shelf
import dev.reisarthur.papyrus.ui.stretchOnPress
import dev.reisarthur.papyrus.ui.AppColors
import dev.reisarthur.papyrus.ui.MenuEntry
import dev.reisarthur.papyrus.ui.showM3Menu
import dev.reisarthur.papyrus.ui.dp
import dev.reisarthur.papyrus.ui.dpf
import dev.reisarthur.papyrus.ui.horizontal
import dev.reisarthur.papyrus.ui.oval
import dev.reisarthur.papyrus.ui.ripple
import dev.reisarthur.papyrus.ui.roundRect
import dev.reisarthur.papyrus.ui.text
import dev.reisarthur.papyrus.ui.vertical
import dev.reisarthur.papyrus.ui.weight
import dev.reisarthur.papyrus.ui.noScrollbars
import dev.reisarthur.papyrus.ui.segmented
import dev.reisarthur.papyrus.ui.selectSegment
import dev.reisarthur.papyrus.ui.M3Switch

/** Tudo que as abas mostram, carregado de uma vez do banco. */
class HomeData(
    val books: List<Book>,
    val shelves: List<Shelf>,
    /** livro -> estante (livros fora do mapa estão sem estante) */
    /** Estantes de cada livro (um livro pode estar em várias). */
    val shelvesOf: Map<Long, Set<Long>>,
)

/** O que as abas pedem para a tela inicial fazer. */
interface HomeHost {
    val colors: AppColors
    val covers: Covers
    fun openBook(book: Book)
    fun bookMenu(anchor: View, book: Book)
    fun bookOptions(book: Book)
    fun setBookShelves(bookId: Long, shelfIds: Set<Long>)
    fun newShelf()
    fun shelfMenu(anchor: View, shelf: Shelf)
    fun rescan()
    fun pickFolder()
    /** Caminho da pasta escolhida (para mostrar nas Configurações); null = nenhuma. */
    val folderPath: String?
    fun changeAppTheme(theme: Prefs.AppTheme)
    fun setDynamicColors(on: Boolean)
    /** Durante a troca de tema: o tema que os botões mostravam antes (para animar até o novo). */
    val themeShownBefore: Prefs.AppTheme?
    /** Durante a troca das cores dinâmicas: como o interruptor estava antes (para animar até o novo). */
    val dynamicShownBefore: Boolean?
    fun exportData()
    fun importData()
}

/**
 * Texto de uma linha que, quando não cabe, desliza devagar para mostrar o resto (letreiro), em vez
 * de cortar com "…". O "selecionado" é o que liga o deslize no Android (não muda o visual).
 */
internal fun Activity.marqueeText(sizeSp: Float, color: Int): TextView = MarqueeText(this).apply {
    textSize = sizeSp
    setTextColor(color)
    isSingleLine = true
    ellipsize = TextUtils.TruncateAt.MARQUEE
    marqueeRepeatLimit = 3 // desliza 3 vezes e para (recomeça ao voltar para a aba)
    isHorizontalFadingEdgeEnabled = false // bordas retas, sem esmaecer
}

/** Recomeça os letreiros da aba (cada um volta a deslizar 3 vezes). */
internal fun View.restartMarquees() {
    if (this is MarqueeText) {
        ellipsize = null
        ellipsize = TextUtils.TruncateAt.MARQUEE
    } else if (this is ViewGroup) {
        for (i in 0 until childCount) getChildAt(i).restartMarquees()
    }
}

/**
 * O letreiro do Android só anda em texto "focado" ou "selecionado", e a lista desmarca a seleção
 * das linhas sozinha: este texto se declara sempre focado (só para o letreiro; não recebe teclado).
 */
private class MarqueeText(context: Context) : TextView(context) {
    override fun isFocused() = true

    /**
     * O TextView para o letreiro quando a janela perde o foco (um menu ou diálogo abrindo por
     * cima) e o recomeça do zero quando volta. Aqui ele segue deslizando como se nada tivesse
     * acontecido. (Este texto só exibe: não há cursor nem seleção para atualizar.)
     */
    @android.annotation.SuppressLint("MissingSuperCall")
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) = Unit
}

/** Uma aba da tela inicial: a view é criada uma vez e atualizada a cada [bind]. */
abstract class HomeTab(protected val activity: Activity, protected val host: HomeHost) {
    protected val colors get() = host.colors
    abstract val view: View
    abstract fun bind(data: HomeData)

    /** Posição de rolagem atual (para a aba remontada na troca de tema voltar ao mesmo ponto). */
    open fun saveScroll(): Any? = (view as? ScrollView)?.scrollY
    open fun restoreScroll(state: Any?) {
        val y = state as? Int ?: return
        view.post { view.scrollTo(0, y) }
    }
}

/** Barra de progresso fina e arredondada do Material 3. */
class ProgressTrack(context: Context, private val track: Int, private val fill: Int) : View(context) {
    var value = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        paint.color = track
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
        if (value > 0f) {
            paint.color = fill
            canvas.drawRoundRect(0f, 0f, maxOf(height.toFloat(), width * value), height.toFloat(), r, r, paint)
        }
    }
}

/** Porcentagem lida, sem casas decimais; arredonda para baixo (99,6% lido ainda é 99%). */
private fun Book.percent() = "${(progress * 100).toInt().coerceIn(0, 100)}%"

// =====================================================================================
// Biblioteca: livros recentes grandes no topo + lista de todos os livros
// =====================================================================================

class LibraryTab(activity: Activity, host: HomeHost) : HomeTab(activity, host) {

    private var books: List<Book> = emptyList()
    private val adapter = BookAdapter()
    private val recentRow = activity.horizontal().apply {
        setPadding(activity.dp(16), 0, activity.dp(8), 0)
        // alinha os cartões pelo topo (por padrão a LinearLayout alinha pela linha de base do
        // texto, e um título de duas linhas empurrava a capa para cima)
        isBaselineAligned = false
        gravity = Gravity.TOP
    }
    /** "Continuar lendo": só aparece com algum livro já começado. */
    private val recentBlock = activity.vertical().apply {
        // serifada itálica de vitrine; é estreita, por isso um pouco maior que os outros títulos
        addView(activity.text("Continuar lendo", 30f, colors.onSurface).apply {
            typeface = dev.reisarthur.papyrus.ui.Fonts.display
            setPadding(activity.dp(20), activity.dp(4), activity.dp(20), activity.dp(10))
        })
        addView(HorizontalScrollView(activity).noScrollbars().apply {
            overScrollMode = View.OVER_SCROLL_ALWAYS
            addView(recentRow)
        })
    }
    private val sortButton = ImageView(activity).apply {
        setImageResource(R.drawable.ic_sort)
        setColorFilter(colors.onSurfaceVariant)
        setPadding(activity.dp(10), activity.dp(10), activity.dp(10), activity.dp(10))
        ripple(colors.stateLayer(colors.onSurface), mask = oval(Color.WHITE))
        contentDescription = "Ordenar por"
        setOnClickListener { showSortMenu() }
    }
    /** Setinha da direção: para cima = crescente; gira 180° ao alternar. */
    private val directionButton = ImageView(activity).apply {
        setImageResource(R.drawable.ic_arrow_upward)
        setColorFilter(colors.onSurfaceVariant)
        setPadding(activity.dp(10), activity.dp(10), activity.dp(10), activity.dp(10))
        ripple(colors.stateLayer(colors.onSurface), mask = oval(Color.WHITE))
        rotation = if (Prefs.sortAscending) 0f else 180f
        contentDescription = "Inverter ordem"
        setOnClickListener { toggleDirection() }
    }
    private val allTitle = activity.text("Todos os livros", 22f, colors.onSurface)
    /** "Todos os livros" com o botão de ordenar/filtrar no canto direito (topo do painel). */
    private val allRow = activity.horizontal().apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(activity.dp(20), activity.dp(20), activity.dp(4), activity.dp(4))
        addView(allTitle, weight())
        addView(sortButton, LinearLayout.LayoutParams(activity.dp(44), activity.dp(44)))
        // "|" separando o critério da direção
        addView(View(activity).apply { setBackgroundColor(colors.outlineVariant) },
            LinearLayout.LayoutParams(activity.dp(1), activity.dp(24)).apply { marginStart = activity.dp(4); marginEnd = activity.dp(4) })
        addView(directionButton, LinearLayout.LayoutParams(activity.dp(44), activity.dp(44)))
    }
    private val header = activity.vertical().apply {
        addView(recentBlock)
        addView(allRow)
    }
    /** Fundo um tom mais claro atrás de "Todos os livros", separando-o dos recentes. */
    private val panelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = colors.surfaceContainerLow }
    private val headerHolder = FrameLayout(activity).apply { addView(header) }
    private var allBooks: List<Book> = emptyList()
    private var recentCount = 0
    /** Texto da busca (lupa no topo), já sem acentos e em minúsculas; vazio = sem busca. */
    private var query = ""
    /** Compara títulos/autores como gente: ignora acentos e maiúsculas ("Ética" junto de "etica"). */
    private val collator = java.text.Collator.getInstance(java.util.Locale("pt", "BR")).apply { strength = java.text.Collator.PRIMARY }

    override val view: View = object : ListView(activity) {
        // o painel acompanha a rolagem: começa no "Todos os livros" e vai até o fim da tela
        override fun dispatchDraw(canvas: Canvas) {
            val r = activity.dpf(28)
            val top = if (firstVisiblePosition == 0 && childCount > 0) {
                getChildAt(0).top + header.top + allRow.top + activity.dpf(6)
            } else -r // o cabeçalho já saiu da tela: o painel ocupa tudo
            canvas.drawRoundRect(0f, top, width.toFloat(), height + r, r, r, panelPaint)
            super.dispatchDraw(canvas)
        }
    }.noScrollbars().apply {
        // "esticadinha" ao puxar além do fim (padrão do Android 12+), mesmo com poucos livros
        overScrollMode = View.OVER_SCROLL_ALWAYS
        divider = null
        dividerHeight = 0
        selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        setPadding(activity.dp(12), activity.dp(4), activity.dp(12), activity.dp(16))
        clipToPadding = false
        addHeaderView(headerHolder, null, false)
        adapter = this@LibraryTab.adapter
        // posição da ListView conta o cabeçalho
        setOnItemClickListener { _, _, pos, _ -> books.getOrNull(pos - headerViewsCount)?.let { host.openBook(it) } }
        setOnItemLongClickListener { _, _, pos, _ ->
            books.getOrNull(pos - headerViewsCount)?.let { host.bookOptions(it) }
            true
        }
    }

    override fun bind(data: HomeData) {
        allBooks = data.books
        val recent = data.books.filter { it.lastOpened > 0 && it.status == BookStatus.READY }
            .sortedByDescending { it.lastOpened }.take(RECENT)
        recentCount = recent.size
        bindRecent(recent)
        applySort()
    }

    /** Ordem e filtro escolhidos no botão ao lado de "Todos os livros". */
    private fun applySort(animate: Boolean = false) {
        recentBlock.visibility = if (recentCount == 0 || query.isNotEmpty()) View.GONE else View.VISIBLE
        val filtered = if (query.isEmpty()) allBooks else allBooks.filter { plain("${it.title} ${it.author} ${it.fileName}").contains(query) }
        val byTitle = Comparator<Book> { a, b -> collator.compare(a.title, b.title) }
        val criterion: Comparator<Book> = when (Prefs.librarySort) {
            Prefs.LibrarySort.NAME -> byTitle
            Prefs.LibrarySort.DATE -> compareBy { it.addedAt }
            Prefs.LibrarySort.TYPE -> compareBy { it.format.name }
            Prefs.LibrarySort.SIZE -> compareBy { it.fileSize }
        }
        // empates (mesmo tipo, mesma data) sempre em ordem alfabética, seja qual for a direção
        val sorted = filtered.sortedWith((if (Prefs.sortAscending) criterion else criterion.reversed()).then(byTitle))
        allTitle.text = when {
            query.isEmpty() -> "Todos os livros"
            sorted.isEmpty() -> "Nenhum resultado"
            sorted.size == 1 -> "1 resultado"
            else -> "${sorted.size} resultados"
        }
        // a importação avisa várias vezes: só redesenha se algo mudou de fato
        if (sorted != books) {
            if (animate) animateReorder { books = sorted; adapter.notifyDataSetChanged() }
            else { books = sorted; adapter.notifyDataSetChanged() }
        }
    }

    private var reorder: android.animation.ValueAnimator? = null

    /**
     * Troca de ordem animada como se os cartões fossem objetos de verdade: cada livro desliza da
     * posição antiga direto para a nova, todos ao mesmo tempo, sem sumir nem piscar. Também os que
     * estavam fora da tela (entram deslizando pela borda) e os que vão sair dela.
     *
     * Como a ListView recicla as linhas (a linha da posição 2 passa a mostrar outro livro), as
     * linhas de verdade ficam escondidas durante a animação e o que se move são "fotos" delas,
     * desenhadas numa camada por cima da lista.
     */
    private fun animateReorder(change: () -> Unit) {
        reorder?.end()
        val list = view as ListView
        val oldBooks = books
        val before = captureRows(list, oldBooks)
        change()
        if (before.rows.isEmpty()) return
        list.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                list.viewTreeObserver.removeOnPreDrawListener(this)
                val after = captureRows(list, books)
                val pitch = after.pitch.takeIf { it > 0 } ?: before.pitch
                val oldIndex = oldBooks.withIndex().associate { (i, b) -> b.id to i }
                val newIndex = books.withIndex().associate { (i, b) -> b.id to i }
                val moving = (before.rows.keys + after.rows.keys).mapNotNull { id ->
                    val start = before.rows[id]?.top ?: before.virtualTop(oldIndex[id] ?: return@mapNotNull null, pitch)
                    val end = after.rows[id]?.top ?: after.virtualTop(newIndex[id] ?: return@mapNotNull null, pitch)
                    val shot = after.rows[id]?.shot ?: before.rows[id]?.shot ?: return@mapNotNull null
                    MovingRow(shot, start, end)
                }
                // fotos que não vão ser usadas (a mesma linha antes e depois: fica a de depois)
                val used = moving.map { it.shot }.toSet()
                (before.rows.values + after.rows.values).forEach { if (it.shot !in used) it.shot.recycle() }
                val left = after.left.takeIf { after.rows.isNotEmpty() } ?: before.left
                val layer = ReorderLayer(moving, left, after.clipTop)
                layer.setBounds(0, 0, list.width, list.height)
                after.views.forEach { it.alpha = 0f } // as linhas reais aparecem no fim, já no lugar
                list.overlay.add(layer)
                reorder = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 380
                    interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
                    addUpdateListener { layer.t = it.animatedValue as Float; layer.invalidateSelf() }
                    addListener(object : android.animation.AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: android.animation.Animator) {
                            list.overlay.remove(layer)
                            for (i in 0 until list.childCount) list.getChildAt(i).alpha = 1f
                            moving.forEach { it.shot.recycle() }
                            reorder = null
                        }
                    })
                    start()
                }
                return true
            }
        })
    }

    private class RowShot(val top: Int, val shot: android.graphics.Bitmap)
    private class MovingRow(val shot: android.graphics.Bitmap, val from: Int, val to: Int)

    /** Linhas de livro visíveis (id → posição e "foto"), mais o que é preciso para posições fora da tela. */
    private class Snapshot(val rows: Map<Long, RowShot>, val views: List<View>, val firstIndex: Int,
                           val firstTop: Int, val pitch: Int, val left: Int, val clipTop: Int) {
        /** Onde a linha [index] estaria, mesmo fora da tela (as linhas têm todas a mesma altura). */
        fun virtualTop(index: Int, pitch: Int) = firstTop + (index - firstIndex) * pitch
    }

    private fun captureRows(list: ListView, data: List<Book>): Snapshot {
        val rows = HashMap<Long, RowShot>()
        val views = ArrayList<View>()
        val tops = ArrayList<Int>()
        var firstIndex = -1; var firstTop = 0; var left = 0
        for (i in 0 until list.childCount) {
            val index = list.firstVisiblePosition + i - list.headerViewsCount
            val book = data.getOrNull(index) ?: continue
            val v = list.getChildAt(i)
            if (v.width == 0 || v.height == 0) continue
            val shot = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(shot))
            rows[book.id] = RowShot(v.top, shot)
            views += v
            tops += v.top
            if (firstIndex < 0) { firstIndex = index; firstTop = v.top; left = v.left }
        }
        val pitch = if (tops.size >= 2) tops[1] - tops[0] else views.firstOrNull()?.height ?: 0
        // o cabeçalho ("Todos os livros") não é coberto pelos cartões em movimento
        val clipTop = if (list.firstVisiblePosition == 0 && list.childCount > 0) list.getChildAt(0).bottom else list.paddingTop
        return Snapshot(rows, views, firstIndex, firstTop, pitch, left, clipTop)
    }

    /** Camada desenhada por cima da lista com os cartões em movimento ([t] de 0 a 1). */
    private class ReorderLayer(private val rows: List<MovingRow>, private val left: Int, private val clipTop: Int) :
        android.graphics.drawable.Drawable() {
        var t = 0f
        // filtro: a foto parada em meio pixel não fica serrilhada
        private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        override fun draw(canvas: android.graphics.Canvas) {
            canvas.save()
            canvas.clipRect(0, clipTop, bounds.width(), bounds.height())
            for (r in rows) canvas.drawBitmap(r.shot, left.toFloat(), r.from + (r.to - r.from) * t, paint)
            canvas.restore()
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    private fun toggleDirection() {
        Prefs.sortAscending = !Prefs.sortAscending
        directionButton.animate().rotation(if (Prefs.sortAscending) 0f else 180f).setDuration(260)
            .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        applySort(animate = true)
    }

    override fun saveScroll(): Any = (view as ListView).onSaveInstanceState()!! to (recentRow.parent as View).scrollX

    override fun restoreScroll(state: Any?) {
        val (list, recentX) = state as? Pair<*, *> ?: return
        (view as ListView).onRestoreInstanceState(list as android.os.Parcelable)
        (recentRow.parent as View).let { s -> s.post { s.scrollTo(recentX as Int, 0) } }
    }

    /** Busca por título, autor ou nome do arquivo, sem ligar para acentos e maiúsculas. */
    fun search(text: String) {
        val q = plain(text.trim())
        if (q == query) return
        query = q
        applySort()
    }

    private fun plain(s: String) =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(ACCENTS, "").lowercase()

    private fun showSortMenu() {
        activity.showM3Menu(sortButton, colors.dark, Prefs.LibrarySort.entries.map { sort ->
            MenuEntry(if (Prefs.librarySort == sort) R.drawable.ic_check else null, sort.label) { Prefs.librarySort = sort; applySort(animate = true) }
        })
    }

    // ---- recentes: capas grandes, roláveis na horizontal ----

    private fun bindRecent(recent: List<Book>) {
        while (recentRow.childCount > recent.size) recentRow.removeViewAt(recentRow.childCount - 1)
        while (recentRow.childCount < recent.size) recentRow.addView(recentCard())
        recent.forEachIndexed { i, book ->
            val card = recentRow.getChildAt(i)
            val h = card.tag as RecentHolder
            host.covers.bind(h.cover, book)
            h.title.text = book.title
            h.percent.text = book.percent()
            card.setOnClickListener { host.openBook(book) }
            card.setOnLongClickListener { host.bookOptions(book); true }
        }
    }

    private class RecentHolder(val cover: ImageView, val title: TextView, val percent: TextView)

    /**
     * Cartão de "Continuar lendo": capa grande com o progresso numa pílula no canto de cima, na
     * cor principal do tema do app.
     */
    private fun recentCard(): View = activity.vertical().apply {
        val w = activity.dp(132)
        setPadding(activity.dp(4), activity.dp(4), activity.dp(4), activity.dp(8))
        ripple(colors.stateLayer(colors.onSurface), mask = roundRect(Color.WHITE, activity.dpf(16)))
        val cover = host.covers.newView(activity.dpf(12), colors.surfaceContainerHighest)
        val percent = activity.text("", 13f, colors.onPrimary).apply {
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = roundRect(colors.primary, activity.dpf(10))
            setPadding(activity.dp(8), activity.dp(3), activity.dp(8), activity.dp(3))
        }
        val frame = FrameLayout(activity).apply {
            elevation = activity.dpf(2)
            // cantos arredondados em tudo (capa e sombra), como no print
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, activity.dpf(12))
            }
            clipToOutline = true
            addView(cover, FrameLayout.LayoutParams(-1, -1))
            addView(percent, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
                setMargins(activity.dp(6), activity.dp(6), 0, 0)
            })
        }
        addView(frame, LinearLayout.LayoutParams(w, w * 3 / 2))
        val title = activity.marqueeText(15f, colors.onSurface).apply { setPadding(0, activity.dp(10), 0, 0) }
        addView(title, LinearLayout.LayoutParams(w, -2))
        tag = RecentHolder(cover, title, percent)
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = activity.dp(8) }
    }

    // ---- lista de todos os livros ----

    private class Holder(
        val cover: ImageView,
        val title: TextView,
        val author: TextView,
        val progress: ProgressTrack,
        val percent: TextView,
        val more: ImageView,
    )

    private inner class BookAdapter : BaseAdapter() {
        override fun getCount() = books.size
        override fun getItem(position: Int) = books[position]
        override fun getItemId(position: Int) = books[position].id

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = convertView ?: createRow()
            val h = view.tag as Holder
            val book = books[position]
            h.title.text = book.title
            h.author.text = when (book.status) {
                BookStatus.IMPORTING -> "Importando…"
                BookStatus.FAILED -> "Erro ao importar"
                else -> book.author
            }
            // sem autor (e sem aviso de importação), a linha some e o título fica sozinho
            h.author.visibility = if (h.author.text.isBlank()) View.GONE else View.VISIBLE
            val started = book.lastOpened > 0L && book.status == BookStatus.READY
            h.progress.visibility = if (started) View.VISIBLE else View.GONE
            h.percent.visibility = h.progress.visibility
            h.progress.value = book.progress
            h.percent.text = book.percent()
            h.more.setOnClickListener { host.bookMenu(h.more, book) }
            host.covers.bind(h.cover, book)
            view.alpha = if (book.status == BookStatus.READY) 1f else 0.6f
            return view
        }

        private fun createRow(): View {
            val row = activity.horizontal().apply {
                setPadding(activity.dp(12), activity.dp(12), activity.dp(16), activity.dp(12))
                ripple(colors.stateLayer(colors.onSurface), roundRect(colors.surfaceContainer, activity.dpf(16)), roundRect(Color.WHITE, activity.dpf(16)))
                // o clique é da ListView: o cartão só espelha o estado de "pressionado" do item
                isClickable = false
                isFocusable = false
                isDuplicateParentStateEnabled = true
            }
            val cover = host.covers.newView(activity.dpf(8), colors.surfaceContainerHighest)
            row.addView(cover, LinearLayout.LayoutParams(activity.dp(56), activity.dp(84)))
            val texts = activity.vertical().apply { setPadding(activity.dp(16), 0, 0, 0) }
            val title = activity.marqueeText(16f, colors.onSurface)
            // autor sempre inteiro: quebra em quantas linhas precisar
            val author = activity.text("", 14f, colors.onSurfaceVariant)
            texts.addView(title)
            texts.addView(author, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(2) })
            val progressRow = activity.horizontal().apply { setPadding(0, activity.dp(10), 0, 0) }
            val progress = ProgressTrack(activity, colors.secondaryContainer, colors.primary)
            progressRow.addView(progress, LinearLayout.LayoutParams(0, activity.dp(4), 1f))
            val percent = activity.text("", 12f, colors.onSurfaceVariant).apply { setPadding(activity.dp(10), 0, 0, 0) }
            progressRow.addView(percent)
            texts.addView(progressRow, LinearLayout.LayoutParams(-1, -2))
            row.addView(texts, weight())
            // ⋮ da linha: clicável, mas sem foco, para não bloquear o clique do item na ListView
            val more = ImageView(activity).apply {
                setImageResource(R.drawable.ic_more)
                setColorFilter(colors.onSurfaceVariant)
                setPadding(activity.dp(10), activity.dp(10), activity.dp(10), activity.dp(10))
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(colors.stateLayer(colors.onSurface)), null, oval(Color.WHITE),
                )
                isFocusable = false
            }
            row.addView(more, LinearLayout.LayoutParams(activity.dp(44), activity.dp(44)))
            // ListView não aceita margem direta nos itens: o espaço entre cartões vem de um contêiner
            val wrapper = FrameLayout(activity).apply { setPadding(0, activity.dp(4), 0, activity.dp(4)) }
            wrapper.addView(row, FrameLayout.LayoutParams(-1, -2))
            wrapper.tag = Holder(cover, title, author, progress, percent, more)
            return wrapper
        }
    }

    private companion object {
        const val RECENT = 10
        val ACCENTS = Regex("\\p{Mn}+")
    }
}

// =====================================================================================
// Estantes: carrosséis de capas criados pelo usuário
// =====================================================================================


class ShelvesTab(activity: Activity, host: HomeHost) : HomeTab(activity, host) {

    // embaixo sobra espaço para o botão "+" (que fica por cima) não cobrir a última estante
    private val content = activity.vertical().apply { setPadding(0, 0, 0, activity.dp(96)) }

    override val view: View = ScrollView(activity).noScrollbars().apply {
        overScrollMode = View.OVER_SCROLL_ALWAYS
        isFillViewport = true
        addView(content)
    }

    /** Estantes na tela agora: os livros de cada uma e a fileira que os mostra. */
    private val shown = HashMap<Long, Pair<List<Long>, ShelfStrip>>()

    override fun bind(data: HomeData) {
        // livro tirado de uma estante: some com animação antes de a aba ser remontada
        val removals = shown.mapNotNull { (shelfId, entry) ->
            val now = data.books.filter { shelfId in data.shelvesOf[it.id].orEmpty() }.map { it.id }.toSet()
            val gone = entry.first.filter { it !in now }.toSet()
            if (gone.isEmpty() || data.shelves.none { it.id == shelfId }) null else entry.second to gone
        }
        if (removals.isEmpty()) { rebuild(data); return }
        var pending = removals.size
        removals.forEach { (strip, gone) -> strip.animateRemoval(gone) { if (--pending == 0) rebuild(data) } }
    }

    private fun rebuild(data: HomeData) {
        content.removeAllViews()
        shown.clear()
        val ready = data.books.filter { it.status == BookStatus.READY }
        data.shelves.forEach { shelf ->
            content.addView(section(shelf, ready.filter { shelf.id in data.shelvesOf[it.id].orEmpty() }))
        }
        if (data.shelves.isEmpty()) {
            content.addView(activity.text("Nenhuma estante ainda. Toque em + para criar.", 15f, colors.onSurfaceVariant).apply {
                gravity = Gravity.CENTER
                setPadding(activity.dp(32), activity.dp(40), activity.dp(32), 0)
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun section(shelf: Shelf, books: List<Book>): View {
        // cada estante num cartão um tom mais claro que o fundo
        val box = activity.vertical().apply {
            background = roundRect(colors.surfaceContainerLow, activity.dpf(28))
            setPadding(0, activity.dp(12), 0, activity.dp(16))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                setMargins(activity.dp(12), activity.dp(6), activity.dp(12), activity.dp(6))
            }
        }
        val head = activity.horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(activity.dp(20), 0, activity.dp(8), activity.dp(8))
            addView(activity.text(shelf.name, 18f, colors.onSurface).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, weight())
            addView(activity.text(if (books.size == 1) "1 livro" else "${books.size} livros", 14f, colors.onSurfaceVariant))
            addView(ImageView(activity).apply {
                setImageResource(R.drawable.ic_more)
                setColorFilter(colors.onSurfaceVariant)
                setPadding(activity.dp(10), activity.dp(10), activity.dp(10), activity.dp(10))
                ripple(colors.stateLayer(colors.onSurface), mask = oval(Color.WHITE))
                setOnClickListener { host.shelfMenu(this, shelf) }
            }, LinearLayout.LayoutParams(activity.dp(40), activity.dp(40)))
        }
        box.addView(head)

        if (books.isEmpty()) {
            box.addView(activity.text("Nenhum livro. Use \"Adicionar à estante\" no menu de um livro.", 14f, colors.onSurfaceVariant).apply {
                setPadding(activity.dp(20), activity.dp(8), activity.dp(20), activity.dp(8))
            })
        } else {
            box.addView(strip(shelf.id, books).also { shown[shelf.id] = books.map(Book::id) to it })
        }
        return box
    }

    /** Estante em "sanfona" ligada à rolagem (ver [ShelfStrip]). */
    private fun strip(shelfId: Long, books: List<Book>) = ShelfStrip(activity, shelfId, books.map { book ->
        ShelfStrip.Item(book.id, book.title, bindCover = { v -> host.covers.bind(v, book) }, onOpen = { host.openBook(book) }, onOptions = { host.bookOptions(book) })
    }) { radius -> host.covers.newView(radius, colors.surfaceContainerHighest) }
}

// ---------------------------------------------------------------------------------------------
// Configurações: pasta, atualizar, tema do app e exportar dados
// ---------------------------------------------------------------------------------------------

class SettingsTab(activity: Activity, host: HomeHost) : HomeTab(activity, host) {

    /** Botões Sistema/Claro/Escuro: ficam fora do fade da troca de tema (animam sozinhos). */
    var themeButtons: View? = null
        private set

    /** Interruptor das cores dinâmicas: também fica fora do fade e anima sozinho. */
    var dynamicSwitch: View? = null
        private set

    private val folderPath = activity.text("", 16f, colors.onSurface)

    /** Vão entre os botões de um par (fino, como num grupo de botões conectados do M3 Expressive). */
    private val pairGap = activity.dp(2)

    private val content = activity.vertical().apply {
        setPadding(activity.dp(16), activity.dp(4), activity.dp(16), activity.dp(24))

        addView(card("Aparência").apply {
            val themes = listOf(Prefs.AppTheme.SYSTEM, Prefs.AppTheme.LIGHT, Prefs.AppTheme.DARK)
            // a tela é remontada na troca de tema: os botões nascem no tema antigo e animam até o novo
            val shown = host.themeShownBefore ?: Prefs.appTheme
            val buttons = activity.segmented(colors.dark, listOf("Sistema", "Claro", "Escuro"), themes.indexOf(shown), heightDp = 52) {
                host.changeAppTheme(themes[it])
            }
            addView(buttons)
            themeButtons = buttons
            if (shown != Prefs.appTheme) buttons.post { buttons.selectSegment(themes.indexOf(Prefs.appTheme)) }
            if (AppColors.supportsDynamic) addView(dynamicColorsRow(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(12) })
        })

        addView(card("Biblioteca").apply {
            addView(outlinedField("Pasta de livros", folderPath) { host.pickFolder() })
            // "Selecionar pasta" e "Reescanear" lado a lado, dividindo a largura
            addView(activity.horizontal().apply {
                addView(tonalButton("Selecionar pasta", left = true) { host.pickFolder() },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = pairGap })
                addView(tonalButton("Reescanear", left = false) { host.rescan() }, LinearLayout.LayoutParams(0, -2, 1f))
                stretchOnPress(children()) // o tocado alarga e o vizinho cede
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(16) })
        })

        addView(card("Dados").apply {
            // importar e exportar lado a lado, dividindo a largura
            addView(activity.horizontal().apply {
                addView(tonalButton("Importar dados", left = true) { host.importData() },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = pairGap })
                addView(tonalButton("Exportar dados", left = false) { host.exportData() }, LinearLayout.LayoutParams(0, -2, 1f))
                stretchOnPress(children())
            }, LinearLayout.LayoutParams(-1, -2))
        })
    }

    // cabe na tela: não rola (só se a tela for pequena demais para tudo)
    override val view: View = ScrollView(activity).noScrollbars().apply {
        overScrollMode = View.OVER_SCROLL_ALWAYS // não rola (cabe na tela), mas ainda "estica" ao puxar
        isFillViewport = true
        addView(content)
    }

    override fun bind(data: HomeData) {
        folderPath.text = host.folderPath ?: "Nenhuma pasta escolhida. Toque para escolher."
    }

    /** "Cores dinâmicas" com um interruptor; tocar na linha toda também alterna. */
    private fun dynamicColorsRow() = activity.horizontal().apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = activity.dp(56)
        // a tela é remontada ao trocar: o interruptor nasce como estava e desliza até o novo estado
        val shown = host.dynamicShownBefore ?: Prefs.dynamicColors
        val toggle = M3Switch(activity, colors).apply {
            setChecked(shown)
            onChange = { on -> host.setDynamicColors(on) }
        }
        dynamicSwitch = toggle
        if (shown != Prefs.dynamicColors) toggle.post { toggle.setChecked(Prefs.dynamicColors, animate = true) }
        addView(activity.text("Cores dinâmicas", 16f, colors.onSurface), weight())
        addView(toggle)
        setOnClickListener { toggle.performClick() }
    }

    /** Bloco arredondado com o título da seção no topo, como nas configurações do Material 3. */
    private fun card(title: String) = activity.vertical().apply {
        background = roundRect(colors.surfaceContainer, activity.dpf(24))
        setPadding(activity.dp(20), activity.dp(20), activity.dp(20), activity.dp(20))
        addView(activity.text(title, 18f, colors.primary).apply {
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setPadding(0, 0, 0, activity.dp(16))
        })
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(12) }
    }

    /**
     * Campo com contorno e rótulo "cortando" a borda de cima (estilo outlined do M3). Só mostra o
     * caminho; tocar nele abre o seletor de pasta.
     */
    private fun outlinedField(label: String, value: TextView, onClick: () -> Unit) = FrameLayout(activity).apply {
        val box = FrameLayout(activity).apply {
            ripple(colors.stateLayer(colors.onSurface), roundRect(Color.TRANSPARENT, activity.dpf(6), colors.outline, activity.dp(1)),
                roundRect(Color.WHITE, activity.dpf(6)))
            setPadding(activity.dp(16), activity.dp(18), activity.dp(16), activity.dp(18))
            addView(value)
            setOnClickListener { onClick() }
            contentDescription = "$label. Toque para trocar."
        }
        addView(box, FrameLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(8) })
        // o fundo do rótulo é a cor do cartão: "apaga" o pedaço da borda atrás dele
        addView(activity.text(label, 12.5f, colors.onSurfaceVariant).apply {
            setBackgroundColor(colors.surfaceContainer)
            setPadding(activity.dp(4), 0, activity.dp(4), 0)
        }, FrameLayout.LayoutParams(-2, activity.dp(16), Gravity.TOP or Gravity.START).apply { marginStart = activity.dp(12) })
    }

    /** Botão "tonal" do M3: pílula em secondaryContainer. */
    /** [left]: botão da esquerda do par (os cantos retos ficam do lado do outro botão). */
    private fun tonalButton(label: String, left: Boolean, onClick: () -> Unit) = activity.text(label, 15f, colors.onSecondaryContainer).apply {
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        gravity = Gravity.CENTER
        setPadding(activity.dp(12), activity.dp(18), activity.dp(12), activity.dp(18))
        // dois botões dividindo a largura: o texto diminui um pouco em vez de quebrar a linha
        maxLines = 1
        setAutoSizeTextTypeUniformWithConfiguration(11, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        // par "conectado" do M3 Expressive: cantos de fora bem arredondados, os do meio (de frente
        // para o outro botão) quase retos, separados por um vão fino
        val outer = activity.dpf(28)
        val inner = activity.dpf(8)
        val shape = roundRect(colors.secondaryContainer, 0f).apply {
            // ordem: sup. esquerdo, sup. direito, inf. direito, inf. esquerdo (x e y de cada)
            cornerRadii = if (left) floatArrayOf(outer, outer, inner, inner, inner, inner, outer, outer)
            else floatArrayOf(inner, inner, outer, outer, outer, outer, inner, inner)
        }
        ripple(colors.stateLayer(colors.onSecondaryContainer), shape)
        setOnClickListener { onClick() }
    }
}

/** Filhos diretos de um ViewGroup, em ordem. */
private fun android.view.ViewGroup.children(): List<View> = List(childCount) { getChildAt(it) }
