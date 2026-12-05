package dev.reisarthur.papyrus.dict

import android.content.Context
import dev.reisarthur.papyrus.util.TextUtil

/**
 * Resultado de uma consulta. [relation] diz como a palavra foi achada quando não foi pela grafia
 * exata ("correram" → forma de "correr", "autoimolação" → auto- + "imolação" etc.).
 */
data class LookupResult(val query: String, val relation: Relation?, val entries: List<DictEntry>)

/** Como a palavra procurada se liga ao verbete achado ([base]). */
data class Relation(val kind: Kind, val base: String, val prefix: Prefix? = null) {
    enum class Kind { INFLECTION, DERIVED, VARIANT, PREFIX, SUGGESTION }

    /** Linha explicativa (HTML) que vai antes da definição na janela do dicionário. */
    fun describeHtml(query: String): String {
        val b = "<b>" + android.text.Html.escapeHtml(base) + "</b>"
        return when (kind) {
            Kind.INFLECTION -> "Forma de $b"
            Kind.DERIVED -> "Derivado de $b"
            Kind.VARIANT -> "Outra grafia de $b"
            Kind.PREFIX -> "<b>${prefix!!.text}-</b> (${prefix.meaning}) + $b"
            Kind.SUGGESTION -> "Não achei \"" + android.text.Html.escapeHtml(query) + "\". Talvez seja $b?"
        }
    }

    /** Título curto da definição fora do dicionário (notas, prévia da seleção). */
    fun headline(headword: String): String = when (kind) {
        Kind.INFLECTION, Kind.VARIANT -> headword
        Kind.DERIVED -> "$headword (derivado)"
        Kind.PREFIX -> "${prefix!!.text}- + $headword"
        Kind.SUGGESTION -> "Talvez $headword"
    }
}

data class Prefix(val text: String, val meaning: String)

/**
 * Consulta aos dicionários. Se a grafia exata não existir, tenta, nesta ordem:
 * forma flexionada ("correram" → "correr"), derivação ("iconoclástica" → "iconoclasta"),
 * grafia variante ("alume" → "alúmen"), prefixo ("autoimolação" → auto- + "imolação") e,
 * por último, uma palavra parecida (erro de digitação), que aparece sempre como sugestão.
 */
class Dictionary(context: Context) {
    private val bundled = BundledDictionary.all(context)
    private val db = DictionaryDb.get(context)
    /** Consultado uma vez: cada busca testa dezenas de formas e não precisa perguntar de novo. */
    private val dbEmpty = db.isEmpty()

    val isEmpty get() = bundled.isEmpty() && dbEmpty

    fun lookup(rawWord: String): LookupResult {
        val word = rawWord.trim().trim { !it.isLetterOrDigit() }
        val fold = TextUtil.foldKey(word)
        if (fold.isEmpty()) return LookupResult(word, null, emptyList())
        // a prévia do menu de seleção já buscou: o "Definição" logo depois reaproveita
        recent.get(word)?.let { return it }
        val (relation, entries) = resolve(word.lowercase(TextUtil.PT_BR), fold)
            ?: byPrefix(fold) ?: suggestion(fold) ?: LookupResult(word, null, emptyList()).let { recent.put(word, it); return it }
        return LookupResult(word, relation, followRemissions(entries)).also { recent.put(word, it) }
    }

    companion object {
        /** Últimas consultas (palavra como foi pedida → resultado). */
        private val recent = android.util.LruCache<String, LookupResult>(64)

        /** Esquece as consultas guardadas (um dicionário foi importado). */
        fun clearCache() = recent.evictAll()
    }

    /**
     * Logo depois de um verbete que só remete a outro ("Cerimónia: V. ceremónia"), entra o
     * verbete remetido, para a definição de verdade aparecer.
     */
    private fun followRemissions(entries: List<DictEntry>): List<DictEntry> {
        val out = ArrayList<DictEntry>()
        for (e in entries) {
            if (e in out) continue
            out += e
            val target = Definitions.remissionTarget(e)?.let(TextUtil::foldKey) ?: continue
            val found = byFold(target).ifEmpty { inflected(target).orEmpty() }
            out += found.filter { it !in out && it !in entries && Definitions.remissionTarget(it) == null }
        }
        return out
    }

