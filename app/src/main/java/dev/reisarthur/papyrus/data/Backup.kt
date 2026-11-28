package dev.reisarthur.papyrus.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Exporta tudo que o usuário criou no app num JSON legível: livros (com progresso, notas,
 * destaques e marcadores), estantes e preferências. Os arquivos dos livros ficam de fora:
 * eles já estão na pasta do usuário e são achados pelo nome do arquivo.
 */
object Backup {

    private const val VERSION = 1

    fun export(db: Database): JSONObject {
        val shelves = db.shelves()
        val shelfName = shelves.associate { it.id to it.name }
        val shelvesOf = db.shelvesOfBooks()
        return JSONObject()
            .put("app", "papyrus")
            .put("version", VERSION)
            .put("exportedAt", System.currentTimeMillis())
            .put("shelves", JSONArray(shelves.map { it.name }))
            .put("books", JSONArray(db.books().map { book -> bookJson(db, book, shelvesOf[book.id].orEmpty().mapNotNull(shelfName::get)) }))
            // "tree" (a pasta) é uma permissão do aparelho: não vale em outro celular
            .put("settings", JSONObject(Prefs.exportable()))
    }

    private fun bookJson(db: Database, book: Book, shelves: List<String>) = JSONObject()
        .put("id", book.id) // as preferências por livro (ex.: "theme_12") usam esse id
        .put("fileName", book.fileName)
        .put("title", book.title)
        .put("author", book.author)
        .put("format", book.format.name)
        .put("shelves", JSONArray(shelves))
        .put("progress", book.progress.toDouble())
        .put("position", locator(book.lastLocator))
        .put("lastOpened", book.lastOpened)
        .put("addedAt", book.addedAt)
        .put("annotations", JSONArray(db.annotations(book.id).map { a ->
            JSONObject()
                .put("start", locator(a.start))
                .put("end", locator(a.end))
                .put("color", String.format("#%08X", a.color))
                .put("quote", a.quote)
                .put("note", a.note)
                .put("createdAt", a.createdAt)
        }))
        .put("bookmarks", JSONArray(db.bookmarks(book.id).map { b ->
            JSONObject()
                .put("at", locator(b.at))
                .put("label", b.label)
                .put("createdAt", b.createdAt)
        }))

    private fun locator(l: Locator) = JSONObject().put("section", l.section).put("offset", l.offset)
}
