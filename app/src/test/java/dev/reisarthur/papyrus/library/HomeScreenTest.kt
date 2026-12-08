package dev.reisarthur.papyrus.library

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import dev.reisarthur.papyrus.data.Annotation
import dev.reisarthur.papyrus.data.BookFormat
import dev.reisarthur.papyrus.data.Database
import dev.reisarthur.papyrus.data.Locator
import dev.reisarthur.papyrus.data.Prefs
import org.junit.Assert.assertEquals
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
 * Abre a tela inicial com livros, estantes e notas de exemplo e confere as quatro abas, a troca de tema e a exportação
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
        Prefs.appTheme = Prefs.AppTheme.SYSTEM
        val titles = listOf("Uma breve história da filosofia", "Tópicos de Física – Volume 1", "Dom Casmurro", "O Cortiço")
        val ids = titles.mapIndexed { i, t ->
            val id = db.insertBook("k$i", "content://x/$i", "$t.epub", if (i == 1) BookFormat.PDF else BookFormat.EPUB)
            db.finishImport(id, t, if (i == 2) "Machado de Assis" else "", 10)
            id
        }
        // autor editado pelo usuário sobrevive a uma reimportação
        db.setAuthor(ids[3], "Aluísio Azevedo")
        db.finishImport(ids[3], "O Cortiço", "", 10)
        assertTrue(db.books().first { it.id == ids[3] }.author == "Aluísio Azevedo")
        db.saveProgress(ids[0], Locator(1, 0), 0.31f)
        db.saveProgress(ids[2], Locator(0, 0), 0.07f)
        val shelf = db.createShelf("Filosofia")
        db.addToShelf(ids[0], shelf)
        db.addToShelf(ids[2], shelf)
        db.addToShelf(ids[3], shelf)
        db.insertAnnotation(Annotation(0, ids[0], Locator(1, 0), Locator(1, 10), 0xFFF5D76E.toInt(),
            "Sócrates perguntava em vez de responder.", "o método socrático", System.currentTimeMillis()))

        val controller = Robolectric.buildActivity(LibraryActivity::class.java).setup()
        val activity = controller.get()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(500) // capas e consultas em segundo plano
        shadowOf(android.os.Looper.getMainLooper()).idle()

        val root = activity.window.decorView
        val labels = listOf("Biblioteca", "Estantes", "Configurações")
        val names = listOf("biblioteca", "estantes", "configuracoes")
        val texts = ArrayList<String>()
        names.forEachIndexed { i, name ->
            // toca na aba pela barra de baixo
            findText(root, labels[i]).last().let { tap(it.parent as View) }
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(300)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            texts += capture(root, name)
        }
        texts.forEach(::println)

        // busca: lupa no topo da Biblioteca filtra por título/autor, sem ligar para acentos
        findText(root, "Biblioteca").last().let { tap(it.parent as View) }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val found = ArrayList<View>()
        root.findViewsWithText(found, "Pesquisar na biblioteca", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        found.first().performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val input = findEdit(root)!!
        input.setText("CORTICO")
        shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(300)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val searched = capture(root, "busca")
        println(searched)
        assertTrue(searched.contains("1 resultado") && searched.contains("O Cortiço") && !searched.contains("Dom Casmurro"))
        @Suppress("DEPRECATION") activity.onBackPressed() // fecha a busca
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(input.text.isEmpty())

        // ordem decrescente por nome: "Uma breve…" antes de "Dom Casmurro" na lista
        val dir = ArrayList<View>()
        root.findViewsWithText(dir, "Inverter ordem", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        dir.first().performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(400)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        capture(root, "biblioteca-decrescente")
        assertTrue(!Prefs.sortAscending)
        dir.first().performClick()

        // estante em sanfona: arrastar para a esquerda abre o próximo livro e fecha o primeiro
        findText(root, "Estantes").last().let { tap(it.parent as View) }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(300)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val strip = findStrip(root)!!
        val before0 = strip.getChildAt(0).width
        val s0 = android.os.SystemClock.uptimeMillis()
        val sy = strip.height / 2f
        strip.dispatchTouchEvent(MotionEvent.obtain(s0, s0, MotionEvent.ACTION_DOWN, strip.width * 0.8f, sy, 0))
        for (k in 1..10) strip.dispatchTouchEvent(MotionEvent.obtain(s0, s0 + k * 16L, MotionEvent.ACTION_MOVE, strip.width * 0.8f - k * 40f, sy, 0))
        strip.dispatchTouchEvent(MotionEvent.obtain(s0, s0 + 400, MotionEvent.ACTION_UP, strip.width * 0.8f - 400f, sy, 0))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(700)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        capture(root, "estante-arrastada")
        assertTrue("o primeiro livro devia fechar", strip.getChildAt(0).width < before0)
        assertTrue("outro livro devia abrir", (1 until strip.childCount).any { strip.getChildAt(it).width > strip.getChildAt(0).width })

        // diálogo "Adicionar à estante"
        activity.chooseShelf(dev.reisarthur.papyrus.data.Database.instance.books().first { it.title == "O Cortiço" })
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val dlg = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        val shelfDialog = capture(dlg.window!!.decorView, "estante-dialogo")
        println(shelfDialog)
        assertTrue(shelfDialog.contains("Adicionar à estante") && shelfDialog.contains("Filosofia") && shelfDialog.contains("Criar estante"))
        dlg.dismiss()
        shadowOf(android.os.Looper.getMainLooper()).idle()

        // tirar um livro da estante: com a aba Estantes aberta, ele encolhe e some da fileira
        findText(root, "Estantes").last().let { tap(it.parent as View) }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val count = findStrip(root)!!.childCount
        activity.setBookShelves(ids[2], emptySet())
        for (k in 0 until 10) { Thread.sleep(100); shadowOf(android.os.Looper.getMainLooper()).idle() }
        assertEquals(count - 1, findStrip(root)!!.childCount)
        assertTrue(db.shelvesOfBooks()[ids[2]].isNullOrEmpty())

        findText(root, "Configurações").last().let { tap(it.parent as View) }
        shadowOf(android.os.Looper.getMainLooper()).idle()

        // tema claro forçado: a tela é remontada com as cores novas
        activity.changeAppTheme(Prefs.AppTheme.LIGHT)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(400)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue("tema não mudou", !activity.colors.dark)
        val light = capture(activity.window.decorView, "configuracoes-claro")
        assertTrue(light.contains("Aparência"))
        findText(activity.window.decorView, "Biblioteca").last().let { tap(it.parent as View) }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(300)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        capture(activity.window.decorView, "biblioteca-claro")
        // cores dinâmicas desligadas: paleta fixa do app (e a tela é remontada sem quebrar)
        findSwitch(activity.window.decorView)!!.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(!Prefs.dynamicColors)
        capture(activity.window.decorView, "configuracoes-fixas")
        Prefs.dynamicColors = true
        activity.changeAppTheme(Prefs.AppTheme.SYSTEM)
        shadowOf(android.os.Looper.getMainLooper()).idle()

        // exportação: o JSON leva livros, estante e nota
        val json = dev.reisarthur.papyrus.data.Backup.export(db)
        val first = json.getJSONArray("books").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .first { it.getString("title") == titles[0] }
        assertTrue(first.getJSONArray("shelves").getString(0) == "Filosofia")
        assertTrue(first.getJSONArray("annotations").getJSONObject(0).getString("note").startsWith("Sócrates"))
        assertTrue(!json.getJSONObject("settings").has("tree"))

        // importação: apagar a nota e tirar o livro da estante, importar o backup, tudo volta
        // (e importar de novo não duplica nada)
        db.annotations(ids[0]).forEach { db.deleteAnnotation(it.id) }
        db.setShelves(ids[0], emptySet())
        val result = dev.reisarthur.papyrus.data.Backup.import(db, org.json.JSONObject(json.toString()))
        assertEquals(1, result.notes)
        assertTrue(db.annotations(ids[0]).single().note.startsWith("Sócrates"))
        assertTrue(db.shelvesOfBooks()[ids[0]].orEmpty().isNotEmpty())
        assertEquals(0, dev.reisarthur.papyrus.data.Backup.import(db, org.json.JSONObject(json.toString())).notes)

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
        assertTrue(texts[0].contains("Continuar lendo") && texts[0].contains("Dom Casmurro") && texts[0].contains("Todos os livros") && texts[0].contains("7.0%"))
        assertTrue(texts[1].contains("Filosofia") && !texts[1].contains("Sem estante"))
        assertTrue(!texts.any { it.contains("Notas") }) // a aba Notas não existe mais
        assertTrue(texts[2].contains("Aparência") && texts[2].contains("Reescanear") && texts[2].contains("Exportar dados") && texts[2].contains("Pasta de livros"))
    }

    /** Mede, desenha (salva PNG se PAPYRUS_DEBUG_DIR existir) e devolve os textos visíveis. */
    private fun capture(root: View, name: String): String {
        root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, root.width, root.height)
        System.getenv("PAPYRUS_DEBUG_DIR")?.let { d ->
            val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bmp))
            File(d).mkdirs()
            File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return visibleTexts(root).joinToString(" | ")
    }

    /** Toque de verdade (encostar e soltar), como o dedo faz na barra de abas. */
    private fun tap(v: View) {
        val t = android.os.SystemClock.uptimeMillis()
        val x = v.width / 2f
        val y = v.height / 3f // na altura da pílula do ícone: o ponto que falhava
        v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, x, y, 0))
        v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_UP, x, y, 0))
    }

    private fun findStrip(v: View): ShelfStrip? =
        v as? ShelfStrip ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { findStrip(g.getChildAt(it)) } }

    private fun findSwitch(v: View): dev.reisarthur.papyrus.ui.M3Switch? =
        v as? dev.reisarthur.papyrus.ui.M3Switch ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { findSwitch(g.getChildAt(it)) } }

    private fun findEdit(v: View): android.widget.EditText? =
        v as? android.widget.EditText ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { findEdit(g.getChildAt(it)) } }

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