    /** Grafia exata, flexão, derivação ou variante (relation null = grafia exata). */
    private fun resolve(lower: String, fold: String): Pair<Relation?, List<DictEntry>>? {
        find(lower, fold).takeIf { it.isNotEmpty() }?.let { return null to it }
        inflected(fold)?.let { return Relation(Relation.Kind.INFLECTION, it.first().headword) to it }
        // derivações e variantes já dão a forma básica: só a grafia direta (passar cada uma pelo
        // lematizador multiplicava as consultas por ~60 e deixava a busca lenta)
        for (c in Morphology.derivations(fold)) {
            val entries = byFold(c)
            if (entries.isNotEmpty()) return Relation(Relation.Kind.DERIVED, entries.first().headword) to entries
        }
        for (c in Morphology.variants(fold)) {
            val entries = byFold(c)
            if (entries.isNotEmpty()) return Relation(Relation.Kind.VARIANT, entries.first().headword) to entries
        }
        return null
    }

    /** Primeira forma básica (na ordem do lematizador) que existe em algum dicionário. */
    private fun inflected(fold: String): List<DictEntry>? =
        Lemmatizer.candidates(fold).firstNotNullOfOrNull { c -> byFold(c).takeIf { it.isNotEmpty() } }

    private fun byPrefix(fold: String): Pair<Relation, List<DictEntry>>? {
        for ((prefix, rest) in Morphology.prefixSplits(fold)) {
            val (inner, entries) = resolve(rest, rest) ?: continue
            // "auto- + imolação" já diz o bastante; a relação interna (flexão etc.) fica no verbete
            return Relation(Relation.Kind.PREFIX, inner?.base ?: entries.first().headword, prefix) to entries
        }
        return null
    }

    /**
     * Palavra parecida nos dicionários embutidos: mesma 1ª letra (quase nunca é ela que se erra)
     * e no máximo 1 ou 2 letras de diferença, conforme o tamanho. Compara também as formas
     * derivadas ("inococlástica" acha "iconoclasta").
     */
    private fun suggestion(fold: String): Pair<Relation, List<DictEntry>>? {
        val targets = (listOf(fold) + Morphology.derivations(fold)).distinct()
        val letter = fold.first()
        // menor diferença ganha; no empate, a forma que vem antes em [targets] (a própria palavra,
        // depois "-ista" antes de "-ismo" etc.)
        var best: String? = null
        var bestScore = Int.MAX_VALUE
        for (dict in bundled) {
            for ((headword, _) in dict.startingWith(letter)) {
                targets.forEachIndexed { index, t ->
                    val limit = Morphology.typoLimit(t)
                    if (kotlin.math.abs(headword.length - t.length) > limit) return@forEachIndexed
                    val d = Morphology.distance(TextUtil.foldKey(headword), t, limit)
                    val score = d * targets.size + index
                    if (d <= limit && score < bestScore) { best = TextUtil.foldKey(headword); bestScore = score }
                }
            }
        }
        val key = best ?: return null
        val entries = byFold(key)
        return entries.firstOrNull()?.let { Relation(Relation.Kind.SUGGESTION, it.headword) to entries }
    }

    /** Grafia exata (minúsculas) primeiro; se não houver, qualquer grafia com a mesma chave sem acento. */
    private fun find(lower: String, fold: String): List<DictEntry> {
        val all = byFold(fold)
        return all.filter { it.headword.lowercase(TextUtil.PT_BR) == lower }.ifEmpty { all }
    }

    private fun byFold(fold: String): List<DictEntry> =
        bundled.flatMap { it.find(fold) } + if (dbEmpty) emptyList() else db.findByFold(fold)
}

/** Regras de formação de palavras usadas quando a grafia exata e a flexão não acham nada. */
internal object Morphology {

