package dev.reisarthur.papyrus.pdf

import dev.reisarthur.papyrus.data.Database
import dev.reisarthur.papyrus.data.Locator
import dev.reisarthur.papyrus.util.TextUtil
import java.io.File

/**
 * Mantém marcações, notas e marcadores no lugar quando o texto de um PDF é extraído de novo.
 *
 * Eles guardam a posição como "página + índice do caractere". Se a nova extração tira ou põe
 * espaços (ex.: a correção dos espaços falsos em letras espaçadas), os índices andam: sem isto, a
 * marcação ficaria alguns caracteres deslocada. Antes de reimportar, [capture] guarda o texto
 * antigo das páginas que têm algo marcado; depois, [apply] converte cada índice antigo no novo e
 * refaz o trecho citado da nota com o texto novo.
 */
class PdfAnchors private constructor(private val bookId: Long, private val oldPages: Map<Int, String>) {

    fun apply(dir: File) {
        val store = PdfTextStore(dir)
        if (!store.exists) return
        val db = Database.instance
        val newPages = oldPages.keys.associateWith { store.page(it).text }
        val maps = oldPages.mapValues { (page, old) -> offsetMap(old, newPages.getValue(page)) }
        fun fix(l: Locator) = maps[l.section]?.let { Locator(l.section, it[l.offset.coerceIn(0, it.lastIndex)]) } ?: l
        for (a in db.annotations(bookId)) {
            val start = fix(a.start)
            val end = fix(a.end)
            val quote = (start.section..end.section).joinToString(" ") { page ->
                val t = newPages[page] ?: store.page(page).text
                val from = if (page == start.section) start.offset else 0
                val to = if (page == end.section) end.offset else t.length
                t.substring(from.coerceIn(0, t.length), to.coerceIn(0, t.length))
            }
            db.updateAnnotation(a.copy(start = start, end = end, quote = TextUtil.cleanQuote(quote).ifEmpty { a.quote }))
        }
        for (b in db.bookmarks(bookId)) db.moveBookmark(b.id, fix(b.at))
    }

    companion object {
        /** Guarda o texto atual das páginas com marcações (null se não houver nada a preservar). */
        fun capture(dir: File, bookId: Long): PdfAnchors? {
            val store = PdfTextStore(dir)
            if (!store.exists) return null
            val db = Database.instance
            val pages = db.annotations(bookId).flatMap { (it.start.section..it.end.section).toList() } +
                db.bookmarks(bookId).map { it.at.section }
            if (pages.isEmpty()) return null
            return PdfAnchors(bookId, pages.toSet().associateWith { store.page(it).text })
        }

        /**
         * Índice antigo → índice novo. Os dois textos são iguais a menos de espaços: anda pelos dois
         * juntos e pula o espaço que só existe num deles.
         */
        internal fun offsetMap(old: String, new: String): IntArray {
            val map = IntArray(old.length + 1)
            var j = 0
            for (i in old.indices) {
                // espaço que só existe no texto novo: pula
                while (j < new.length && new[j] != old[i] && new[j].isWhitespace() && !old[i].isWhitespace()) j++
                map[i] = j
                if (j < new.length && new[j] == old[i]) j++
                else if (!old[i].isWhitespace()) j++ // caractere diferente (raro): anda junto
                // espaço que só existia no texto antigo: fica no mesmo índice novo
            }
            map[old.length] = minOf(j, new.length)
            return map
        }
    }
}
