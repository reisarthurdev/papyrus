package dev.reisarthur.papyrus.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** EPUB dividido em arquivos no meio de uma frase (conversores fazem isso): vira um capítulo só. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SplitFileTest {

    @Test
    fun arquivoQueContinuaAFraseJuntaAoAnterior() {
        val files = linkedMapOf(
            "a.xhtml" to "<p>Ele chegou a afirmar que Deus era físico, embora algumas pessoas interpretassem isso como</p>",
            "b.xhtml" to "<p id=\"x\">uma tentativa disfarçada de declarar que era ateu.</p><p>Os críticos discordam.</p>",
            "c.xhtml" to "<p>CAPÍTULO 2</p><p>Outro assunto.</p>",
        )
        val epub = File.createTempFile("dividido", ".epub")
        ZipOutputStream(epub.outputStream()).use { zip ->
            fun put(name: String, text: String) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
            put("mimetype", "application/epub+zip")
            put("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            put("content.opf", """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="2.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>T</dc:title></metadata><manifest>""" +
                files.keys.joinToString("") { """<item id="$it" href="$it" media-type="application/xhtml+xml"/>""" } +
                "</manifest><spine>" + files.keys.joinToString("") { """<itemref idref="$it"/>""" } + "</spine></package>")
            files.forEach { (name, body) -> put(name, "<html><body>$body</body></html>") }
        }
        val dir = File.createTempFile("livro", "").apply { delete(); mkdirs() }
        val result = EpubImporter(epub, dir, "dividido.epub").import { _, _ -> }
        assertEquals("a e b viram um capítulo; c continua separado", 2, result.sections)
        val first = Chapter.load(File(dir, "ch_0.json")).assemble().first
        assertTrue(first, first.contains("interpretassem isso como uma tentativa disfarçada de declarar que era ateu."))
        assertTrue(first.contains("Os críticos discordam."))
        assertTrue(Chapter.load(File(dir, "ch_1.json")).assemble().first.startsWith("CAPÍTULO 2"))
    }
}
