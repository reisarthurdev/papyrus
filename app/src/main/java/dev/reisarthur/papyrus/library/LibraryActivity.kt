package dev.reisarthur.papyrus.library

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
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.reisarthur.papyrus.R
import dev.reisarthur.papyrus.data.Book
import dev.reisarthur.papyrus.data.BookFiles
import dev.reisarthur.papyrus.data.BookStatus
import dev.reisarthur.papyrus.data.Database
import dev.reisarthur.papyrus.data.Locator
import dev.reisarthur.papyrus.data.Prefs
import dev.reisarthur.papyrus.data.Shelf
import dev.reisarthur.papyrus.reader.ReaderActivity
import dev.reisarthur.papyrus.ui.MenuEntry
import dev.reisarthur.papyrus.ui.alert
import dev.reisarthur.papyrus.ui.appColors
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
 * - Biblioteca: livros lidos por último em destaque + todos os livros;
 * - Estantes: prateleiras do usuário (arrastar capas entre elas);
 * - Notas: todas as notas escritas, com o livro de origem.
 * Os livros vêm da pasta escolhida pelo usuário; nada é baixado da internet.
 */
class LibraryActivity : Activity(), LibraryManager.Listener, HomeHost {

    override val colors by lazy { appColors }
    override val covers by lazy { Covers(this) }
    private val db get() = Database.instance
    private var data = HomeData(emptyList(), emptyList(), emptyMap(), emptyList())
    private lateinit var status: TextView
    private lateinit var statusBar: LinearLayout
    private lateinit var title: TextView
    private lateinit var empty: LinearLayout
    /** Rolagem em volta da tela vazia: só existe para dar a "esticadinha" ao puxar, como na lista. */
    private lateinit var emptyScroll: ScrollView
    private lateinit var pager: SwipePager
    /** ⋮ com as ações da pasta: só aparece na aba Biblioteca. */
    private lateinit var more: ImageView
    private lateinit var nav: LinearLayout
    private val tabs by lazy { listOf(LibraryTab(this, this), ShelvesTab(this, this), NotesTab(this, this)) }
    private var current = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = savedInstanceState?.getInt(STATE_TAB) ?: 0
        setContentView(buildViews())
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
        showStatus(LibraryManager.status)
        reload()
    }

    override fun onDestroy() {
        super.onDestroy()
        LibraryManager.removeListener(this)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // nas outras abas, voltar leva para a Biblioteca antes de sair
        if (current != 0) selectTab(0) else @Suppress("DEPRECATION") super.onBackPressed()
    }

    override fun onLibraryChanged(status: String?, listChanged: Boolean) {
        showStatus(status)
        if (listChanged) reload()
    }

    /** Lê livros, estantes e notas de uma vez e atualiza as três abas. */
    private fun reload() {
        Bg.load({ HomeData(db.books(), db.shelves(), db.shelfOfBooks(), db.notes()) }) { r ->
            data = r.getOrNull() ?: return@load
            tabs.forEach { it.bind(data) }
            updateEmptyState()
        }
    }

    // ---------------- Interface ----------------

    private fun buildViews(): View {
        val root = vertical().apply { setBackgroundColor(colors.surface) }

        // barra superior: título da aba à esquerda, ⋮ com as ações da biblioteca à direita
        val bar = horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(8), dp(4), dp(8))
        }
        title = text("Biblioteca", 30f, colors.onSurface)
        bar.addView(title, weight())
        more = icon(R.drawable.ic_more) {
            showM3Menu(more, isNightMode(), listOf(
                MenuEntry(R.drawable.ic_refresh, "Atualizar") { rescan() },
                MenuEntry(R.drawable.ic_folder, "Escolher pasta de livros") { pickFolder() },
            ))
        }.apply { contentDescription = "Mais opções" }
        bar.addView(more)
        root.addView(bar)

        statusBar = horizontal().apply {
            setPadding(dp(16), dp(10), dp(16), dp(10))
            visibility = View.GONE
            background = roundRect(colors.secondaryContainer, dpf(16))
            addView(ProgressBar(context).apply {
                isIndeterminate = true
                indeterminateTintList = android.content.res.ColorStateList.valueOf(colors.onSecondaryContainer)
            }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(12) })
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
        root.addView(pager, LinearLayout.LayoutParams(-1, 0, 1f))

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
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                (if (isNightMode()) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR)
        }
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(colors.surface))
        return root
    }

    // ---------------- Barra de navegação (abas) ----------------

    private class NavItem(val pill: View, val icon: ImageView, val label: TextView)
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
            R.drawable.ic_notes to "Notas",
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
        current = index
        title.text = TAB_TITLES[index]
        // invisível (não "sumido"): a barra mantém a altura e o título não pula ao trocar de aba
        more.visibility = if (index == 0) View.VISIBLE else View.INVISIBLE
        pager.select(index, animate)
        navItems.forEachIndexed { i, item ->
            val active = i == index
            if (active && changed) {
                // a pílula cresce a partir do centro, como no Material 3
                item.pill.scaleX = 0.4f
                item.pill.alpha = 0f
                item.pill.animate().scaleX(1f).alpha(1f).setDuration(220)
                    .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            } else if (!active) {
                item.pill.animate().cancel()
                item.pill.alpha = 0f
            } else {
                item.pill.alpha = 1f
            }
            item.icon.setColorFilter(if (active) colors.onSecondaryContainer else colors.onSurfaceVariant)
            item.label.setTextColor(if (active) colors.onSurface else colors.onSurfaceVariant)
            item.label.typeface = if (active) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
        }
        updateEmptyState()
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
            "Nenhum PDF, EPUB ou TXT encontrado nessa pasta.\nCopie seus livros para lá e toque em Atualizar no menu ⋮."
        }
    }

    private fun showStatus(msg: String?) {
        statusBar.visibility = if (msg == null) View.GONE else View.VISIBLE
        status.text = msg.orEmpty()
    }

    private fun icon(res: Int, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(res)
        setColorFilter(colors.onSurfaceVariant)
        setPadding(dp(12), dp(12), dp(12), dp(12))
        ripple(colors.stateLayer(colors.onSurface), mask = oval(Color.WHITE))
        setOnClickListener { onClick() }
    }

    private fun rescan() {
        if (Prefs.libraryTreeUri == null) pickFolder() else LibraryManager.scan(this)
    }

    override fun openBook(book: Book, at: Locator?) {
        when (book.status) {
            BookStatus.READY -> {
                val intent = Intent(this, ReaderActivity::class.java).putExtra(ReaderActivity.EXTRA_BOOK_ID, book.id)
                if (at != null) intent.putExtra(ReaderActivity.EXTRA_SECTION, at.section).putExtra(ReaderActivity.EXTRA_OFFSET, at.offset)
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

    override fun bookOptions(book: Book) {
        val items = arrayOf("Renomear", "Estante", "Reimportar (refazer a formatação)", "Excluir o arquivo do aparelho")
        alert(isNightMode())
            .setTitle(book.title)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showRename(book)
                    1 -> chooseShelf(book)
                    2 -> LibraryManager.reimport(this, book.id)
                    3 -> confirmDelete(book)
                }
            }
            .show()
    }

    /** Menu do ⋮ de cada linha da lista. */
    override fun bookMenu(anchor: View, book: Book) {
        showM3Menu(anchor, isNightMode(), listOf(
            MenuEntry(R.drawable.ic_text, "Renomear") { showRename(book) },
            MenuEntry(R.drawable.ic_shelves, "Estante") { chooseShelf(book) },
            MenuEntry(R.drawable.ic_refresh, "Reimportar") { LibraryManager.reimport(this, book.id) },
            MenuEntry(R.drawable.ic_close, "Excluir") { confirmDelete(book) },
        ))
    }

    // ---------------- Renomear ----------------

    private fun showRename(book: Book) {
        prompt("Renomear livro", "O arquivo na pasta também é renomeado.", book.title) { title ->
            if (title != book.title) rename(book, title)
        }
    }

    /** Diálogo com um campo de texto (teclado já aberto); [onSave] recebe o texto sem espaços nas pontas. */
    private fun prompt(title: String, message: String?, initial: String, onSave: (String) -> Unit) {
        val input = android.widget.EditText(this).apply {
            setText(initial)
            setSelectAllOnFocus(true)
            setSingleLine()
            setTextColor(colors.onSurface)
            background = roundRect(colors.surfaceContainerHighest, dpf(12))
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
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
            MenuEntry(R.drawable.ic_add, "Adicionar livros") { chooseBooks(shelf) },
            MenuEntry(R.drawable.ic_text, "Renomear") {
                prompt("Renomear estante", null, shelf.name) { name -> Bg.load({ db.renameShelf(shelf.id, name) }) { reload() } }
            },
            MenuEntry(R.drawable.ic_close, "Excluir") {
                alert(isNightMode())
                    .setTitle("Excluir a estante \"${shelf.name}\"?")
                    .setMessage("Os livros dela voltam para Sem estante. Nenhum arquivo é apagado.")
                    .setPositiveButton("Excluir") { _, _ -> Bg.load({ db.deleteShelf(shelf.id) }) { reload() } }
                    .setNegativeButton("Cancelar", null)
                    .show()
            },
        ))
    }

    /** Lista de livros com caixas de marcar: marcados ficam nesta estante, desmarcados saem dela. */
    private fun chooseBooks(shelf: Shelf) {
        val books = data.books.filter { it.status == BookStatus.READY }
        if (books.isEmpty()) return
        val boxes = books.map { book ->
            android.widget.CheckBox(this).apply {
                text = book.title
                textSize = 15f
                setTextColor(colors.onSurface)
                buttonTintList = android.content.res.ColorStateList.valueOf(colors.primary)
                isChecked = data.shelfOf[book.id] == shelf.id
                setPadding(dp(8), dp(10), 0, dp(10))
            }
        }
        val list = vertical().apply { setPadding(dp(16), 0, dp(16), 0); boxes.forEach { addView(it) } }
        val scroll = ScrollView(this).noScrollbars().apply { addView(list) }
        // a lista rola dentro do diálogo sem empurrar os botões para fora da tela
        val box = FrameLayout(this).apply {
            addView(scroll, FrameLayout.LayoutParams(-1, minOf(dp(56) * books.size, resources.displayMetrics.heightPixels / 2)))
        }
        alert(isNightMode())
            .setTitle("Livros em \"${shelf.name}\"")
            .setView(box)
            .setPositiveButton("Salvar") { _, _ ->
                Bg.load({
                    books.forEachIndexed { i, book ->
                        val inShelf = data.shelfOf[book.id] == shelf.id
                        if (boxes[i].isChecked != inShelf) db.setShelf(book.id, if (boxes[i].isChecked) shelf.id else null)
                    }
                }) { reload() }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /** Escolher a estante de um livro pelo menu dele (na Biblioteca). */
    private fun chooseShelf(book: Book) {
        if (data.shelves.isEmpty()) {
            Toast.makeText(this, "Crie uma estante na aba Estantes primeiro.", Toast.LENGTH_SHORT).show()
            return
        }
        val names = data.shelves.map { it.name } + "Nenhuma"
        alert(isNightMode())
            .setTitle("Estante de \"${book.title}\"")
            .setItems(names.toTypedArray()) { _, which -> moveToShelf(book.id, data.shelves.getOrNull(which)?.id) }
            .show()
    }

    override fun moveToShelf(bookId: Long, shelfId: Long?) {
        if (data.shelfOf[bookId] == shelfId) return // soltou na mesma estante
        Bg.load({ db.setShelf(bookId, shelfId) }) { reload() }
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

    private fun pickFolder() {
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
                updateEmptyState()
                LibraryManager.scan(this)
            }
        }
    }

    private companion object {
        const val REQ_FOLDER = 10
        const val STATE_TAB = "tab"
        val TAB_TITLES = listOf("Biblioteca", "Estantes", "Notas")
    }
}
