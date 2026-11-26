package dev.reisarthur.papyrus.epub

import dev.reisarthur.papyrus.library.TocIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** TXT vira capítulos no formato do EPUB: títulos detectados, linhas quebradas unidas, acentos certos. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TxtImporterTest {

    @Test
    fun importaTxtWindows1252ComCapitulos() {
        val txt = """
            CAPÍTULO 1

            Era uma vez um leitor que gostava
            de livros em texto puro, quebrados
            no meio da frase.

            - Olá, disse ele.

            Capítulo 2
            A segunda parte começa aqui e termina aqui.
        """.trimIndent()
        val file = File.createTempFile("livro", ".txt").apply { writeBytes(txt.toByteArray(charset("windows-1252"))) }
        val out = File.createTempFile("out", "").apply { delete(); mkdirs() }
        val r = TxtImporter(file, out, "Meu livro.txt").import { _, _ -> }

        assertEquals("Meu livro", r.title)
        assertEquals(2, r.sections)
        val toc = TocIO.load(File(out, "toc.json"))
        assertEquals(listOf("CAPÍTULO 1", "Capítulo 2"), toc.map { it.title })

        val (text, _) = Chapter.load(File(out, "ch_0.json")).assemble()
        println(text)
        // as três linhas do parágrafo viram um só, e o diálogo ganha travessão
        assertTrue(text.contains("Era uma vez um leitor que gostava de livros em texto puro, quebrados no meio da frase."))
        assertTrue(text.contains("— Olá, disse ele."))
        assertTrue(Chapter.load(File(out, "ch_1.json")).assemble().first.contains("segunda parte começa"))
    }
}
