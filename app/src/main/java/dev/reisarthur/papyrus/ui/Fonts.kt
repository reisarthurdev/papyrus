package dev.reisarthur.papyrus.ui

import android.content.res.AssetManager
import android.graphics.Typeface

/**
 * Família Literata (licença OFL, em assets/fonts) usada em todos os EPUBs, e a Outfit (também
 * OFL, geométrica e arredondada) para títulos de destaque da interface.
 */
object Fonts {
    lateinit var regular: Typeface; private set
    lateinit var bold: Typeface; private set
    lateinit var italic: Typeface; private set
    lateinit var boldItalic: Typeface; private set
    /** Sem serifa geométrica, peso médio ("Continuar lendo"). */
    lateinit var display: Typeface; private set

    fun init(assets: AssetManager) {
        regular = Typeface.createFromAsset(assets, "fonts/Literata-Regular.ttf")
        bold = Typeface.createFromAsset(assets, "fonts/Literata-Bold.ttf")
        italic = Typeface.createFromAsset(assets, "fonts/Literata-Italic.ttf")
        boldItalic = Typeface.createFromAsset(assets, "fonts/Literata-BoldItalic.ttf")
        // fonte variável: o peso é escolhido aqui (500 = médio; o padrão do arquivo é o mais fino)
        display = Typeface.Builder(assets, "fonts/Outfit.ttf").setFontVariationSettings("'wght' 500").build()
    }

    fun of(bold: Boolean, italic: Boolean): Typeface = when {
        bold && italic -> boldItalic
        bold -> this.bold
        italic -> this.italic
        else -> regular
    }
}
