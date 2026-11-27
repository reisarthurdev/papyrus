package dev.reisarthur.papyrus.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** A linha do tempo do leitor: arrastar escolhe a página e soltar avisa uma vez só. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class M3SliderTest {

    @Test
    fun arrastarEscolheAPagina() {
        val slider = M3Slider(RuntimeEnvironment.getApplication()).apply {
            max = 200
            progress = 60
            setColors(AppColors(false))
        }
        val w = 1000
        slider.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        slider.layout(0, 0, w, slider.measuredHeight)
        System.getenv("PAPYRUS_DEBUG_DIR")?.let { d ->
            val bmp = Bitmap.createBitmap(w, slider.measuredHeight, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(0xFFFFF7FF.toInt())
            slider.draw(Canvas(bmp))
            File(d).mkdirs()
            File(d, "slider.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        var released = -1
        slider.onRelease = { released = it }
        fun ev(action: Int, x: Float) = MotionEvent.obtain(0, 0, action, x, 20f, 0)
        slider.onTouchEvent(ev(MotionEvent.ACTION_DOWN, w / 2f))
        slider.onTouchEvent(ev(MotionEvent.ACTION_MOVE, w * 2f)) // passou do fim: fica no máximo
        slider.onTouchEvent(ev(MotionEvent.ACTION_UP, w * 2f))
        assertEquals(200, slider.progress)
        assertEquals(200, released)
    }
}
