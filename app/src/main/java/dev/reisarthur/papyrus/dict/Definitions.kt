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
        val r = dictionary.lookup(word)
        val e = r.entries.firstOrNull() ?: return null
        val plain = Html.fromHtml(e.definitionHtml, Html.FROM_HTML_MODE_COMPACT).toString().replace(SPACES, " ").trim()
        if (plain.isEmpty()) return null
        return SpannableStringBuilder().apply {
            append(r.relation?.headline(e.headword) ?: e.headword, StyleSpan(Typeface.BOLD), 0)
            append(" — ")
            append(plain)
        }
    }

    fun lookup(context: Context, word: String): CharSequence? =
        cached(word) ?: lookup(Dictionary(context), word).also { remember(word, it) }

    // ---- cache: as definições das notas já estão prontas quando o painel abre ----

    /** Palavra → definição; um "sem definição" também fica guardado (como [NONE]). */
    private val cache = android.util.LruCache<String, CharSequence>(500)
    private val NONE: CharSequence = ""

    private fun key(word: String) = word.lowercase(TextUtil.PT_BR)

    private fun remember(word: String, def: CharSequence?) {
        cache.put(key(word), def ?: NONE)
    }

    /** Definição já buscada (null se ainda não foi buscada ou se não existe). */
    fun cached(word: String): CharSequence? = cache.get(key(word))?.takeIf { it !== NONE }

    /** Já foi buscada (com ou sem resultado)? */
    fun isKnown(word: String) = cache.get(key(word)) != null

    /**
     * Busca, em segundo plano, as definições das notas de uma palavra só que ainda não estão no
     * cache. O leitor chama ao abrir o livro e a cada nota nova: quando o painel de notas abre,
     * elas já estão prontas.
     */
    fun warm(context: Context, quotes: List<String>) {
        val words = quotes.mapNotNull(::singleWord).distinct().filterNot(::isKnown)
        if (words.isEmpty()) return
        val app = context.applicationContext
        dev.reisarthur.papyrus.util.Bg.load({
            val dict = Dictionary(app)
            words.forEach { w -> remember(w, lookup(dict, w)) }
        }) { }
    }

    private val SPACES = Regex("\\s+")
}
