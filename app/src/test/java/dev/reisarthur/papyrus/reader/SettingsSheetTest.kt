package dev.reisarthur.papyrus.reader

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import dev.reisarthur.papyrus.data.Prefs
import dev.reisarthur.papyrus.ui.ReaderTheme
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

/**
 * "Texto e exibição": ao trocar o tema, a "foto" do painel antigo (que some num fade) tem de
 * ficar exatamente em cima do painel, senão ele parece pular durante a troca.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class SettingsSheetTest {

    @Test
    fun trocaDeTemaNaoDeslocaOPainel() {
        Prefs.theme = ReaderTheme.entries.first { it.isDark }
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        ReaderDialogs.showSettings(activity, false, false, object : ReaderDialogs.SettingsListener {
            override fun onThemeChanged() = Unit
            override fun onLayoutChanged() = Unit
        })
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val root = ShadowDialog.getLatestDialog().window!!.decorView
        fun layout() {
            root.measure(View.MeasureSpec.makeMeasureSpec(1233, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2673, View.MeasureSpec.AT_MOST))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        }
        layout()
        val light = texts(root).first { it.text == ReaderTheme.entries.first { t -> !t.isDark }.label }
        // o painel (box) é o filho da moldura que contém as opções
        val frame = generateSequence(light as View) { it.parent as? View }.first { it is FrameLayout && it.paddingTop > 0 } as FrameLayout
        val box = frame.getChildAt(0)
        light.performClick()
        val cover = (0 until frame.childCount).map(frame::getChildAt).last { it is ImageView }
        layout()
        assertEquals("foto deslocada na vertical", (box.top + box.translationY).toInt(), (cover.top + cover.translationY).toInt())
        assertEquals("foto deslocada na horizontal", (box.left + box.translationX).toInt(), (cover.left + cover.translationX).toInt())
        assertTrue(cover.width == box.width)
    }

    private fun texts(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }
}
