package dev.reisarthur.papyrus.reader

import android.app.Activity
import android.app.Dialog
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import dev.reisarthur.papyrus.util.TextUtil
import dev.reisarthur.papyrus.R
import dev.reisarthur.papyrus.data.Annotation
import dev.reisarthur.papyrus.data.Bookmark
import dev.reisarthur.papyrus.data.Locator
import dev.reisarthur.papyrus.data.TocEntry
import dev.reisarthur.papyrus.dict.Definitions
import dev.reisarthur.papyrus.library.SwipePager
import dev.reisarthur.papyrus.ui.SpringInterpolator
import dev.reisarthur.papyrus.ui.CookieDrawable
import dev.reisarthur.papyrus.ui.ripple
import dev.reisarthur.papyrus.ui.AppColors
import dev.reisarthur.papyrus.ui.HighlightColor
import dev.reisarthur.papyrus.ui.dp
import dev.reisarthur.papyrus.ui.dpf
import dev.reisarthur.papyrus.ui.fullScreenDialog
import dev.reisarthur.papyrus.ui.horizontal
import dev.reisarthur.papyrus.ui.matchWrap
import dev.reisarthur.papyrus.ui.roundRect
import dev.reisarthur.papyrus.ui.text
import dev.reisarthur.papyrus.ui.vertical
import dev.reisarthur.papyrus.ui.weight
import dev.reisarthur.papyrus.ui.noScrollbars

/**
 * Painel com três abas: Sumário, Marcadores e Notas (destaques), cada item com o número da página.
 */
