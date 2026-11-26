package dev.reisarthur.papyrus.library

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.TextUtils
import android.view.DragEvent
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
import dev.reisarthur.papyrus.data.Locator
import dev.reisarthur.papyrus.data.NoteItem
import dev.reisarthur.papyrus.data.Shelf
import dev.reisarthur.papyrus.ui.AppColors
import dev.reisarthur.papyrus.ui.dp
import dev.reisarthur.papyrus.ui.dpf
import dev.reisarthur.papyrus.ui.horizontal
import dev.reisarthur.papyrus.ui.oval
import dev.reisarthur.papyrus.ui.ripple
import dev.reisarthur.papyrus.ui.roundRect
import dev.reisarthur.papyrus.ui.text
import dev.reisarthur.papyrus.ui.vertical
import dev.reisarthur.papyrus.ui.weight
import kotlin.math.abs
import dev.reisarthur.papyrus.ui.noScrollbars

/** Tudo que as abas mostram, carregado de uma vez do banco. */
class HomeData(
    val books: List<Book>,
    val shelves: List<Shelf>,
    /** livro -> estante (livros fora do mapa estão sem estante) */
    val shelfOf: Map<Long, Long>,
    val notes: List<NoteItem>,
)

/** O que as abas pedem para a tela inicial fazer. */
interface HomeHost {
    val colors: AppColors
    val covers: Covers
    fun openBook(book: Book, at: Locator? = null)
    fun bookMenu(anchor: View, book: Book)
    fun bookOptions(book: Book)
    fun moveToShelf(bookId: Long, shelfId: Long?)
    fun newShelf()
    fun shelfMenu(anchor: View, shelf: Shelf)
}

/** Uma aba da tela inicial: a view é criada uma vez e atualizada a cada [bind]. */
abstract class HomeTab(protected val activity: Activity, protected val host: HomeHost) {
    protected val colors get() = host.colors
    abstract val view: View
    abstract fun bind(data: HomeData)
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

private fun Book.percent() = "${(progress * 100).toInt()}%"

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
    }
    private val header = activity.vertical().apply {
        addView(activity.text("Continuar lendo", 22f, colors.onSurface).apply {
            setPadding(activity.dp(20), activity.dp(4), activity.dp(20), activity.dp(12))
        })
        addView(HorizontalScrollView(activity).noScrollbars().apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_ALWAYS
            addView(recentRow)
        })
        addView(activity.text("Todos os livros", 22f, colors.onSurface).apply {
            setPadding(activity.dp(20), activity.dp(28), activity.dp(20), activity.dp(8))
        })
    }
    /** Cabeçalho só aparece com algum livro já começado; envolto para poder sumir na ListView. */
    private val headerHolder = FrameLayout(activity).apply { addView(header) }

    override val view: View = ListView(activity).noScrollbars().apply {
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
        val recent = data.books.filter { it.lastOpened > 0 && it.status == BookStatus.READY }
            .sortedByDescending { it.lastOpened }.take(RECENT)
        header.visibility = if (recent.isEmpty()) View.GONE else View.VISIBLE
        bindRecent(recent)
        // a importação avisa várias vezes: só redesenha se algo mudou de fato
        if (data.books != books) {
            books = data.books
            adapter.notifyDataSetChanged()
        }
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
            h.percent.text = "${book.percent()} lido"
            h.progress.value = book.progress
            card.setOnClickListener { host.openBook(book) }
            card.setOnLongClickListener { host.bookOptions(book); true }
        }
    }

    private class RecentHolder(val cover: ImageView, val title: TextView, val percent: TextView, val progress: ProgressTrack)

    private fun recentCard(): View = activity.vertical().apply {
        val w = activity.dp(132)
        setPadding(activity.dp(4), activity.dp(4), activity.dp(4), activity.dp(8))
        ripple(colors.stateLayer(colors.onSurface), mask = roundRect(Color.WHITE, activity.dpf(16)))
        val cover = host.covers.newView(activity.dpf(12), colors.surfaceContainerHighest).apply { elevation = activity.dpf(2) }
        addView(cover, LinearLayout.LayoutParams(w, w * 3 / 2))
        val title = activity.text("", 15f, colors.onSurface).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, activity.dp(10), 0, 0)
        }
        addView(title, LinearLayout.LayoutParams(w, -2))
        val percent = activity.text("", 13f, colors.onSurfaceVariant).apply { setPadding(0, activity.dp(2), 0, activity.dp(6)) }
        addView(percent)
        val progress = ProgressTrack(activity, colors.secondaryContainer, colors.primary)
        addView(progress, LinearLayout.LayoutParams(w, activity.dp(4)))
        tag = RecentHolder(cover, title, percent, progress)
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
                // "autor • tipo do arquivo" (só o tipo quando o livro não informa o autor)
                else -> listOf(book.author, book.format.name).filter { it.isNotBlank() }.joinToString(" • ")
            }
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
                ripple(colors.stateLayer(colors.onSurface), roundRect(colors.surfaceContainerLow, activity.dpf(16)), roundRect(Color.WHITE, activity.dpf(16)))
                // o clique é da ListView: o cartão só espelha o estado de "pressionado" do item
                isClickable = false
                isFocusable = false
                isDuplicateParentStateEnabled = true
            }
            val cover = host.covers.newView(activity.dpf(8), colors.surfaceContainerHighest)
            row.addView(cover, LinearLayout.LayoutParams(activity.dp(56), activity.dp(84)))
            val texts = activity.vertical().apply { setPadding(activity.dp(16), 0, 0, 0) }
            val title = activity.text("", 16f, colors.onSurface).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
            val author = activity.text("", 14f, colors.onSurfaceVariant).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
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
    }
}

