package dev.reisarthur.papyrus.epub

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Fichas técnicas de EPUB ("Composição | Fulano") não podem virar um parágrafo por pedaço. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FormatterParagraphTest {

    private fun paragraphs(html: String, css: String = ""): List<String> {
        val hints = CssHints().apply { addStylesheet(css) }
        return EpubFormatter(hints) { null }.format("<html><body>$html</body></html>", "t").blocks
            .filterIsInstance<Block.Para>().map { it.text }
    }

    @Test
    fun barraSozinhaJuntaOsVizinhos() {
        val p = paragraphs("<p class='r'><i>Composição</i></p><p>|</p><p>Johannes C. Bergmann</p><p>Texto normal.</p>")
        assertEquals(listOf("Composição | Johannes C. Bergmann", "Texto normal."), p)
    }

    @Test
    fun blocoInlineDoCssFicaNaMesmaLinha() {
        val p = paragraphs(
            "<div><p class='rot'>Imagem da capa</p><p class='rot'>Rolo de papel</p></div><p>Depois.</p>",
            ".rot { display: inline; }",
        )
        assertEquals(listOf("Imagem da capa Rolo de papel", "Depois."), p)
    }

    @Test
    fun paragrafosNormaisContinuamSeparados() {
        assertEquals(listOf("Um.", "Dois."), paragraphs("<p>Um.</p><p>Dois.</p>"))
    }
}
