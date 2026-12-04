package dev.reisarthur.papyrus.library

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import dev.reisarthur.papyrus.R
import dev.reisarthur.papyrus.data.Book
import dev.reisarthur.papyrus.data.BookFiles
import dev.reisarthur.papyrus.data.BookFormat
import dev.reisarthur.papyrus.data.BookStatus
import dev.reisarthur.papyrus.pdf.PdfImporter
import dev.reisarthur.papyrus.ui.Fonts
import dev.reisarthur.papyrus.ui.roundRect
import dev.reisarthur.papyrus.util.Bg

/**
 * Capas dos livros para todas as abas da tela inicial, com um cache único em memória
 * (a mesma capa aparece em "Continuar lendo", na lista e nas estantes sem ser lida de novo).
 */
class Covers(private val activity: Activity) {

    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** ImageView de capa com cantos arredondados de [radius] px e fundo enquanto carrega. */
    fun newView(radius: Float, placeholder: Int): ImageView = RoundedCover(activity, radius).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = roundRect(placeholder, radius)
        // o contorno arredondado continua servindo para a sombra (elevation)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
    }

    /**
     * Capa com cantos arredondados desenhados pela própria view (um retângulo arredondado
     * "pintado" com a imagem). Antes o arredondamento vinha do clipToOutline, que só existe no
     * desenho por GPU: numa "foto" da linha (a animação de reordenar) os cantos saíam quadrados.
     */
    private class RoundedCover(context: android.content.Context, private val radius: Float) : ImageView(context) {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
        private var shaderOf: Bitmap? = null

        override fun onDraw(canvas: android.graphics.Canvas) {
            val bmp = (drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return super.onDraw(canvas)
            if (shaderOf !== bmp) {
                paint.shader = android.graphics.BitmapShader(bmp, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
                shaderOf = bmp
            }
            // imageMatrix já tem o "center crop" calculado pela ImageView
            paint.shader.setLocalMatrix(imageMatrix)
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
        }
    }

    /** Mostra a capa de [book] em [view] (do cache, ou carregada em segundo plano). */
    fun bind(view: ImageView, book: Book) {
        // a capa muda quando a importação termina (sai a provisória, entra a do livro): a chave inclui o estado
        val key = "${book.id}:${book.status}"
        val cached = cache.get(key)
        if (cached != null) {
            view.setImageBitmap(cached)
        } else {
            // só limpa se a view mostrava outro livro; senão a capa atual fica até a nova chegar (sem piscar)
            if (view.getTag(R.id.cover_book) != book.id) view.setImageDrawable(null)
            Bg.load({ load(book) }) { r ->
                val bmp = r.getOrNull() ?: return@load
                cache.put(key, bmp)
                if (view.tag == key) view.setImageBitmap(bmp)
            }
        }
        view.tag = key
        view.setTag(R.id.cover_book, book.id)
    }

    private fun load(book: Book): Bitmap {
        val file = BookFiles.cover(activity.filesDir, book.id)
        // PDF pronto sem capa (ex.: perdida numa versão antiga): gera de novo a partir da 1ª página
        if (!file.exists() && book.status == BookStatus.READY && book.format == BookFormat.PDF) {
            runCatching {
                activity.contentResolver.openFileDescriptor(Uri.parse(book.uri), "r")?.use { PdfImporter.renderCover(it, file) }
            }
        }
        if (file.exists()) BitmapFactory.decodeFile(file.path)?.let { return it }
        return generated(book)
    }

    /** Capa gerada quando o livro não tem uma (TXT, EPUB sem capa): cor derivada do título + título. */
    private fun generated(book: Book): Bitmap {
        val w = 300
        val h = 450
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val hue = (book.title.hashCode() and 0x7FFFFFFF) % 360
        c.drawColor(Color.HSVToColor(floatArrayOf(hue.toFloat(), 0.45f, 0.55f)))
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 34f; typeface = Fonts.bold }
        val layout = StaticLayout.Builder.obtain(book.title, 0, book.title.length, tp, w - 48)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(6).build()
        c.save()
        c.translate(24f, (h - layout.height) / 2.5f)
        layout.draw(c)
        c.restore()
        return bmp
    }
}