// =====================================================================================
// Estantes: carrosséis de capas criados pelo usuário; arrastar uma capa para outra estante move o livro
// =====================================================================================

/** Altura comum dos avisos de "vazio" (estantes e notas ficam alinhados). */
internal fun Activity.emptyStateTop() = dp(40)

class ShelvesTab(activity: Activity, host: HomeHost) : HomeTab(activity, host) {

    private val content = activity.vertical().apply { setPadding(0, 0, 0, activity.dp(24)) }

    override val view: View = ScrollView(activity).noScrollbars().apply {
        overScrollMode = View.OVER_SCROLL_ALWAYS
        addView(content)
    }

    override fun bind(data: HomeData) {
        content.removeAllViews()
        val ready = data.books.filter { it.status == BookStatus.READY }
        data.shelves.forEach { shelf ->
            content.addView(section(shelf, ready.filter { data.shelfOf[it.id] == shelf.id }))
        }
        // "Nova estante" logo depois da última estante (ou sozinho, na altura do aviso das Notas)
        content.addView(newShelfButton(), LinearLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = if (data.shelves.isEmpty()) activity.emptyStateTop() else activity.dp(4)
        })
    }

    /** Botão "da cor do fundo": só ícone e texto, com a ondinha do toque. */
    private fun newShelfButton() = activity.horizontal().apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(activity.dp(16), activity.dp(12), activity.dp(20), activity.dp(12))
        ripple(colors.stateLayer(colors.primary), mask = roundRect(Color.WHITE, activity.dpf(24)))
        addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_add)
            setColorFilter(colors.primary)
        }, LinearLayout.LayoutParams(activity.dp(22), activity.dp(22)).apply { marginEnd = activity.dp(10) })
        addView(activity.text("Nova estante", 15f, colors.primary))
        setOnClickListener { host.newShelf() }
    }

    /** Uma estante: nome + quantidade + ⋮, e um carrossel de capas. Recebe capas arrastadas. */
    private fun section(shelf: Shelf, books: List<Book>): View {
        val box = activity.vertical().apply { setPadding(0, activity.dp(8), 0, activity.dp(20)) }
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
            box.addView(activity.text("Nenhum livro. Toque em ⋮ para adicionar.", 14f, colors.onSurfaceVariant).apply {
                setPadding(activity.dp(20), activity.dp(8), activity.dp(20), activity.dp(8))
            })
        } else {
            val row = activity.horizontal().apply { setPadding(activity.dp(16), activity.dp(4), activity.dp(6), activity.dp(8)) }
            books.forEach { book -> row.addView(shelfCover(book)) }
            box.addView(Carousel(activity).noScrollbars().apply {
                overScrollMode = View.OVER_SCROLL_ALWAYS
                clipToPadding = false
                addView(row)
            })
        }

        // destino do arraste: a estante inteira (nome + capas) acende enquanto a capa está sobre ela
        box.setOnDragListener { v, e ->
            when (e.action) {
                DragEvent.ACTION_DRAG_STARTED -> e.localState is Long
                DragEvent.ACTION_DRAG_ENTERED -> { v.background = roundRect(colors.secondaryContainer, activity.dpf(20)); true }
                DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> { v.background = null; true }
                DragEvent.ACTION_DROP -> { host.moveToShelf(e.localState as Long, shelf.id); true }
                else -> true
            }
        }
        return box
    }

    private fun shelfCover(book: Book): View {
        val w = activity.dp(104)
        return host.covers.newView(activity.dpf(10), colors.surfaceContainerHighest).apply {
            elevation = activity.dpf(2)
            host.covers.bind(this, book)
            contentDescription = book.title
            layoutParams = LinearLayout.LayoutParams(w, w * 3 / 2).apply { marginEnd = activity.dp(10) }
            setOnClickListener { host.openBook(book) }
            // segurar e arrastar: a própria capa vira a "sombra" que acompanha o dedo
            setOnLongClickListener { v ->
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                v.startDragAndDrop(ClipData.newPlainText("livro", book.title), View.DragShadowBuilder(v), book.id, 0)
                true
            }
        }
    }

    /**
     * Carrossel: rola livre com o dedo e, quando para, encaixa na capa mais próxima
     * (nenhuma capa fica cortada no começo da fileira).
     */
    private class Carousel(context: Context) : HorizontalScrollView(context) {
        private var touching = false
        private val snap = Runnable { snapToNearest() }

        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> touching = true
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> { touching = false; scheduleSnap() }
            }
            return super.onTouchEvent(e)
        }

        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
            super.onScrollChanged(l, t, oldl, oldt)
            if (!touching) scheduleSnap() // ainda deslizando pelo impulso: encaixa quando parar
        }

        private fun scheduleSnap() {
            removeCallbacks(snap)
            postDelayed(snap, 90)
        }

        private fun snapToNearest() {
            val row = getChildAt(0) as? ViewGroup ?: return
            if (row.childCount == 0 || !canScrollHorizontally(1) && scrollX > 0) return // no fim: fica no fim
            val target = (0 until row.childCount).map { row.getChildAt(it).left - row.paddingLeft }
                .minByOrNull { abs(it - scrollX) } ?: return
            if (target != scrollX) smoothScrollTo(target, 0)
        }
    }
}

