package dev.reisarthur.papyrus.pdf

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import dev.reisarthur.papyrus.util.TextUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * Letras espaçadas (caixas de destaque de livros didáticos) não podem virar "cons ti tuem":
 * o texto extraído precisa ter os espaços só entre as palavras.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfSpacingTest {

    @Test
    fun letrasEspacadasNaoGanhamEspacosFalsos() {
        PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication())
        val pdf = File.createTempFile("espacado", ".pdf")
        PDDocument().use { doc ->
            val page = PDPage()
            doc.addPage(page)
            PDPageContentStream(doc, page).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 12f)
                cs.newLineAtOffset(72f, 700f)
                // linha 1: letras espaçadas (Tc) e "pedaços" da palavra afastados um pouco (TJ),
                // como fazem os programas de diagramação ao justificar texto espaçado
                cs.setCharacterSpacing(1.2f)
                cs.showTextWithPositioning(arrayOf<Any>("Zeros não cons", -80f, "ti", -80f, "tuem alga", -80f, "rismos."))
                cs.setCharacterSpacing(0f)
                // linha 2: palavras separadas só por posição (sem o caractere de espaço)
                cs.newLineAtOffset(0f, -20f)
                cs.showTextWithPositioning(arrayOf<Any>("algarismos", -300f, "significativos."))
                // linha 3: letras sem espaçamento, mas a palavra em pedaços afastados ~0,2 "em"
                // (justificação) e as palavras de verdade a ~0,55 "em": os pedaços se juntam
                cs.newLineAtOffset(0f, -20f)
                cs.showTextWithPositioning(arrayOf<Any>("pre", -200f, "ce", -200f, "dem", -550f, "o", -550f, "quatro."))
                // linha 4: "espaço" escrito no PDF nos pontos de hifenização, mas sem largura (o
                // ajuste +278 desfaz o avanço do espaço): não é espaço de verdade
                cs.newLineAtOffset(0f, -20f)
                cs.showTextWithPositioning(arrayOf<Any>("ex", " ", 278f, "em", " ", 278f, "plo final."))
                cs.endText()
            }
            doc.save(pdf)
        }
        val out = File.createTempFile("papyrus", "").apply { delete(); mkdirs() }
        PdfImporter(pdf, out, "espacado.pdf").extractText(1, 1) { _, _ -> }
        val text = PdfTextStore(out).page(0).text
        println("texto: " + text.replace('\n', '|'))
        assertTrue(text, text.contains("constituem algarismos."))
        assertTrue(text, text.contains("algarismos significativos."))
        assertTrue(text, text.contains("precedem o quatro."))
        assertTrue(text, text.contains("exemplo final."))
    }

    @Test
    fun indicesAntigosVaoParaOTextoNovo() {
        val old = "não cons ti tuem alga rismos."
        val new = "não constituem algarismos."
        val map = PdfAnchors.offsetMap(old, new)
        // início de "cons" e fim de "rismos."
        assertEquals(new.indexOf("constituem"), map[old.indexOf("cons")])
        assertEquals(new.length, map[old.length])
        // "tuem" continua apontando para o "t" certo
        assertEquals(new.indexOf("tuem"), map[old.indexOf("tuem")])
    }

    @Test
    fun trechoDaNotaFicaLimpo() {
        assertEquals("a medida do comprimento", TextUtil.cleanQuote("a medi-\nda do\ncomprimento  "))
        assertEquals("guarda-Chuva", TextUtil.cleanQuote("guarda-\nChuva"))
    }
}
