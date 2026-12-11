package dev.reisarthur.papyrus.ui

import android.content.res.AssetManager
import android.graphics.Typeface

/**
 * Família Literata (licença OFL, em assets/fonts) usada em todos os EPUBs, e a Google Sans Flex
 * (também OFL, a fonte do Material 3 Expressive) para títulos de destaque da interface.
 */
object Fonts {
    lateinit var regular: Typeface; private set
    lateinit var bold: Typeface; private set
    lateinit var italic: Typeface; private set
    lateinit var boldItalic: Typeface; private set
    /**
     * Título "enfático" do M3 Expressive ("Continuar lendo"): Google Sans Flex com os eixos fixados
     * em peso 650 e cantos arredondados (ROND 100). Só latim e sem os outros eixos: 90 KB em vez
     * dos 3,9 MB da fonte completa (scripts/build_title_font.sh).
     */
    lateinit var display: Typeface; private set

    fun init(assets: AssetManager) {
        regular = Typeface.createFromAsset(assets, "fonts/Literata-Regular.ttf")
        bold = Typeface.createFromAsset(assets, "fonts/Literata-Bold.ttf")
        italic = Typeface.createFromAsset(assets, "fonts/Literata-Italic.ttf")
        boldItalic = Typeface.createFromAsset(assets, "fonts/Literata-BoldItalic.ttf")
        display = Typeface.createFromAsset(assets, "fonts/GoogleSansFlex-Title.ttf")
    }

    fun of(bold: Boolean, italic: Boolean): Typeface = when {
        bold && italic -> boldItalic
        bold -> this.bold
        italic -> this.italic
        else -> regular
    }
}
