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
    fun prosaCortadaNoMeioDaFraseJunta() {
        val p = paragraphs(
            "<p>O nome vem de stoa, onde esses filósofos costumavam encontrar-se. Um dos primeiros deles foi</p>" +
                "<p>Zenão de Cítio (334-262 a.C.). Os primeiros estoicos gregos.</p>" +
                "<p>Capítulo dois</p><p>Texto novo.</p>",
        )
        assertEquals(listOf(
            "O nome vem de stoa, onde esses filósofos costumavam encontrar-se. Um dos primeiros deles foi Zenão de Cítio (334-262 a.C.). Os primeiros estoicos gregos.",
            "Capítulo dois", "Texto novo.",
        ), p)
    }

    @Test
    fun dataCortadaEDoisPontosJuntam() {
        val p = paragraphs(
            "<p>Antes. E isso parece bem diferente de dizer que Deus existe. Anselmo (c. 1033-</p>" +
                "<p>1109), padre italiano, tinha uma visão bastante diferente:</p>" +
                "<p>com seu argumento ontológico, ele afirma ter mostrado algo.</p>" +
                "<p>Resumiu tudo no seguinte epitáfio:</p><p>“Eu não era; fui.”</p>",
        )
        assertEquals(listOf(
            "Antes. E isso parece bem diferente de dizer que Deus existe. Anselmo (c. 1033-1109), padre italiano, " +
                "tinha uma visão bastante diferente: com seu argumento ontológico, ele afirma ter mostrado algo.",
            "Resumiu tudo no seguinte epitáfio:", "“Eu não era; fui.”",
        ), p)
    }

    @Test
    fun capituloNoMeioDoArquivoAbrePaginaNova() {
        val blocks = EpubFormatter(CssHints()) { null }.format(
            "<html><body><p>Fim do capítulo anterior, que termina sem ponto</p><p>CAPÍTULO 8</p>" +
                "<p>A ilha perfeita</p><p>Capítulo 1 - Sumário</p><p>Capítulo 2 - Sumário</p></body></html>", "t",
        ).blocks.filterIsInstance<Block.Para>()
        val breaks = blocks.filter { it.flags and Block.PAGE_BREAK != 0 }.map { it.text }
        // o título não gruda no texto anterior, e um sumário escrito no texto não quebra página
        assertEquals(listOf("CAPÍTULO 8"), breaks)
    }

    @Test
    fun paragrafosNormaisContinuamSeparados() {
        assertEquals(listOf("Um.", "Dois."), paragraphs("<p>Um.</p><p>Dois.</p>"))
    }

    @Test
    fun linhaDeTabelaViraUmParagrafo() {
        val p = paragraphs(
            "<table><tr><td><p class='right'><em>Revisão</em></p></td><td>&#160;</td><td><p>Carlos Soares</p></td></tr>" +
                "<tr><td><p><em>Composição</em></p></td><td><p>Johannes</p></td></tr></table><p>Depois.</p>",
        )
        assertEquals(listOf("Revisão | Carlos Soares", "Composição | Johannes", "Depois."), p)
    }

    @Test
    fun sumarioNaoPulaParaTituloParecido() {
        val credits = Chapter("c", listOf(Block.Para(listOf(Run("Título original: The Book of Tea", 0)), Block.Kind.BODY)))
        val photos = Chapter("f", listOf(Block.Para(listOf(Run("Créditos fotográficos", 0)), Block.Kind.H1)))
        val toc = listOf(
            dev.reisarthur.papyrus.data.TocEntry("Créditos", 0, dev.reisarthur.papyrus.data.Locator(0, 0)),
            dev.reisarthur.papyrus.data.TocEntry("Créditos fotográficos", 0, dev.reisarthur.papyrus.data.Locator(1, 0)),
        )
        val resolved = TocResolver(listOf(credits, photos)).resolve(toc)
        assertEquals(0, resolved[0].at.section)
        assertEquals(1, resolved[1].at.section)
    }
}
