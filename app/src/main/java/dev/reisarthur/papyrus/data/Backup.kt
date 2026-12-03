package dev.reisarthur.papyrus.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Exporta tudo que o usuário criou no app num JSON legível: livros (com progresso, notas,
 * destaques e marcadores), estantes e preferências. Os arquivos dos livros ficam de fora:
 * eles já estão na pasta do usuário e são achados pelo nome do arquivo.
 */
object Backup {

    /** 2: preferências com o tipo de cada valor (ver [Prefs.exportTyped]). */
    private const val VERSION = 2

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
            .put("settings", Prefs.exportTyped())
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

    /** Resultado de uma importação, para o aviso na tela. */
    data class ImportResult(val books: Int, val missing: Int, val notes: Int, val bookmarks: Int)

    /**
     * Junta um backup aos dados deste aparelho (não apaga nada). Os livros são achados pelo nome
     * do arquivo; os que não estão na pasta daqui são pulados. Para cada livro achado:
     * - progresso: o do backup só vale se ele foi lido mais recentemente;
     * - notas, destaques e marcadores: entram os que ainda não existem (mesma posição);
     * - estantes: cria as que faltam (pelo nome) e põe o livro nelas;
     * - autor editado volta; e as preferências do livro (ex.: o tema) passam para o id daqui.
     */
    fun import(db: Database, json: JSONObject): ImportResult {
        require(json.optString("app") == "papyrus") { "Arquivo não é um backup do papyrus" }
        val byFile = db.books().associateBy { it.fileName }
        val shelfIds = db.shelves().associate { it.name to it.id }.toMutableMap()
        fun shelfId(name: String) = shelfIds.getOrPut(name) { db.createShelf(name) }
        json.optJSONArray("shelves")?.let { a -> for (i in 0 until a.length()) shelfId(a.getString(i)) }

        val idMap = HashMap<Long, Long>() // id no backup → id aqui
        var found = 0; var missing = 0; var notes = 0; var marks = 0
        val books = json.optJSONArray("books") ?: JSONArray()
        for (i in 0 until books.length()) {
            val b = books.getJSONObject(i)
            val book = byFile[b.optString("fileName")]
            if (book == null) { missing++; continue }
            found++
            idMap[b.optLong("id")] = book.id

            val lastOpened = b.optLong("lastOpened")
            if (lastOpened > book.lastOpened) {
                db.saveProgress(book.id, locator(b.getJSONObject("position")), b.optDouble("progress").toFloat(), lastOpened)
            }
            b.optString("author").takeIf { it.isNotBlank() && it != book.author }?.let { db.setAuthor(book.id, it) }

            val have = db.annotations(book.id).map { it.start to it.end }.toSet()
            b.optJSONArray("annotations")?.let { a ->
                for (k in 0 until a.length()) {
                    val n = a.getJSONObject(k)
                    val start = locator(n.getJSONObject("start"))
                    val end = locator(n.getJSONObject("end"))
                    if ((start to end) in have) continue
                    db.insertAnnotation(Annotation(0, book.id, start, end,
                        android.graphics.Color.parseColor(n.optString("color", "#FFF6D365")),
                        n.optString("note"), n.optString("quote"), n.optLong("createdAt", System.currentTimeMillis())))
                    notes++
                }
            }
            val haveMarks = db.bookmarks(book.id).map { it.at }.toSet()
            b.optJSONArray("bookmarks")?.let { a ->
                for (k in 0 until a.length()) {
                    val m = a.getJSONObject(k)
                    val at = locator(m.getJSONObject("at"))
                    if (at in haveMarks) continue
                    db.insertBookmark(book.id, at, m.optString("label"))
                    marks++
                }
            }
            // "shelves" (v2) ou "shelf" (v1, uma só)
            val names = b.optJSONArray("shelves")?.let { a -> (0 until a.length()).map(a::getString) }
                ?: listOfNotNull(b.optString("shelf").takeIf { it.isNotBlank() && it != "null" })
            names.forEach { db.addToShelf(book.id, shelfId(it)) }
        }

        json.optJSONObject("settings")?.let { settings ->
            Prefs.importTyped(settings) { key ->
                // chave de um livro ("theme_12"): passa para o id daqui, ou some se o livro não veio
                val m = PER_BOOK.matchEntire(key) ?: return@importTyped key
                idMap[m.groupValues[2].toLong()]?.let { "${m.groupValues[1]}_$it" }
            }
        }
        return ImportResult(found, missing, notes, marks)
    }

    private val PER_BOOK = Regex("(\\w+)_(\\d+)")

    private fun locator(o: JSONObject) = Locator(o.optInt("section"), o.optInt("offset"))

    private fun locator(l: Locator) = JSONObject().put("section", l.section).put("offset", l.offset)
}