    /** Sufixo (na palavra sem acento) → terminações da palavra de origem. */
    private val DERIVATIONS = listOf(
        Regex("([ai])stic(o|a|os|as)$") to listOf("$1sta", "$1smo"), // iconoclástica → iconoclasta
        Regex("ic(o|a|os|as)$") to listOf("ia", "o", "a"),             // filosófico → filosofia
        Regex("([aei])c(ao|oes)$") to listOf("$1r"),                   // imolação → imolar
        Regex("([aei])d(or|ora|ores|oras)$") to listOf("$1r"),         // imolador → imolar
        Regex("([aei])ment(o|os)$") to listOf("$1r"),                  // alumiamento → alumiar
        Regex("avel$|aveis$") to listOf("ar"),                         // amável → amar
        Regex("ivel$|iveis$") to listOf("er", "ir"),
        Regex("ism(o|os)$") to listOf("ista"),
        Regex("ist(a|as)$") to listOf("ismo"),
    )

    fun derivations(fold: String): List<String> = DERIVATIONS.flatMap { (re, ends) ->
        val m = re.find(fold) ?: return@flatMap emptyList()
        val stem = fold.substring(0, m.range.first)
        // "$1" = letra capturada antes do sufixo (a vogal temática etc.)
        ends.map { stem + it.replace("$1", m.groupValues.getOrElse(1) { "" }) }
    }.filter { it.length >= 3 && it != fold }.distinct()

    /**
     * Grafias variantes, uma troca por vez: o Dicionário Aberto é de 1913 e às vezes registra
     * a forma antiga ("acto", "optimo", "pharmacia") ou outra terminação ("alúmen").
     */
    fun variants(fold: String): List<String> {
        val out = LinkedHashSet<String>()
        if (fold.endsWith("ume")) out += fold + "n"              // alume → alumen
        if (fold.endsWith("umes")) out += fold.dropLast(1) + "nes"
        fun everywhere(from: String, to: String) {
            var i = fold.indexOf(from)
            while (i >= 0) {
                out += fold.substring(0, i) + to + fold.substring(i + from.length)
                i = fold.indexOf(from, i + 1)
            }
        }
        everywhere("t", "ct"); everywhere("t", "pt"); everywhere("c", "cc")
        everywhere("f", "ph"); everywhere("t", "th"); everywhere("i", "y")
        everywhere("x", "ch"); everywhere("ch", "x")
        out.remove(fold)
        return out.toList()
    }

    private val PREFIXES = listOf(
        "auto" to "a si mesmo", "anti" to "contra", "contra" to "oposição", "des" to "negação, oposição",
        "re" to "de novo", "pre" to "antes", "pos" to "depois", "sub" to "abaixo", "super" to "acima, excesso",
        "sobre" to "acima, excesso", "hiper" to "excesso", "inter" to "entre", "intra" to "dentro",
        "extra" to "fora, além", "ultra" to "além", "semi" to "metade", "neo" to "novo", "pseudo" to "falso",
        "micro" to "pequeno", "macro" to "grande", "mini" to "pequeno", "multi" to "muitos", "poli" to "muitos",
        "mono" to "um só", "bi" to "dois", "tri" to "três", "co" to "junto", "tele" to "a distância",
        "vice" to "em lugar de", "ex" to "que deixou de ser", "in" to "negação", "im" to "negação",
    ).sortedByDescending { it.first.length } // o mais longo primeiro: "contra" antes de "co"

    /** Divisões possíveis "prefixo + resto" ("autorretrato" → auto + retrato). */
    fun prefixSplits(fold: String): List<Pair<Prefix, String>> {
        val word = fold.replace("-", "")
        val out = ArrayList<Pair<Prefix, String>>()
        for ((p, meaning) in PREFIXES) {
            if (!word.startsWith(p)) continue
            var rest = word.substring(p.length)
            // a regra do hífen dobra r/s depois de vogal: auto + retrato = autorretrato
            if (p.last() in "aeio" && (rest.startsWith("rr") || rest.startsWith("ss"))) rest = rest.substring(1)
            // "in" e "im" são curtos e enganam fácil: só com resto comprido
            val min = if (p.length <= 2) 5 else 4
            if (rest.length >= min) out += Prefix(p, meaning) to rest
        }
        return out
    }