// =====================================================================================
// Notas: todas as notas escritas, com o livro de origem logo abaixo
// =====================================================================================

class NotesTab(activity: Activity, host: HomeHost) : HomeTab(activity, host) {

    private var notes: List<NoteItem> = emptyList()
    private var booksById: Map<Long, Book> = emptyMap()
    private val adapter = NotesAdapter()
    private val empty = activity.text("Nenhuma nota ainda.", 15f, colors.onSurfaceVariant).apply {
        gravity = Gravity.CENTER
        setPadding(activity.dp(32), 0, activity.dp(32), 0)
    }
    private val list = ListView(activity).noScrollbars().apply {
        overScrollMode = View.OVER_SCROLL_ALWAYS
        divider = null
        dividerHeight = 0
        selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        setPadding(activity.dp(12), activity.dp(4), activity.dp(12), activity.dp(16))
        clipToPadding = false
        adapter = this@NotesTab.adapter
        setOnItemClickListener { _, _, pos, _ ->
            val n = notes[pos]
            booksById[n.annotation.bookId]?.let { host.openBook(it, n.annotation.start) }
        }
    }

    override val view: View = FrameLayout(activity).apply {
        addView(list)
        // mesma altura e mesmo centro do botão "Nova estante" na aba Estantes vazia
        addView(empty, FrameLayout.LayoutParams(-1, activity.dp(46), Gravity.TOP).apply { topMargin = activity.emptyStateTop() })
    }

    override fun bind(data: HomeData) {
        booksById = data.books.associateBy { it.id }
        // notas de livros que não estão na pasta agora ficam guardadas, mas não aparecem
        val visible = data.notes.filter { booksById[it.annotation.bookId]?.status == BookStatus.READY }
        empty.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
        if (visible != notes) {
            notes = visible
            adapter.notifyDataSetChanged()
        }
    }

    private class Holder(val strip: View, val note: TextView, val quote: TextView, val book: TextView)

    private inner class NotesAdapter : BaseAdapter() {
        override fun getCount() = notes.size
        override fun getItem(position: Int) = notes[position]
        override fun getItemId(position: Int) = notes[position].annotation.id

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = convertView ?: createRow()
            val h = view.tag as Holder
            val n = notes[position]
            h.strip.background = roundRect(n.annotation.color, activity.dpf(2))
            h.note.text = n.annotation.note
            h.quote.text = "“${n.annotation.quote.trim()}”"
            h.quote.visibility = if (n.annotation.quote.isBlank()) View.GONE else View.VISIBLE
            h.book.text = n.bookTitle
            return view
        }

        private fun createRow(): View {
            val row = activity.horizontal().apply {
                setPadding(activity.dp(16), activity.dp(14), activity.dp(16), activity.dp(14))
                ripple(colors.stateLayer(colors.onSurface), roundRect(colors.surfaceContainerLow, activity.dpf(16)), roundRect(Color.WHITE, activity.dpf(16)))
                isClickable = false
                isFocusable = false
                isDuplicateParentStateEnabled = true
            }
            // faixa com a cor da marcação
            val strip = View(activity)
            row.addView(strip, LinearLayout.LayoutParams(activity.dp(4), -1).apply { marginEnd = activity.dp(14) })
            val texts = activity.vertical()
            val note = activity.text("", 16f, colors.onSurface).apply { maxLines = 8; ellipsize = TextUtils.TruncateAt.END }
            val quote = activity.text("", 13f, colors.onSurfaceVariant).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTypeface(typeface, android.graphics.Typeface.ITALIC)
                setPadding(0, activity.dp(6), 0, 0)
            }
            val book = activity.text("", 13f, colors.primary).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, activity.dp(8), 0, 0)
            }
            texts.addView(note)
            texts.addView(quote)
            texts.addView(book)
            row.addView(texts, weight())
            val wrapper = FrameLayout(activity).apply { setPadding(0, activity.dp(4), 0, activity.dp(4)) }
            wrapper.addView(row, FrameLayout.LayoutParams(-1, -2))
            wrapper.tag = Holder(strip, note, quote, book)
            return wrapper
        }
    }
}
