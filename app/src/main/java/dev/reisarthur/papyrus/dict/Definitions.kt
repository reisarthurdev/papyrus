package dev.reisarthur.papyrus.dict

import android.content.Context
import android.graphics.Typeface
import android.text.Html
import android.text.SpannableStringBuilder
import android.text.style.StyleSpan
import dev.reisarthur.papyrus.util.TextUtil

/**
 * Definição curta de uma palavra marcada, usada fora da tela do dicionário (prévia na seleção,
 * lista de notas, editor de nota): "**Casa** — f. Edifício para habitação…", só a 1ª entrada.
 */
object Definitions {

    /** A palavra, se o trecho for uma palavra só ("casa," → "casa"); senão null. */
    fun singleWord(text: String): String? {
        val w = TextUtil.cleanQuote(text).trim { !it.isLetterOrDigit() }
        return w.takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) && it.any(Char::isLetter) }
    }

    /** Busca no dicionário (rodar fora da thread principal). null = sem dicionário ou sem definição. */
    fun lookup(dictionary: Dictionary, word: String): CharSequence? {
        if (dictionary.isEmpty) return null
        val e = dictionary.lookup(word).entries.firstOrNull() ?: return null
        val plain = Html.fromHtml(e.definitionHtml, Html.FROM_HTML_MODE_COMPACT).toString().replace(SPACES, " ").trim()
        if (plain.isEmpty()) return null
        return SpannableStringBuilder().apply {
            append(e.headword, StyleSpan(Typeface.BOLD), 0)
            append(" — ")
            append(plain)
        }
    }

    fun lookup(context: Context, word: String): CharSequence? = lookup(Dictionary(context), word)

    private val SPACES = Regex("\\s+")
}
