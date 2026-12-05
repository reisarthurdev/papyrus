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

    /**
     * Busca no dicionário (rodar fora da thread principal). null = sem dicionário ou sem definição.
     * Uma acepção por linha, todas terminando em ponto: "**Casa** — Edifício para habitação.\nMorada."
     */
    fun lookup(dictionary: Dictionary, word: String): CharSequence? {
        if (dictionary.isEmpty) return null
        val r = dictionary.lookup(word)
        // um verbete que só remete a outro ("V. ceremónia") não explica nada: usa o seguinte
        val e = r.entries.firstOrNull { remissionTarget(it) == null } ?: r.entries.firstOrNull() ?: return null
        val lines = senses(e.definitionHtml).map(::asSentence)
        if (lines.isEmpty()) return null
        return SpannableStringBuilder().apply {
            append(r.relation?.headline(e.headword) ?: e.headword, StyleSpan(Typeface.BOLD), 0)
            append(" — ")
            append(lines.joinToString("\n"))
        }
    }

    /**
     * Acepções de um verbete em texto simples, uma por item, sem a classe gramatical do início
     * ("f.", "Substantivo, feminino"), sem etimologia e sem a numeração do Wikcionário.
     */
    fun senses(html: String): List<String> =
        html.replace(ETYMOLOGY, "").replaceFirst(LEADING_CLASS, "").split(BREAK)
            .map { Html.fromHtml(it, Html.FROM_HTML_MODE_COMPACT).toString().replace(SPACES, " ").trim() }
            .map { it.replaceFirst(NUMBERING, "") }
            .filter { it.isNotEmpty() && it != "(e der.)" }

    /** Palavra para a qual o verbete só remete ("O mesmo que descamar", "(V. ceremónia, etc.)"). */
    fun remissionTarget(e: DictEntry): String? =
        senses(e.definitionHtml).singleOrNull()?.let { REMISSION.find(it)?.groupValues?.get(1) }

    /** Maiúscula no começo e ponto final no fim ("construção que serve de moradia;" → "Construção que serve de moradia."). */
    internal fun asSentence(line: String): String {
        val t = line.trimEnd(',', ';', ':', ' ')
        // a maiúscula vai na 1ª letra depois de um rótulo como "(História) "
        val start = if (t.startsWith("(")) t.indexOf(") ").let { if (it < 0) 0 else it + 2 } else 0
        val capital = t.substring(0, start) + t.substring(start).replaceFirstChar { it.titlecase(TextUtil.PT_BR) }
        return if (capital.last() in ".!?…") capital else "$capital."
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

    fun clearCache() = cache.evictAll()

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
        lastWarm = warmer.submit {
            val dict = Dictionary(app)
            words.filterNot(::isKnown).forEach { w -> remember(w, runCatching { lookup(dict, w) }.getOrNull()) }
        }
    }

    /**
     * Espera o aquecimento em andamento terminar (rodar fora da thread principal). O leitor usa
     * quando vai abrir direto no painel de notas: o livro pagina enquanto as definições são
     * buscadas. Passado [timeoutMs], desiste de esperar (o painel busca o que faltar sozinho).
     */
    fun awaitWarm(timeoutMs: Long) {
        runCatching { lastWarm?.get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS) }
    }

    /** Uma thread só: os aquecimentos ficam em fila e [awaitWarm] espera o último. */
    private val warmer = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        // prioridade baixa: não disputa a CPU com a paginação do livro
        Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "definicoes")
            .apply { isDaemon = true }
    }
    @Volatile private var lastWarm: java.util.concurrent.Future<*>? = null

    private val SPACES = Regex("\\s+")
    private val BREAK = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val ETYMOLOGY = Regex("<small>.*?</small>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val LEADING_CLASS = Regex("^\\s*<i>[^<]*</i>\\s*")
    private val NUMBERING = Regex("^\\d+\\.\\s+")
    private val REMISSION = Regex("^\\(?\\s*(?:V\\.|O mesmo que)\\s*([\\p{L}-]+)", RegexOption.IGNORE_CASE)
}
