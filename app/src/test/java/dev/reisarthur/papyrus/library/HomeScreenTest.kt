package dev.reisarthur.papyrus.library

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import dev.reisarthur.papyrus.data.Annotation
import dev.reisarthur.papyrus.data.BookFormat
import dev.reisarthur.papyrus.data.Database
import dev.reisarthur.papyrus.data.Locator
import dev.reisarthur.papyrus.data.Prefs
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Abre a tela inicial com livros, estantes e notas de exemplo e confere as três abas
 * (e salva imagens delas quando PAPYRUS_DEBUG_DIR está definido).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class HomeScreenTest {

    @Test
    fun abasMostramLivrosEstantesENotas() {
        val db = Database.instance
        Prefs.libraryTreeUri = "content://teste"
        val titles = listOf("Uma breve história da filosofia", "Tópicos de Física – Volume 1", "Dom Casmurro", "O Cortiço")
        val ids = titles.mapIndexed { i, t ->
            val id = db.insertBook("k$i", "content://x/$i", "$t.epub", if (i == 1) BookFormat.PDF else BookFormat.EPUB)
            db.finishImport(id, t, if (i == 2) "Machado de Assis" else "", 10)
            id
        }
        db.saveProgress(ids[0], Locator(1, 0), 0.31f)
        db.saveProgress(ids[2], Locator(0, 0), 0.07f)
        val shelf = db.createShelf("Filosofia")
        db.setShelf(ids[0], shelf)
        db.insertAnnotation(Annotation(0, ids[0], Locator(1, 0), Locator(1, 10), 0xFFF5D76E.toInt(),
            "Sócrates perguntava em vez de responder.", "o método socrático", System.currentTimeMillis()))

        val controller = Robolectric.buildActivity(LibraryActivity::class.java).setup()
        val activity = controller.get()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(500) // capas e consultas em segundo plano
        shadowOf(android.os.Looper.getMainLooper()).idle()

        val root = activity.window.decorView
        val names = listOf("biblioteca", "estantes", "notas")
        val texts = ArrayList<String>()
        names.forEachIndexed { i, name ->
            // toca na aba pela barra de baixo
            findText(root, listOf("Biblioteca", "Estantes", "Notas")[i]).last().let { tap(it.parent as View) }
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(300)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, root.width, root.height)
            texts += visibleTexts(root).joinToString(" | ")
            System.getenv("PAPYRUS_DEBUG_DIR")?.let { d ->
                val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                root.draw(Canvas(bmp))
                File(d).mkdirs()
                File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        texts.forEach(::println)

        // deslizar o dedo para a esquerda no meio da Biblioteca leva para Estantes
        findText(root, "Biblioteca").last().let { tap(it.parent as View) }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val pager = findPager(root)!!
        val t0 = android.os.SystemClock.uptimeMillis()
        val y = pager.height / 2f
        fun ev(action: Int, x: Float, dt: Long) = android.view.MotionEvent.obtain(t0, t0 + dt, action, x, y, 0)
        pager.dispatchTouchEvent(ev(android.view.MotionEvent.ACTION_DOWN, 900f, 0))
        for (k in 1..10) pager.dispatchTouchEvent(ev(android.view.MotionEvent.ACTION_MOVE, 900f - k * 60f, k * 16L))
        pager.dispatchTouchEvent(ev(android.view.MotionEvent.ACTION_UP, 300f, 200))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue("deslizar não trocou de aba", pager.current == 1)
        assertTrue(texts[0].contains("Continuar lendo") && texts[0].contains("Dom Casmurro"))
        assertTrue(texts[1].contains("Filosofia") && texts[1].contains("Nova estante") && !texts[1].contains("Sem estante"))
        assertTrue(texts[2].contains("Sócrates perguntava") && texts[2].contains("Uma breve história da filosofia"))
    }

    /** Toque de verdade (encostar e soltar), como o dedo faz na barra de abas. */
    private fun tap(v: View) {
        val t = android.os.SystemClock.uptimeMillis()
        val x = v.width / 2f
        val y = v.height / 3f // na altura da pílula do ícone: o ponto que falhava
        v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, x, y, 0))
        v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_UP, x, y, 0))
    }

    private fun findPager(v: View): SwipePager? =
        v as? SwipePager ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { findPager(g.getChildAt(it)) } }

    private fun findText(v: View, s: String): List<TextView> =
        if (v is TextView && v.text.toString() == s) listOf(v)
        else if (v is ViewGroup) (0 until v.childCount).flatMap { findText(v.getChildAt(it), s) } else emptyList()

    private fun visibleTexts(v: View): List<String> =
        if (!v.isShown) emptyList()
        else if (v is TextView) listOf(v.text.toString())
        else if (v is ViewGroup) (0 until v.childCount).flatMap { visibleTexts(v.getChildAt(it)) } else emptyList()
}