class ContentsPanel(
    private val activity: Activity,
    private val dark: Boolean,
    private val content: BookContent,
    private val toc: List<TocEntry>,
    private val bookmarks: List<Bookmark>,
    private val annotations: List<Annotation>,
    private val currentPage: Int,
    private val actions: Actions,
) {
    interface Actions {
        fun goTo(at: Locator)
        fun deleteBookmark(b: Bookmark)
        fun editAnnotation(a: Annotation)
        /** Fechado pelo voltar do sistema (o X do painel não conta: ele só fecha o painel). */
        fun backPressed() {}
    }

    private val colors = AppColors(dark)
    private lateinit var dialog: Dialog
    private var tabViews: List<TextView> = emptyList()
    private val pager = SwipePager(activity)

    fun show(initialTab: Int = 0) {
        val root = activity.vertical()
        root.fitsSystemWindows = true
        // X e abas na mesma linha, dividindo a largura
        val tabs = activity.horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(activity.dp(12), activity.dp(8), activity.dp(12), activity.dp(8))
        }
        // X destacado: "biscoito" na cor de destaque (mais saturada) por trás, X branco
        tabs.addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(android.graphics.Color.WHITE)
            setPadding(activity.dp(8), activity.dp(8), activity.dp(8), activity.dp(8))
            ripple(colors.stateLayer(android.graphics.Color.WHITE), CookieDrawable(colors.primaryContainer))
            setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(activity.dp(TAB_HEIGHT_DP), activity.dp(TAB_HEIGHT_DP)).apply { marginEnd = activity.dp(8) })

        val labels = listOf("Sumário", "Marcadores", "Notas")
        tabViews = labels.mapIndexed { i, label ->
            activity.text(label, 14f, colors.onSurfaceVariant, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(activity.dp(6), 0, activity.dp(6), 0)
                // com o X dividindo a linha sobra menos espaço: o texto diminui um pouco em vez de quebrar
                maxLines = 1
                setAutoSizeTextTypeUniformWithConfiguration(11, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                // grupo de botões conectados (M3 Expressive): blocos colados com cantos internos
                // pequenos; o escolhido vira uma pílula inteira
                background = android.graphics.drawable.GradientDrawable().apply { cornerRadii = tabRadii(i, labels.size, 0f) }
                setOnClickListener { pager.select(i, animate = true); highlight(i) }
                pressSquish(i)
            }.also {
                // mesma altura do círculo do X: pílulas e botão alinhados, do mesmo tamanho
                tabs.addView(it, LinearLayout.LayoutParams(0, activity.dp(TAB_HEIGHT_DP), 1f).apply { if (i < labels.lastIndex) marginEnd = activity.dp(2) })
            }
        }
        root.addView(tabs, matchWrap())

        // as três listas lado a lado: dá para trocar deslizando o dedo, como na tela inicial
        pager.addPage(page(0, Adapter(toc.size) { pos, row -> bindToc(toc[pos], row) }, "Este livro não tem sumário."))
        pager.addPage(page(1, Adapter(bookmarks.size) { pos, row -> bindBookmark(bookmarks[pos], row) },
            "Nenhum marcador ainda."))
        notesAdapter = Adapter(annotations.size) { pos, row -> bindAnnotation(annotations[pos], row) }
        loadDefinitions()
        pager.addPage(page(2, notesAdapter!!,
            "Nenhuma nota ainda."))
        pager.onPageSelected = { highlight(it) }
        root.addView(pager, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        dialog = activity.fullScreenDialog(dark, root)
        // o voltar do sistema "cancela" o diálogo; o X e os itens só o fecham (dismiss)
        dialog.setOnCancelListener { actions.backPressed() }
        pager.select(initialTab, animate = false)
        highlight(initialTab)
        dialog.show()
    }

    private var highlighted = -1

    /**
     * Cantos de uma aba do grupo conectado. Fora do grupo (esquerda da 1ª, direita da última) a
     * ponta é toda redonda; entre as abas, cantos pequenos. [selected] (0 a 1) leva todos os
     * cantos até a pílula inteira.
     */
    private fun tabRadii(index: Int, count: Int, selected: Float): FloatArray {
        val full = activity.dpf(TAB_HEIGHT_DP) / 2
        val inner = activity.dpf(8)
        fun corner(outer: Boolean) = (if (outer) full else inner).let { it + (full - it) * selected }
        val left = corner(index == 0)
        val right = corner(index == count - 1)
        // ordem: sup. esquerdo, sup. direito, inf. direito, inf. esquerdo (x e y de cada)
        return floatArrayOf(left, left, right, right, right, right, left, left)
    }

    /** Cor de fundo e do texto de uma aba, de não escolhida (0) a escolhida (1). */
    private fun tabColors(selected: Float): Pair<Int, Int> {
        val argb = android.animation.ArgbEvaluator()
        return (argb.evaluate(selected, colors.surfaceContainerHigh, colors.secondaryContainer) as Int) to
            (argb.evaluate(selected, colors.onSurfaceVariant, colors.onSecondaryContainer) as Int)
    }

    /** Peso (largura relativa) de cada aba agora; o dedo em cima de uma a alarga e aperta as vizinhas. */
    private val tabWeights = FloatArray(3) { 1f }
    private var squish: android.animation.ValueAnimator? = null

    /**
     * Grupo conectado do M3 Expressive: enquanto o dedo está em cima, a aba alarga e as vizinhas
     * cedem espaço; ao soltar, todas voltam com uma mola. Não consome o toque (o clique segue).
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun TextView.pressSquish(index: Int) = setOnTouchListener { _, e ->
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN ->
                animateWeights(FloatArray(tabWeights.size) { if (it == index) 1.1f else 0.95f }, SpringInterpolator(0.5f), 300)
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                animateWeights(FloatArray(tabWeights.size) { 1f }, SpringInterpolator(0.55f), 600)
        }
        false
    }

    private fun animateWeights(target: FloatArray, curve: android.view.animation.Interpolator, ms: Long) {
        squish?.cancel()
        val from = tabWeights.copyOf()
        squish = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            interpolator = curve
            addUpdateListener { a ->
                val f = a.animatedValue as Float
                tabViews.forEachIndexed { k, v ->
                    tabWeights[k] = (from[k] + (target[k] - from[k]) * f).coerceAtLeast(0.5f)
                    (v.layoutParams as LinearLayout.LayoutParams).weight = tabWeights[k]
                }
                (tabViews.first().parent as View).requestLayout()
            }
            start()
        }
    }

    /** Quanto cada aba está "escolhida" agora (0 a 1), para a animação partir de onde está. */
    private val tabState = FloatArray(3)

    /**
     * Troca a aba marcada: a nova arredonda todos os cantos e ganha a cor de destaque, a antiga
     * volta aos cantos do grupo, tudo animado junto.
     */
    private fun highlight(i: Int) {
        if (i == highlighted) return
        val first = highlighted < 0
        highlighted = i
        val from = tabState.copyOf()
        fun apply(k: Int, v: TextView, t: Float) {
            tabState[k] = t
            val (bg, fg) = tabColors(t)
            (v.background as android.graphics.drawable.GradientDrawable).apply { setColor(bg); cornerRadii = tabRadii(k, tabViews.size, t) }
            v.setTextColor(fg)
        }
        if (first) { tabViews.forEachIndexed { k, v -> apply(k, v, if (k == i) 1f else 0f) }; return }
        val chosen = tabViews[i]
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            // mais lenta e com a mola suave: é o que aparece ao trocar de aba arrastando a lista
            duration = 650
            interpolator = SpringInterpolator(0.55f)
            addUpdateListener { a ->
                // a mola passa de 1 e volta: cantos e cores ficam no limite, o "pulo" fica no tamanho
                val f = (a.animatedValue as Float).coerceIn(0f, 1f)
                tabViews.forEachIndexed { k, v ->
                    val target = if (k == i) 1f else 0f
                    apply(k, v, from[k] + (target - from[k]) * f)
                }
                // a aba escolhida "pula": cresce bem pouco e assenta junto com a mola
                val pop = 1f + 0.03f * kotlin.math.sin(Math.PI * a.animatedFraction).toFloat() * (1 - a.animatedFraction)
                chosen.scaleX = pop; chosen.scaleY = pop
            }
            start()
        }
    }

    /** "Tópicos 1 - 301a400" vira "Tópicos 1 - 301 a 400" (faixas de páginas coladas no título). */
    private fun tocTitle(title: String) = title.replace(PAGE_RANGE, " a ")

    /**
     * Uma aba: a lista e, quando vazia, o aviso. Os dois "esticam" ao puxar para cima e para baixo
     * (o aviso fica numa rolagem própria só para isso).
     */
    private fun page(tab: Int, adapter: Adapter, emptyText: String): View {
        val list = ListView(activity).noScrollbars().apply {
            overScrollMode = View.OVER_SCROLL_ALWAYS
            divider = null
            this.adapter = adapter
            setOnItemClickListener { _, _, pos, _ -> onItemClick(tab, pos) }
            setOnItemLongClickListener { _, _, pos, _ -> onItemLongClick(tab, pos); true }
        }
        if (tab == 0) {
            // rola até o capítulo atual
            val current = toc.indexOfLast { content.pageOf(it.at) <= currentPage }
            if (current > 2) list.setSelection(current - 2)
        }
        if (adapter.count > 0) return list
        return ScrollView(activity).noScrollbars().apply {
            overScrollMode = View.OVER_SCROLL_ALWAYS
            isFillViewport = true
            addView(activity.text(emptyText, 15f, colors.secondary).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(activity.dp(32), activity.dp(48), activity.dp(32), 0)
            })
        }
    }

    private fun onItemClick(tab: Int, pos: Int) {
        val at = when (tab) {
            0 -> toc[pos].at
            1 -> bookmarks[pos].at
            else -> annotations[pos].start
        }
        dialog.dismiss()
        actions.goTo(at)
    }

    private fun onItemLongClick(tab: Int, pos: Int) {
        when (tab) {
            1 -> { dialog.dismiss(); actions.deleteBookmark(bookmarks[pos]) }
            2 -> { dialog.dismiss(); actions.editAnnotation(annotations[pos]) }
        }
    }

    // ---------------- Linhas ----------------

    private class Row(val root: LinearLayout, val stripe: View, val title: TextView, val sub: TextView, val definition: TextView, val page: TextView)

    private fun newRow(): Row {
        val root = activity.horizontal().apply {
            setPadding(activity.dp(20), activity.dp(14), activity.dp(20), activity.dp(14))
            gravity = Gravity.CENTER_VERTICAL
        }
        val stripe = View(activity)
        root.addView(stripe, LinearLayout.LayoutParams(activity.dp(4), ViewGroup.LayoutParams.MATCH_PARENT).apply { marginEnd = activity.dp(12) })
        val texts = activity.vertical()
        val title = activity.text("", 15f, colors.text).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END }
        val sub = activity.text("", 13f, colors.secondary).apply { maxLines = 3 }
        // definição da palavra marcada (só nas notas de uma palavra), num bloco discreto
        // (inteira, sem cortar)
        val definition = activity.text("", 13f, colors.secondary).apply {
            visibility = View.GONE
            background = roundRect(colors.surfaceContainerHigh, activity.dpf(10))
            setPadding(activity.dp(10), activity.dp(8), activity.dp(10), activity.dp(8))
        }
        texts.addView(title); texts.addView(sub)
        texts.addView(definition, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(6) })
        root.addView(texts, weight())
        val page = activity.text("", 13f, colors.secondary).apply { setPadding(activity.dp(16), 0, 0, 0) }
        root.addView(page)
        return Row(root, stripe, title, sub, definition, page)
    }

    private fun bindToc(e: TocEntry, r: Row) {
        r.stripe.visibility = View.GONE
        r.root.setPadding(activity.dp(20 + 18 * e.level.coerceAtMost(4)), activity.dp(14), activity.dp(20), activity.dp(14))
        val page = content.pageOf(e.at)
        val isCurrent = page <= currentPage && toc.none { it !== e && content.pageOf(it.at) in (page + 1)..currentPage }
        r.title.text = tocTitle(e.title)
        r.title.setTextColor(if (isCurrent) colors.accent else colors.text)
        r.sub.visibility = View.GONE
        r.page.text = "${page + 1}"
    }

    private fun bindBookmark(b: Bookmark, r: Row) {
        r.stripe.visibility = View.VISIBLE
        r.stripe.background = roundRect(colors.accent, activity.dpf(2))
        val page = content.pageOf(b.at)
        r.title.text = content.sectionTitle(b.at.section)
        r.sub.visibility = View.VISIBLE
        r.sub.text = content.sectionText(b.at.section).drop(b.at.offset).take(140).replace('\n', ' ').trim()
        r.page.text = "${page + 1}"
    }

    private var notesAdapter: Adapter? = null
    /** Definição de cada nota que é uma palavra só (id da nota → texto pronto para mostrar). */
    private val definitions = HashMap<Long, CharSequence>()

    /**
     * Nota que marca uma palavra só ganha a definição dela embaixo. A busca no dicionário roda
     * em segundo plano; a lista aparece na hora e as definições entram quando chegam.
     */
    private fun loadDefinitions() {
        val words = annotations.mapNotNull { a -> Definitions.singleWord(a.quote)?.let { a.id to it } }
        // o leitor já buscou quase todas antes (ao abrir o livro): entram na hora
        words.forEach { (id, w) -> Definitions.cached(w)?.let { definitions[id] = it } }
        val missing = words.filterNot { (_, w) -> Definitions.isKnown(w) }
        if (missing.isEmpty()) return
        dev.reisarthur.papyrus.util.Bg.load({
            missing.mapNotNull { (id, word) -> Definitions.lookup(activity, word)?.let { id to it } }.toMap()
        }) { r ->
            definitions.putAll(r.getOrNull().orEmpty())
            notesAdapter?.notifyDataSetChanged()
        }
    }

    private fun bindAnnotation(a: Annotation, r: Row) {
        r.stripe.visibility = View.VISIBLE
        r.stripe.background = roundRect(HighlightColor.fromOrdinal(a.color).solid, activity.dpf(2))
        r.title.text = "“${TextUtil.cleanQuote(a.quote)}”"
        r.title.maxLines = Int.MAX_VALUE // o trecho marcado inteiro
        r.title.ellipsize = null
        r.sub.visibility = if (a.note.isBlank()) View.GONE else View.VISIBLE
        r.sub.text = a.note
        val def = definitions[a.id]
        r.definition.visibility = if (def == null) View.GONE else View.VISIBLE
        r.definition.text = def
        r.page.text = "${content.pageOf(a.start) + 1}"
    }

    private inner class Adapter(private val n: Int, private val bind: (Int, Row) -> Unit) : BaseAdapter() {
        override fun getCount() = n
        override fun getItem(position: Int) = position
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = (convertView?.tag as? Row) ?: newRow().also { it.root.tag = it }
            bind(position, row)
            return row.root
        }
    }

    private companion object {
        /** Altura das pílulas das abas e diâmetro do círculo do X. */
        const val TAB_HEIGHT_DP = 40
        val PAGE_RANGE = Regex("(?<=\\d)\\s*a\\s*(?=\\d)")
    }
}
