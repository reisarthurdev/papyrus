package dev.reisarthur.papyrus.epub

import dev.reisarthur.papyrus.data.Locator
import dev.reisarthur.papyrus.data.TocEntry
import dev.reisarthur.papyrus.library.ImportResult
import dev.reisarthur.papyrus.library.TocIO
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Importa um .txt para o mesmo formato dos EPUBs (capítulos em blocos já formatados), então ele
 * é lido com a mesma tipografia, seleção, notas e busca.
 *
 * O texto vira um HTML simples e passa pelo mesmo [EpubFormatter] dos EPUBs: assim ganha de graça
 * a limpeza automática (linhas quebradas no meio da frase são unidas, travessão de diálogo,
 * aspas curvas, "* * *" vira separador de cena).
 */
class TxtImporter(private val txtFile: File, private val outDir: File, private val displayName: String) {

    fun import(onProgress: (Int, Int) -> Unit): ImportResult {
        val text = decode(txtFile.readBytes())
        val paragraphs = paragraphs(text)
        if (paragraphs.isEmpty()) error("Arquivo de texto vazio")

        // capítulos: começam em cada título detectado; sem títulos, blocos de tamanho fixo
        // (um capítulo enorme deixaria a paginação e a busca lentas)
        val parts = ArrayList<Part>()
        for (p in paragraphs) {
            val current = parts.lastOrNull()
            when {
                isHeading(p) -> parts += Part(p, arrayListOf())
                current == null || current.body.size >= MAX_PARAGRAPHS -> parts += Part(null, arrayListOf(p))
                else -> current.body += p
            }
        }

        val toc = ArrayList<TocEntry>()
        var saved = 0
        parts.forEachIndexed { i, part ->
            onProgress(i, parts.size)
            val html = buildString {
                append("<html><body>")
                part.heading?.let { append("<h2>").append(escape(it)).append("</h2>") }
                part.body.forEach { append("<p>").append(escape(it)).append("</p>") }
                append("</body></html>")
            }
            val chapter = EpubFormatter(CssHints()) { null }.format(html, part.heading ?: "Parte ${saved + 1}")
            if (chapter.blocks.isEmpty()) return@forEachIndexed
            part.heading?.let { toc += TocEntry(it.take(80), 0, Locator(saved, 0)) }
            chapter.save(File(outDir, "ch_$saved.json"))
            saved++
        }
        if (saved == 0) error("Nenhum texto no arquivo")
        TocIO.save(File(outDir, "toc.json"), toc)
        File(outDir, EpubFormatter.FORMAT_MARKER).writeText("ok")
        // sem capa: a biblioteca gera uma com o título
        return ImportResult(displayName.substringBeforeLast('.'), "", saved)
    }

    private class Part(val heading: String?, val body: ArrayList<String>)

    /**
     * Parágrafos do texto. Se houver linhas em branco separando blocos, cada bloco é um parágrafo
     * (as quebras de linha dentro dele são só a largura do arquivo); senão, cada linha é um.
     */
    private fun paragraphs(text: String): List<String> {
        val lines = text.split('\n').map { it.trimEnd() }
        val blankSeparated = lines.count { it.isBlank() } >= lines.size / 20 + 1
        val out = ArrayList<String>()
        if (blankSeparated) {
            val sb = StringBuilder()
            for (line in lines) {
                if (line.isBlank()) {
                    if (sb.isNotEmpty()) { out += sb.toString(); sb.setLength(0) }
                } else {
                    // título sozinho na linha, colado ao parágrafo seguinte, continua separado
                    if (sb.isNotEmpty() && isHeading(sb.toString())) { out += sb.toString(); sb.setLength(0) }
                    if (sb.isNotEmpty()) sb.append(' ')
                    sb.append(line.trim())
                }
            }
            if (sb.isNotEmpty()) out += sb.toString()
        } else {
            lines.filter { it.isNotBlank() }.forEach { out += it.trim() }
        }
        return out
    }

    /** Linha curta que parece título: "Capítulo 3", "PARTE II", "Prólogo" ou toda em maiúsculas. */
    private fun isHeading(p: String): Boolean {
        if (p.length > 70 || p.endsWith('.') && !p.endsWith("..")) return false
        if (HEADING_WORDS.containsMatchIn(p)) return true
        val letters = p.filter { it.isLetter() }
        return letters.length >= 3 && letters == letters.uppercase() && p.split(' ').size <= 8
    }

    /** UTF-8 se for válido; senão Windows-1252 (o padrão de .txt salvos no Windows em português). */
    private fun decode(bytes: ByteArray): String {
        var start = 0
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) start = 3
        val buf = ByteBuffer.wrap(bytes, start, bytes.size - start)
        val text = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(buf).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, start, bytes.size - start, Charset.forName("windows-1252"))
        }
        return text.replace("\r\n", "\n").replace('\r', '\n')
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private companion object {
        const val MAX_PARAGRAPHS = 150
        val HEADING_WORDS = Regex(
            "^(cap[ií]tulo|parte|livro|chapter|part|pr[oó]logo|ep[ií]logo|introdu[cç][aã]o|pref[aá]cio)\\b",
            RegexOption.IGNORE_CASE,
        )
    }
}
