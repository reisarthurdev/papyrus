package dev.reisarthur.papyrus.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.TextView
import dev.reisarthur.papyrus.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** Painel de opções do livro (segurar o livro na biblioteca): blocos com ícone, título e explicação. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class OptionsSheetTest {

    @Test
    fun opcoesEmBlocosEToqueExecutaAAcao() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        var renamed = false
        activity.showOptionsSheet(true, "O Livro do Chá", listOf(
            SheetOption(R.drawable.ic_edit, "Renomear", "Mudar o título e o autor") { renamed = true },
            SheetOption(R.drawable.ic_shelves, "Adicionar à estante", "Organizar nas suas estantes") {},
            SheetOption(R.drawable.ic_toc, "Sumário, marcadores e notas", "Abrir direto no painel do livro") {},
            SheetOption(R.drawable.ic_delete, "Excluir", "Apagar o arquivo, as notas e os marcadores") {},
        ))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val root = ShadowDialog.getLatestDialog().window!!.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(1233, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2673, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1233, 2673)
        System.getenv("PAPYRUS_DEBUG_DIR")?.let { d ->
            val bmp = Bitmap.createBitmap(1233, 2673, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bmp))
            File(d).mkdirs()
            File(d, "opcoes-livro.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
        val texts = ArrayList<TextView>()
        fun walk(v: View) { if (v is TextView) texts += v; if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
        walk(root)
        assertTrue(texts.any { it.text == "Apagar o arquivo, as notas e os marcadores" })
        (texts.first { it.text == "Renomear" }.parent.parent as View).performClick()
        assertEquals(true, renamed)
    }
}
