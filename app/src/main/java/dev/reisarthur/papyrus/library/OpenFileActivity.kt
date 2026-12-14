package dev.reisarthur.papyrus.library

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.Toast
import dev.reisarthur.papyrus.data.BookStatus
import dev.reisarthur.papyrus.data.Database
import dev.reisarthur.papyrus.data.Prefs
import dev.reisarthur.papyrus.reader.ReaderActivity
import dev.reisarthur.papyrus.ui.AppColors
import dev.reisarthur.papyrus.ui.LoadingIndicator
import dev.reisarthur.papyrus.ui.dp
import dev.reisarthur.papyrus.ui.isNightMode
import dev.reisarthur.papyrus.ui.text
import dev.reisarthur.papyrus.ui.vertical
import dev.reisarthur.papyrus.ui.systemBarIcons
import dev.reisarthur.papyrus.util.Bg

/**
 * Abre um EPUB, PDF ou TXT tocado em outro app (gerenciador de arquivos, downloads...).
 *
 * - Se o livro já está na biblioteca (mesmo nome e tamanho), abre direto, com as notas e a
 *   página onde parou.
 * - Senão, copia o arquivo para a pasta de livros (assim ele fica na biblioteca, como qualquer
 *   outro), importa e abre. A permissão para ler o arquivo de fora é temporária: por isso a cópia.
 */
class OpenFileActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data ?: return finish()
        val dark = isNightMode()
        val colors = AppColors(dark)
        window.systemBarIcons(dark)
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(colors.surface)
            addView(vertical().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(LoadingIndicator(context).apply { color = colors.primary })
                addView(text("Abrindo…", 16f, colors.onSurfaceVariant).apply { setPadding(0, dp(12), 0, 0) })
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        })
        Bg.load({ bookFor(uri) }) { result ->
            result.onSuccess { id ->
                startActivity(Intent(this, ReaderActivity::class.java).putExtra(ReaderActivity.EXTRA_BOOK_ID, id))
            }.onFailure {
                Toast.makeText(this, it.message ?: "Não foi possível abrir este arquivo", Toast.LENGTH_LONG).show()
            }
            finish()
        }
    }

    /** Id do livro na biblioteca, importando antes se for novo (rodar fora da thread principal). */
    private fun bookFor(uri: Uri): Long {
        val (name, size) = nameAndSize(uri)
        LibraryManager.formatOf(name) ?: error("Formato não suportado: $name")
        val db = Database.instance
        val known = db.allBooksIncludingMissing().firstOrNull { it.key == "$name|$size" }
        if (known != null && known.status == BookStatus.READY) return known.id

        val tree = Prefs.libraryTreeUri?.let(Uri::parse)
            ?: error("Escolha a pasta de livros no papyrus antes de abrir arquivos por fora")
        val copy = copyIntoLibrary(uri, tree, name)
        val copyName = nameAndSize(copy).first // a pasta pode ter renomeado ("livro (1).epub")
        val id = known?.id?.also { db.updateBookUri(it, copy.toString(), BookStatus.IMPORTING) }
            ?: db.insertBook("$copyName|$size", copy.toString(), copyName, LibraryManager.formatOf(copyName)!!)
        LibraryManager.importBook(applicationContext, id, copy, copyName)
        if (db.book(id)?.status != BookStatus.READY) error("Não foi possível importar $name")
        LibraryManager.scan(applicationContext) // a biblioteca aparece atualizada ao voltar
        return id
    }

    private fun nameAndSize(uri: Uri): Pair<String, Long> {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val name = c.getString(0)
                if (!name.isNullOrBlank()) return name to (if (c.isNull(1)) -1L else c.getLong(1))
            }
        }
        return (uri.lastPathSegment?.substringAfterLast('/') ?: "livro") to -1L
    }

    /** Copia o arquivo para a raiz da pasta de livros e devolve o endereço da cópia. */
    private fun copyIntoLibrary(source: Uri, tree: Uri, name: String): Uri {
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val mime = contentResolver.getType(source) ?: "application/octet-stream"
        val copy = DocumentsContract.createDocument(contentResolver, folder, mime, name)
            ?: error("Não foi possível copiar para a pasta de livros")
        contentResolver.openInputStream(source)!!.use { input ->
            contentResolver.openOutputStream(copy)!!.use { input.copyTo(it, 1 shl 16) }
        }
        return copy
    }
}
