package dev.reisarthur.papyrus.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.io.File
import java.time.Duration

/** Abrir pela capa: ela cresce até a tela inteira, chega ao leitor e some num fade. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class CoverZoomTest {

    @Test
    fun capaCresceAteATelaEPassaParaOLeitor() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity).apply { setBackgroundColor(0xFFF8F9FF.toInt()) }
        activity.setContentView(host)
        val w = 1233; val h = 2673
        fun frame(name: String) {
            host.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            host.layout(0, 0, w, h)
            System.getenv("PAPYRUS_DEBUG_DIR")?.let { d ->
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                host.draw(Canvas(bmp))
                File(d).mkdirs()
                File(d, "zoom-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 80, it) }
            }
        }
        frame("antes")
        // capa listrada para ver o "center crop" nas imagens
        val cover = Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888).apply {
            val c = Canvas(this)
            c.drawColor(0xFF2196F3.toInt())
            val p = android.graphics.Paint().apply { color = 0xFFFFC107.toInt() }
            for (y in 0 until 300 step 40) c.drawRect(0f, y.toFloat(), 200f, y + 20f, p)
        }
        var opened = false
        // o retângulo é na tela: soma a posição do host nela
        val o = IntArray(2).also(host::getLocationOnScreen)
        CoverZoom.grow(host, cover, RectF(100f + o[0], 600f + o[1], 400f + o[0], 1050f + o[1]), 24f) { opened = true }
        // o Robolectric não roda a animação em tempo real: o meio é posto à mão
        CoverZoom.seek(host, 0.5f); frame("meio")
        val looper = shadowOf(Looper.getMainLooper())
        looper.idleFor(Duration.ofMillis(600)); frame("cheia")
        assertTrue("a animação não terminou", opened)

        // o leitor pega a capa e a mostra em tela cheia até o livro carregar
        val bmp = CoverZoom.take()
        assertNotNull(bmp)
        CoverZoom.clear(host)
        val overlay = CoverZoom.cover(host, bmp!!, host.childCount)
        frame("leitor")
        CoverZoom.reveal(overlay)
        looper.idleFor(Duration.ofMillis(500))
        assertEquals("a capa não saiu depois do fade", 0, (0 until host.childCount).count { host.getChildAt(it) === overlay })
        assertTrue(host is ViewGroup)
    }
}