    /** Diferença tolerada como erro de digitação. */
    fun typoLimit(fold: String) = when {
        fold.length <= 4 -> 0
        fold.length <= 7 -> 1
        else -> 2
    }

    /**
     * Distância de edição (inserção, remoção, troca e inversão de letras vizinhas); para de
     * calcular e devolve [limit] + 1 assim que passa do limite.
     */
    fun distance(a: String, b: String, limit: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > limit) return limit + 1
        var prev2 = IntArray(b.length + 1)
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, prev2[j - 2] + 1)
                cur[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > limit) return limit + 1
            val t = prev2; prev2 = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }
}

internal object Lemmatizer {
    // Regras aplicadas sobre a palavra SEM acento (o banco também indexa sem acento).
    private val NOMINAL = listOf(
        "oes" to "ao", "aes" to "ao", "aos" to "ao", "ais" to "al", "eis" to "el", "eis" to "il",
        "ois" to "ol", "uis" to "ul", "is" to "il", "ns" to "m", "res" to "r", "zes" to "z", "ses" to "s",
        "issimos" to "o", "issimas" to "o", "issimo" to "o", "issima" to "o",
        "zinhos" to "", "zinhas" to "", "zinho" to "", "zinha" to "",
        "inhos" to "o", "inhas" to "a", "inho" to "o", "inha" to "a",
        "amente" to "o", "mente" to "",
        // plural simples antes de gênero: "casas" -> "casa" (e não "caso")
        "s" to "", "as" to "o", "ona" to "ao", "esa" to "es", "a" to "o",
    )

    private val AR = listOf(
        "assemos", "aramos", "aremos", "ariamos", "avamos", "asseis", "areis", "arieis", "aveis", "assem",
        "arao", "ariam", "aria", "arias", "arei", "aras", "ara", "aram", "asse", "asses", "aste", "astes",
        "ava", "avas", "avam", "ando", "ados", "adas", "ado", "ada", "amos", "ais", "am", "armos", "arem",
        "ares", "ar", "ou", "ei", "emos", "em", "es", "e", "as", "a", "o",
    )
    private val ER = listOf(
        "essemos", "eramos", "eremos", "eriamos", "esseis", "ereis", "erieis", "essem", "erao", "eriam",
        "eria", "erias", "erei", "eras", "era", "eram", "esse", "esses", "este", "estes", "iamos", "ieis",
        "endo", "idos", "idas", "ido", "ida", "emos", "eis", "em", "ermos", "erem", "eres", "er", "eu",
        "ia", "ias", "iam", "es", "e", "i", "amos", "am", "as", "a", "o",
    )
    private val IR = listOf(
        "issemos", "iramos", "iremos", "iriamos", "isseis", "ireis", "irieis", "issem", "irao", "iriam",
        "iria", "irias", "irei", "iras", "ira", "iram", "isse", "isses", "iste", "istes", "iamos", "ieis",
        "indo", "idos", "idas", "ido", "ida", "imos", "irmos", "irem", "ires", "ir", "iu", "ia", "ias",
        "iam", "is", "em", "es", "e", "i", "amos", "am", "as", "a", "o",
    )

    fun candidates(fold: String): List<String> {
        val out = LinkedHashSet<String>()
        for ((suffix, repl) in NOMINAL) {
            if (fold.length > suffix.length && fold.endsWith(suffix)) out += fold.dropLast(suffix.length) + repl
        }
        // segunda passada para casos como "rapidamente" -> "rapida" -> "rapido"
        out.toList().forEach { c -> if (c.endsWith("a")) out += c.dropLast(1) + "o" }
        addVerb(fold, AR, "ar", out)
        addVerb(fold, ER, "er", out)
        addVerb(fold, IR, "ir", out)
        out.remove(fold)
        return out.filter { it.length >= 2 }.take(60)
    }

    private fun addVerb(fold: String, endings: List<String>, infinitive: String, out: MutableSet<String>) {
        for (e in endings) {
            if (fold.length > e.length + 1 && fold.endsWith(e)) out += fold.dropLast(e.length) + infinitive
        }
    }
}
