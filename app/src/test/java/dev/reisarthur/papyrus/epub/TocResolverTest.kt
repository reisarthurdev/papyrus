package dev.reisarthur.papyrus.epub

import dev.reisarthur.papyrus.data.Locator
import dev.reisarthur.papyrus.data.TocEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Sumário que aponta só para o arquivo, com o título escrito em várias linhas no texto. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TocResolverTest {

    @Test
    fun tituloEmVariasLinhasAchaOCapituloEnaoOSumarioImpresso() {
        val html = "<html><body>" +
            "<p>Sumário</p><p>Capítulo 1 - O homem que perguntava (Sócrates)</p><p>Capítulo 2 - O Jardim (Epicuro)</p>" +
            "<p>Capítulo 3 - Não sabemos nada (Pirro)</p>" +
            "<p>CAPÍTULO 1</p><p>O homem que perguntava</p><p>SÓCRATES</p><p>Texto do primeiro capítulo.</p>" +
            "<p>CAPÍTULO 2</p><p>O Jardim</p><p>EPICURO</p><p>Texto do segundo capítulo.</p>" +
            "<p>CAPÍTULO 3</p><p>Não sabemos nada</p><p>PIRRO</p><p>Texto do terceiro.</p></body></html>"
        val chapter = EpubFormatter(CssHints()) { null }.format(html, "livro")
        val text = chapter.assemble().first
        // o sumário do arquivo só aponta para o começo dele (sem âncora)
        val toc = listOf(
            "Capítulo 1 - O homem que perguntava (Sócrates)", "Capítulo 2 - O Jardim (Epicuro)", "Capítulo 3 - Não sabemos nada (Pirro)",
        ).map { TocEntry(it, 0, Locator(0, 0)) }
        val resolved = TocResolver(listOf(chapter)).resolve(toc)
        listOf("CAPÍTULO 1", "CAPÍTULO 2", "CAPÍTULO 3").forEachIndexed { i, heading ->
            assertEquals(heading, text.indexOf(heading), resolved[i].at.offset)
        }
        assertTrue(resolved.all { it.at.offset > text.indexOf("Pirro)") })
    }
}
