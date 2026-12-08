package dev.reisarthur.papyrus.reader

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import dev.reisarthur.papyrus.data.Annotation
import dev.reisarthur.papyrus.data.Bookmark
import dev.reisarthur.papyrus.data.Locator
import dev.reisarthur.papyrus.data.TocEntry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/**
 * Painel Sumário/Marcadores/Notas: as abas ficam do tamanho do texto (a pílula não pode crescer
 * até o fim da tela) e a lista aparece embaixo delas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class ContentsPanelTest {

    /** Livro de mentira: só o necessário para o painel numerar as páginas. */
    private object FakeBook : BookContent {
        override val sectionCount = 1
        override val pageCount = 500
        override val hasText = true
        override fun layout(settings: LayoutSettings, onProgress: (Int, Int) -> Unit) = Unit
        override fun pageOf(loc: Locator) = loc.offset
        override fun pageStart(page: Int) = Locator(0, page)
        override fun pageEnd(page: Int) = Locator(0, page + 1)
        override fun sectionText(section: Int) = ""
        override fun sectionTitle(section: Int) = ""
        override fun drawPage(page: Int, canvas: Canvas, marks: List<Mark>) = Unit
        override fun charAt(page: Int, x: Float, y: Float): Locator? = null
        override fun rects(page: Int, start: Locator, end: Locator) = emptyList<RectF>()
        override fun close() = Unit
    }

    @Test
    fun abasDoTamanhoDoTextoEListaVisivel() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val toc = (0 until 5).map { TocEntry("Tópicos de Física 1 - ${it * 100 + 1}a${it * 100 + 100}", 0, Locator(0, it * 100)) }
        val note = Annotation(1, 1, Locator(0, 13), Locator(0, 14), 0xFFF6D365.toInt(), "uma nota", "Zeros à esquerda", 0)
        val word = Annotation(2, 1, Locator(0, 20), Locator(0, 21), 0xFFF6D365.toInt(), "", "casa,", 0)
        ContentsPanel(activity, true, FakeBook, toc, emptyList<Bookmark>(), listOf(note, word), 0, object : ContentsPanel.Actions {
            override fun goTo(at: Locator) = Unit
            override fun deleteBookmark(b: Bookmark) = Unit
            override fun editAnnotation(a: Annotation) = Unit
        }).show()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val root = ShadowDialog.getLatestDialog().window!!.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(1233, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2673, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1233, 2673)

        val tab = texts(root).first { it.text == "Sumário" }
        assertTrue("aba alta demais: ${tab.height}", tab.height < 200)
        val entry = texts(root).first { it.text.toString().startsWith("Tópicos de Física 1 - 101 a 200") }
        assertTrue("o sumário devia aparecer", entry.isShown)

        // trocar de aba (com a animação da pílula) não pode mudar o tamanho das abas
        texts(root).first { it.text.startsWith("Notas") }.performClick()
        Thread.sleep(300)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        root.measure(View.MeasureSpec.makeMeasureSpec(1233, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2673, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1233, 2673)
        assertTrue(texts(root).first { it.text == "Sumário" }.height < 200)

        // nota de uma palavra só: a definição do dicionário aparece embaixo (chega em segundo plano)
        var def: TextView? = null
        for (k in 0 until 150) {
            Thread.sleep(100)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            root.measure(View.MeasureSpec.makeMeasureSpec(1233, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2673, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 1233, 2673)
            def = texts(root).firstOrNull { it.text.startsWith("casa —", ignoreCase = true) }
            if (def != null) break
        }
        val direct = dev.reisarthur.papyrus.dict.Dictionary(activity).lookup("casa")
        assertTrue("definição não apareceu (dicionário: ${direct.entries.size} entradas; textos: ${texts(root).map { it.text.toString().take(30) }})",
            def != null && def.isShown)
        // a nota de várias palavras não ganha definição
        assertTrue(texts(root).none { it.text.startsWith("Zeros —") })

        System.getenv("PAPYRUS_DEBUG_DIR")?.let { d ->
            val bmp = Bitmap.createBitmap(1233, 2673, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bmp))
            File(d).mkdirs()
            File(d, "painel.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun editorDeNotaMostraADefinicao() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        ReaderDialogs.showNoteEditor(activity, true, "casa", "", 0, onSave = { _, _ -> }, onDelete = null)
        val root = ShadowDialog.getLatestDialog().window!!.decorView
        var def: TextView? = null
        for (k in 0 until 150) {
            Thread.sleep(100)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            def = texts(root).firstOrNull { it.text.startsWith("casa —", ignoreCase = true) }
            if (def != null) break
        }
        assertTrue("definição não apareceu no editor", def != null)
    }

    @Test
    fun definicaoJaBuscadaApareceNaHora() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        // o leitor "aquece" as definições ao abrir o livro
        dev.reisarthur.papyrus.dict.Definitions.warm(activity, listOf("abade"))
        for (k in 0 until 150) {
            if (dev.reisarthur.papyrus.dict.Definitions.isKnown("abade")) break
            Thread.sleep(100); shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        val word = Annotation(3, 1, Locator(0, 5), Locator(0, 6), 0xFFF6D365.toInt(), "", "abade", 0)
        ContentsPanel(activity, true, FakeBook, emptyList(), emptyList<Bookmark>(), listOf(word), 0, object : ContentsPanel.Actions {
            override fun goTo(at: Locator) = Unit
            override fun deleteBookmark(b: Bookmark) = Unit
            override fun editAnnotation(a: Annotation) = Unit
        }).show(initialTab = 2)
        shadowOf(android.os.Looper.getMainLooper()).idle() // sem esperar a busca: já tem de estar lá
        val root = ShadowDialog.getLatestDialog().window!!.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(1233, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2673, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1233, 2673)
        assertTrue("definição não estava pronta", texts(root).any { it.text.startsWith("abade —", ignoreCase = true) })
    }

    private fun texts(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }
}
