package dev.reisarthur.papyrus.epub

/**
 * Converte o XHTML de um capítulo em blocos limpos e aplica a formatação automática:
 * - descarta o CSS do livro (fica só itálico/negrito/alinhamento);
 * - normaliza espaços, remove hifens invisíveis e caracteres de largura zero;
 * - junta parágrafos quebrados no meio da frase (comum em EPUB convertido de PDF);
 * - converte travessão de diálogo ("- Olá" -> "— Olá") e aspas retas em curvas;
 * - transforma "***", "* * *" e <hr> em separador de cena;
 * - tira o recuo do primeiro parágrafo depois de título/separador/imagem.
 */
class EpubFormatter(
    private val css: CssHints,
    /** Resolve o src de uma imagem (relativo ao capítulo) para um bloco de imagem já extraído. */
    private val resolveImage: (String) -> Block.Image?,
) {
    private val blocks = ArrayList<Block>()
    private val runs = ArrayList<Run>()
    private val text = StringBuilder()
    private var runStyle = 0

    /** Pilha de elementos abertos: nome + estilo herdado + tipo de bloco. */
    /** [inline]: um bloco (p, div…) que o CSS do livro mostra na mesma linha dos vizinhos. */
    private data class Frame(val name: String, val style: Int, val kind: Block.Kind?, val inline: Boolean = false)
    private val stack = ArrayList<Frame>()
    private var skipDepth = 0
    private var pendingFlags = 0
    /** id -> índice do bloco onde a âncora cai (para o sumário apontar ao lugar certo). */
    val anchors = HashMap<String, Int>()

    fun format(html: String, fallbackTitle: String): Chapter {
        val tokens = HtmlTokenizer.tokenize(html)
        var inBody = tokens.none { it is Token.Start && it.name == "body" }
        for (t in tokens) {
            when (t) {
                is Token.Start -> {
                    if (t.name == "body") { inBody = true; continue }
                    if (!inBody) continue
                    onStart(t)
                }
                is Token.End -> if (inBody) onEnd(t.name)
                is Token.Text -> if (inBody && skipDepth == 0) appendText(t.text)
            }
        }
        flushParagraph()
        val (cleaned, indexMap) = Cleanup.run(blocks)
        // a limpeza junta/remove blocos: as âncoras precisam apontar para os novos índices
        for (key in anchors.keys.toList()) {
            val old = anchors.getValue(key)
            anchors[key] = if (old < indexMap.size) indexMap[old] else cleaned.size
        }
        val title = cleaned.firstNotNullOfOrNull { b ->
            (b as? Block.Para)?.takeIf { it.kind in HEADINGS }?.text?.take(80)
        } ?: fallbackTitle
        return Chapter(title, cleaned)
    }

    private fun currentStyle() = stack.lastOrNull()?.style ?: 0
    private fun currentKind(): Block.Kind =
        stack.asReversed().firstNotNullOfOrNull { it.kind } ?: Block.Kind.BODY

    private fun onStart(t: Token.Start) {
        val name = t.name
        if (skipDepth > 0) {
            if (!t.selfClosing && name !in VOID) skipDepth++
            return
        }
        if (name in SKIP) {
            if (!t.selfClosing) skipDepth = 1
            return
        }
        // âncoras: id em qualquer elemento e o estilo antigo <a name="...">
        t.attr("id")?.let { anchors[it] = blocks.size }
        if (t.name == "a") t.attr("name")?.let { anchors.putIfAbsent(it, blocks.size) }

        when (name) {
            "br" -> { breakLine(); return }
            "hr" -> { flushParagraph(); blocks.add(Block.Separator); return }
            "img", "image" -> {
                val src = t.attr("src", "xlink:href", "href") ?: return
                resolveImage(src)?.let { img ->
                    flushParagraph()
                    blocks.add(img)
                }
                if (name == "image" && !t.selfClosing) skipDepth = 1
                return
            }
        }
        if (name in VOID || t.selfClosing) return

        var style = currentStyle() or css.inlineStyle(t.attrs["class"], t.attrs["style"])
        style = style or when (name) {
            "i", "em", "cite", "var", "dfn" -> Style.ITALIC
            "b", "strong" -> Style.BOLD
            "sup" -> Style.SUP
            "sub" -> Style.SUB
            "code", "tt", "kbd", "samp" -> Style.MONO
            else -> 0
        }
        var kind: Block.Kind? = when (name) {
            "h1" -> Block.Kind.H1
            "h2" -> Block.Kind.H2
            "h3", "h4", "h5", "h6" -> Block.Kind.H3
            "blockquote" -> Block.Kind.QUOTE
            "pre" -> Block.Kind.PRE
            "li", "dd" -> Block.Kind.LIST
            "center" -> Block.Kind.CENTER
            else -> null
        }
        // dentro de uma célula de tabela, parágrafos e divs ficam na linha da célula (a linha
        // da tabela inteira é um parágrafo só)
        val inCell = stack.any { it.name == "td" || it.name == "th" }
        val inline = name in BLOCK && kind == null &&
            (css.isInline(t.attrs["class"], t.attrs["style"]) || (inCell && name in CELL_INLINE))
        if (name == "td" || name == "th") {
            // célula nova: separa da anterior com "|", mas só quando aparecer texto nela (células
            // vazias, usadas como espaçamento, não geram "| |")
            if (runs.isNotEmpty() || text.isNotEmpty()) cellBreak = true
        }
        if (inline) {
            // fica no mesmo parágrafo, separado do pedaço anterior por um espaço
            appendText(" ")
        } else if (name in BLOCK) {
            flushParagraph()
            if (kind == null || kind == Block.Kind.QUOTE) {
                css.alignment(t.attrs["class"], t.attrs["style"], t.attrs["align"])?.let { kind = it }
            }
        }
        stack.add(Frame(name, style, kind, inline))
    }

    private fun onEnd(name: String) {
        if (skipDepth > 0) {
            skipDepth--
            return
        }
        val idx = stack.indexOfLast { it.name == name }
        if (idx < 0) return
        // linha de tabela: um parágrafo sem recuo (fichas técnicas, créditos)
        if (name in BLOCK && !stack[idx].inline) flushParagraph(if (name == "tr") Block.NO_INDENT else 0) else { flushRun(); if (stack[idx].inline) appendText(" ") }
        while (stack.size > idx) stack.removeAt(stack.lastIndex)
    }

    /** Espaços pendentes (ainda não escritos) desde o último caractere visível. */
    private var spaceRun = 0
    /** Quantos desses espaços são "visuais" (&nbsp;, espaço largo…), não indentação do código HTML. */
    private var visualSpaceRun = 0
    private var hardBreak: Char? = null

    private fun appendText(input: String) {
        // acentos sempre na forma composta (ê = 1 caractere): seleção, busca e dicionário dependem disso
        val raw = java.text.Normalizer.normalize(input, java.text.Normalizer.Form.NFC)
        val style = currentStyle()
        if (style != runStyle) flushRun()
        runStyle = style
        if (currentKind() == Block.Kind.PRE) {
            text.append(raw.replace("\r", ""))
            return
        }
        for (c in raw) {
            when {
                c in INVISIBLE -> Unit
                // separadores de linha/parágrafo Unicode viram quebra de verdade
                c == '\u2028' || c == '\u2029' -> hardBreak = c
                // qualquer espaço (inclusive &nbsp;, tabulação, espaço largo) só é escrito depois,
                // já colapsado; sequências longas usadas como "recuo" falso não chegam ao texto
                c.isWhitespace() -> {
                    spaceRun++
                    if (c != ' ' && c != '\n' && c != '\t' && c != '\r') visualSpaceRun++
                }
                else -> {
                    if (cellBreak) {
                        cellBreak = false
                        spaceRun = 0; visualSpaceRun = 0
                        text.append(" | ")
                    } else emitPendingSpace(c)
                    text.append(c)
                }
            }
        }
    }

    /**
     * Decide o que fazer com os espaços acumulados antes de [next]:
     * - separador Unicode -> quebra de linha/parágrafo;
     * - 3+ espaços visuais (&nbsp;) depois de fim de frase e antes de maiúscula/travessão -> o conversor usou
     *   espaços para separar parágrafos ("sofistas.      Um dia,"): vira parágrafo novo;
     * - qualquer outro caso -> um espaço comum (nunca no começo do parágrafo).
     */
    private fun emitPendingSpace(next: Char) {
        val brk = hardBreak
        val run = spaceRun
        val visual = visualSpaceRun
        hardBreak = null
        spaceRun = 0
        visualSpaceRun = 0
        val previous = text.lastOrNull() ?: runs.lastOrNull()?.text?.lastOrNull()
        when {
            brk == '\u2029' -> flushParagraph()
            brk == '\u2028' -> breakLine()
            visual >= 3 && previous != null && previous in SENTENCE_END && (next.isUpperCase() || next in DIALOGUE_START) -> flushParagraph()
            run > 0 && previous != null && previous != ' ' -> {
                // o espaço fica no trecho anterior (não "herda" itálico/negrito da próxima palavra)
                if (text.isEmpty() && runs.isNotEmpty()) runs[runs.lastIndex] = runs.last().copy(text = runs.last().text + " ")
                else text.append(' ')
            }
        }
    }

    private fun flushRun() {
        if (text.isNotEmpty()) {
            runs.add(Run(text.toString(), runStyle))
            text.setLength(0)
        }
    }

    /** <br>: termina a linha atual sem espaço extra e a próxima começa sem recuo. */
    private fun breakLine() {
        flushRun()
        if (runs.any { it.text.isNotBlank() }) {
            // linha de tabela não tem recuo nem no primeiro pedaço
            val row = if (stack.any { it.name == "tr" }) Block.NO_INDENT else 0
            flushParagraph(extraFlags = Block.TIGHT or row)
            pendingFlags = pendingFlags or Block.NO_INDENT
        }
    }

    private fun flushParagraph(extraFlags: Int = 0) {
        cellBreak = false
        spaceRun = 0
        visualSpaceRun = 0
        hardBreak = null
        flushRun()
        val trimmed = trimRuns(runs)
        runs.clear()
        if (trimmed.isEmpty()) return
        val kind = currentKind()
        if (kind == Block.Kind.PRE) {
            // cada linha de <pre> vira um parágrafo sem recuo para manter a forma
            trimmed.joinToString("") { it.text }.split('\n').forEach { line ->
                blocks.add(Block.Para(listOf(Run(line.ifEmpty { " " }, Style.MONO)), kind, Block.NO_INDENT or Block.TIGHT))
            }
        } else {
            val previous = blocks.lastOrNull() as? Block.Para
            val text = trimmed.joinToString("") { it.text }.trim()
            when {
                // parágrafo que é só um "|" entre dois outros (fichas técnicas: "Composição",
                // "|", "Fulano"): vira separador dentro de uma linha só, "Composição | Fulano"
                previous != null && text in DIVIDERS -> {
                    blocks[blocks.lastIndex] = previous.copy(runs = previous.runs + Run(" $text ", 0))
                    joinNext = true
                }
                joinNext && previous != null -> {
                    blocks[blocks.lastIndex] = Block.Para(previous.runs + trimmed, Block.Kind.BODY, previous.flags or Block.NO_INDENT)
                    joinNext = false
                }
                else -> {
                    joinNext = false
                    blocks.add(Block.Para(trimmed, kind, pendingFlags or extraFlags))
                }
            }
        }
        pendingFlags = 0
    }

    /** Começou uma célula nova na linha da tabela: o próximo texto vem depois de um "|". */
    private var cellBreak = false

    /** O último parágrafo terminou num separador "|": o próximo continua na mesma linha. */
    private var joinNext = false

    private fun trimRuns(src: List<Run>): List<Run> {
        val list = src.filter { it.text.isNotEmpty() }.toMutableList()
        while (list.isNotEmpty() && list.first().text.isBlank()) list.removeAt(0)
        while (list.isNotEmpty() && list.last().text.isBlank()) list.removeAt(list.lastIndex)
        if (list.isEmpty()) return list
        list[0] = list[0].copy(text = list[0].text.trimStart())
        list[list.lastIndex] = list.last().copy(text = list.last().text.trimEnd())
        // descarta parágrafos feitos só de espaço inquebrável
        if (list.all { it.text.replace(' ', ' ').isBlank() }) return emptyList()
        return list.filter { it.text.isNotEmpty() }
    }

    companion object {
        /**
         * Marca gravada junto do livro formatado. Muda quando o formatador muda de um jeito que
         * pede refazer os livros já importados (v2: blocos "display: inline" do CSS; v3: cada linha de tabela é um parágrafo).
         */
        const val FORMAT_MARKER = "epub.v7" // v7: "CAPÍTULO N" logo depois de um sumário impresso também abre página

        /** Parágrafos que são só um separador de ficha técnica. */
        private val DIVIDERS = setOf("|", "│", "¦")
        /** Blocos que, dentro de uma célula de tabela, não quebram a linha da tabela. */
        private val CELL_INLINE = setOf("p", "div", "span", "section", "header", "footer", "address")
        private const val INVISIBLE = "\u00AD\u200B\uFEFF\u200C\u200D\u2060"
        private const val SENTENCE_END = ".!?…\"”»"
        private const val DIALOGUE_START = "—–-\"“«"
        private val HEADINGS = setOf(Block.Kind.H1, Block.Kind.H2, Block.Kind.H3)
        private val SKIP = setOf("script", "style", "head", "title", "noscript", "math", "nav", "rt", "rp")
        private val VOID = setOf("br", "hr", "img", "meta", "link", "input", "col", "area", "base", "wbr", "source")
        private val BLOCK = setOf(
            "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "blockquote", "pre", "section",
            "article", "header", "footer", "figure", "figcaption", "table", "tr", "dd", "dt", "ul", "ol",
            "center", "aside", "main", "dl", "caption", "address", "body", "svg",
        )
    }
}

/** Pós-processamento do capítulo inteiro, onde dá pra olhar parágrafos vizinhos. */
internal object Cleanup {
    private val SCENE_BREAK = Regex("^[\\s*•·~#⁂◆◇❖✦✧○●◦_=—–-]{1,15}$")
    private const val BREAK_SYMBOLS = "*•·~#⁂◆◇❖✦✧○●◦_="
    private val TERMINAL =setOf('.', '!', '?', '…', ':', ';', '"', '”', '»', ')', '’', '\'', '—', ']')

    /** Devolve os blocos limpos e, para cada bloco original, o índice do bloco resultante. */
    fun run(input: List<Block>): Pair<List<Block>, IntArray> {
        val out = ArrayList<Block>(input.size)
        val indexMap = IntArray(input.size)
        val line = printedLineLength(input)
        var lastPiece = 0 // tamanho do último pedaço juntado ao parágrafo anterior
        var lastWasHeading = false
        for ((i, b) in input.withIndex()) {
            indexMap[i] = out.size
            if (b is Block.Para && b.kind != Block.Kind.PRE) {
                val txt = b.text.trim()
                val isSceneBreak = txt.isNotEmpty() && SCENE_BREAK.matches(txt) &&
                    (txt.any { it in BREAK_SYMBOLS } || txt.length >= 3)
                if (isSceneBreak) {
                    if (out.lastOrNull() != Block.Separator) out.add(Block.Separator) else indexMap[i] = out.lastIndex
                    continue
                }
                val fixed = fixParagraph(b)
                val prev = out.lastOrNull()
                // título de capítulo nunca gruda no texto (nem antes nem depois dele)
                val heading = isChapterHeading(fixed)
                val canMerge = prev is Block.Para && !heading && !lastWasHeading
                lastWasHeading = heading
                if (canMerge && (shouldMerge(prev as Block.Para, fixed) || brokenLine(prev, fixed, lastPiece, line))) {
                    out[out.lastIndex] = merge(prev, fixed)
                    indexMap[i] = out.lastIndex
                    lastPiece = fixed.text.trim().length
                    continue
                }
                out.add(fixed)
                lastPiece = fixed.text.trim().length
            } else {
                out.add(b)
            }
        }
        for (i in out.indices) {
            val b = out[i]
            if (b is Block.Para) out[i] = fixTinyRuns(glueStrayLetters(normalizeAlignment(b)))
        }
        return markChapterStarts(removeIndentAfterBreaks(out)) to indexMap
    }

    /**
     * Começo de capítulo no meio do arquivo (EPUBs convertidos de PDF põem o livro todo em
     * poucos arquivos): marca o título com [Block.PAGE_BREAK] para o leitor abrir página nova ali.
     * Vale para "CAPÍTULO 8", "Parte II", "Chapter 3"... e para títulos H1.
     */
    private fun markChapterStarts(blocks: List<Block>): List<Block> {
        fun looksLikeHeading(b: Block?) = (b as? Block.Para)?.let { CHAPTER_HEADING.matches(it.text.trim()) } == true
        fun isHeading(b: Block.Para) = b.kind != Block.Kind.LIST && isChapterHeading(b)
        return blocks.mapIndexed { i, b ->
            if (i == 0 || b !is Block.Para) return@mapIndexed b
            // vários "Capítulo N - ..." seguidos é um sumário escrito no texto, não começo de capítulo
            val inList = looksLikeHeading(blocks.getOrNull(i - 1)) || looksLikeHeading(blocks.getOrNull(i + 1))
            // "CAPÍTULO 8" sozinho (sem título junto) nunca é item de sumário, mesmo colado nele
            val bare = BARE_HEADING.matches(b.text.trim())
            val start = b.kind == Block.Kind.H1 || (isHeading(b) && (bare || !inList))
            if (start) b.copy(flags = b.flags or Block.PAGE_BREAK) else b
        }
    }

    private val BARE_HEADING = Regex(
        "(?iu)(cap[íi]tulo|chapter|parte|part|livro)\\s+([0-9]+|[ivxlcdm]+|um|dois|tr[êe]s|quatro|cinco|seis|sete|oito|nove|dez|primeiro|segundo|terceiro)",
    )

    /** "CAPÍTULO 8", "Parte II"... curto, sozinho no parágrafo. */
    private fun isChapterHeading(b: Block.Para) = b.text.trim().let { it.length <= 60 && CHAPTER_HEADING.matches(it) }

    private val CHAPTER_HEADING = Regex(
        "(?iu)(cap[íi]tulo|chapter|parte|part|livro)\\s+([0-9]+|[ivxlcdm]+|um|dois|tr[êe]s|quatro|cinco|seis|sete|oito|nove|dez|primeiro|segundo|terceiro)\\b.*",
    )

    /** Tipos de parágrafo que podem ser pedaços do mesmo parágrafo (alinhamento costuma vir errado em EPUB convertido). */
    private val MERGEABLE = setOf(Block.Kind.BODY, Block.Kind.CENTER, Block.Kind.RIGHT, Block.Kind.QUOTE)

    /** Palavras que nunca terminam uma frase: se o pedaço acaba nelas, o texto continua no próximo. */
    private val FUNCTION_WORDS = setOf(
        "a", "o", "as", "os", "e", "de", "do", "da", "dos", "das", "em", "no", "na", "nos", "nas", "um", "uma",
        "uns", "umas", "que", "se", "por", "para", "pra", "com", "sem", "ao", "aos", "à", "às", "pelo", "pela",
        "pelos", "pelas", "num", "numa", "seu", "sua", "seus", "suas", "meu", "minha", "nosso", "nossa", "este",
        "esta", "esse", "essa", "aquele", "aquela", "isso", "como", "mas", "ou", "nem", "quando", "onde", "porque",
        "the", "of", "and", "to", "in", "a", "an",
    )

    /**
     * Decide se [b] é continuação de [a]. Acontece em EPUBs convertidos de PDF, onde cada linha
     * (ou pedaço de linha) vira um parágrafo próprio, às vezes com alinhamento diferente.
     */
    /**
     * O último bloco de um arquivo do EPUB continua no primeiro do arquivo seguinte? (conversores
     * dividem o livro em arquivos no meio de uma frase: "...interpretassem isso como" | "uma
     * tentativa disfarçada..."). Títulos de capítulo nunca contam.
     */
    fun continuesInto(a: Block?, b: Block?): Boolean =
        a is Block.Para && b is Block.Para && !isChapterHeading(a) && !isChapterHeading(b) && shouldMerge(a, b)

    /** Junta [b] no fim de [a] (mesma regra de espaço/hífen da junção dentro de um arquivo). */
    fun join(a: Block.Para, b: Block.Para): Block.Para = merge(a, b)

    private fun shouldMerge(a: Block.Para, b: Block.Para): Boolean {
        if (a.kind !in MERGEABLE || b.kind !in MERGEABLE) return false
        val at = a.text.trimEnd()
        val bt = b.text.trimStart()
        if (at.isEmpty() || bt.isEmpty()) return false
        val last = at.last()
        // dois-pontos e ponto e vírgula às vezes só introduzem o resto da frase ("tinha uma visão
        // bastante diferente:" + "com seu argumento...")
        val softEnd = last == ':' || last == ';'
        if (!softEnd && (last in TERMINAL || !(last.isLetterOrDigit() || last == ',' || last == '-'))) return false
        // quebras com <br> (TIGHT) costumam ser versos: só junta se as linhas forem longas como prosa,
        // ou se os pedaços têm alinhamentos diferentes (sinal claro de texto picado por conversor)
        val misaligned = a.kind != b.kind || a.kind == Block.Kind.CENTER || a.kind == Block.Kind.RIGHT
        if (a.flags and Block.TIGHT != 0 && at.length < 45 && !misaligned) return false
        // depois de ":" ou ";" só continua se o próximo pedaço começa minúsculo (senão é lista/citação)
        if (softEnd) return bt.first().isLowerCase()
        // hífen no fim: palavra ou intervalo cortado ("Anselmo (c. 1033-" + "1109), padre...")
        if (last == '-') return true
        val lastWord = at.substringAfterLast(' ')
        // texto corrido que termina numa palavra minúscula, sem pontuação, foi cortado no meio da
        // frase, mesmo que o próximo pedaço comece com maiúscula ("Um dos primeiros deles foi" +
        // "Zenão de Cítio..."). Só vale para prosa de verdade, com outra frase terminada antes:
        // listas de livros e fichas técnicas ("Revisão | Fulano") também não têm ponto final.
        val cutProse = at.length >= MIN_PROSE && lastWord.first().isLowerCase() &&
            '|' !in at && NEXT_SENTENCE.containsMatchIn(at)
        return bt.first().isLowerCase() || lastWord.lowercase() in FUNCTION_WORDS || last == ',' || cutProse
    }

    /**
     * EPUB convertido de PDF em que cada linha impressa virou um parágrafo: a maioria dos
     * parágrafos tem quase o mesmo tamanho (a largura da linha). Devolve esse tamanho típico, ou 0
     * se o capítulo é prosa normal (parágrafos de tamanhos variados, muitos bem longos).
     */
    private fun printedLineLength(blocks: List<Block>): Int {
        val lengths = blocks.mapNotNull { (it as? Block.Para)?.takeIf { p -> p.kind in MERGEABLE }?.text?.trim()?.length }
            .filter { it >= 30 }.sorted()
        if (lengths.size < 30) return 0
        val typical = lengths[lengths.size * 8 / 10] // 80% das linhas cabem nisso
        val nearLine = lengths.count { it in (typical * 0.75).toInt()..(typical * 1.1).toInt() }
        return if (typical <= 140 && nearLine >= lengths.size * 0.6) typical else 0
    }

    /**
     * No livro de linhas picadas: uma linha cheia (do tamanho típico) que não termina em fim de
     * frase continua no próximo parágrafo, seja qual for a letra seguinte ("...é de William" +
     * "Shakespeare ou...", "...existência do cosmos –" + "tudo o que há").
     */
    private fun brokenLine(a: Block.Para, b: Block.Para, lastPiece: Int, line: Int): Boolean {
        if (line == 0 || a.kind !in MERGEABLE || b.kind !in MERGEABLE) return false
        val at = a.text.trimEnd()
        val bt = b.text.trimStart()
        if (at.isEmpty() || bt.isEmpty() || lastPiece < line * 0.7) return false
        val last = at.last()
        if (last == ':' || last == ';') return bt.first().isLowerCase() // antes de lista ou citação: separa
        return last !in SENTENCE_END_CHARS
    }

    /** Fim de frase de verdade (o resto, como "–", "=", "," e letras, continua na linha seguinte). */
    private const val SENTENCE_END_CHARS = ".!?…\"”»)’]"

    /** Tamanho a partir do qual um parágrafo sem ponto final é tratado como prosa cortada. */
    private const val MIN_PROSE = 60

    /** Fim de frase seguido de outra frase ("encontrar-se. Um dos..."). */
    private val NEXT_SENTENCE = Regex("[.!?…][”»\"’)]?\\s+[\"“«(]?\\p{Lu}")

    private fun merge(a: Block.Para, b: Block.Para): Block.Para {
        val runs = a.runs.toMutableList()
        val lastRun = runs.last()
        val t = lastRun.text
        val beforeHyphen = if (t.endsWith("-") && t.length > 1) t[t.length - 2] else ' '
        runs[runs.lastIndex] = when {
            // sílaba quebrada pela hifenização da página impressa: "pala-" + "vra" = "palavra"
            beforeHyphen.isLetter() -> lastRun.copy(text = t.dropLast(1))
            // intervalo de números: "1033-" + "1109" = "1033-1109" (o hífen fica, sem espaço)
            beforeHyphen.isDigit() -> lastRun
            else -> lastRun.copy(text = t + " ")
        }
        runs.addAll(b.runs)
        // o pedaço "picado" herda o tipo do texto corrido; alinhamento especial só sobrevive se ambos o tinham
        val kind = if (a.kind == b.kind) a.kind else Block.Kind.BODY
        return a.copy(runs = runs, kind = kind, flags = a.flags and Block.TIGHT.inv())
    }

    /**
     * Texto centralizado/à direita de verdade é curto (epígrafe, assinatura). Parágrafos longos
     * com esse alinhamento vieram de CSS de conversor e viram texto corrido.
     */
    private fun normalizeAlignment(p: Block.Para): Block.Para =
        if ((p.kind == Block.Kind.CENTER || p.kind == Block.Kind.RIGHT) && p.text.length > 160) p.copy(kind = Block.Kind.BODY) else p

    /** Letras que existem sozinhas como palavra em português. */
    private const val STANDALONE_LETTERS = "aeoàéóôyAEOÀÉÓÔY"

    /**
     * Cola letras soltas na palavra anterior: "toda s as situações" -> "todas as situações".
     * Acontece quando o conversor partiu a palavra em dois elementos.
     */
    private fun glueStrayLetters(p: Block.Para): Block.Para {
        val text = p.text
        val toDelete = ArrayList<Int>()
        for (m in STRAY_LETTER.findAll(text)) {
            val letter = m.groupValues[2][0]
            if (letter !in STANDALONE_LETTERS) toDelete += m.groups[2]!!.range.first - 1 // o espaço antes da letra
        }
        if (toDelete.isEmpty()) return p
        val drop = toDelete.toHashSet()
        var pos = 0
        val runs = p.runs.map { r ->
            val sb = StringBuilder()
            for (c in r.text) {
                if (pos !in drop) sb.append(c)
                pos++
            }
            r.copy(text = sb.toString())
        }.filter { it.text.isNotEmpty() }
        return p.copy(runs = runs)
    }

    /**
     * Um pedaço de 1 ou 2 letras grudado no fim de uma palavra com estilo diferente ("toda" + itálico "s")
     * é sobra de conversão: herda o estilo da palavra.
     */
    private fun fixTinyRuns(p: Block.Para): Block.Para {
        if (p.runs.size < 2) return p
        val runs = p.runs.toMutableList()
        for (i in 1 until runs.size) {
            val prev = runs[i - 1].text
            val cur = runs[i].text
            val tiny = cur.length <= 2 && cur.all { it.isLetter() }
            val glued = prev.isNotEmpty() && prev.last().isLetter()
            val nextOk = i + 1 >= runs.size || runs[i + 1].text.firstOrNull()?.isLetter() != true
            if (tiny && glued && nextOk && runs[i].style != runs[i - 1].style) runs[i] = runs[i].copy(style = runs[i - 1].style)
        }
        // junta trechos vizinhos que ficaram com o mesmo estilo
        val merged = ArrayList<Run>()
        for (r in runs) {
            val last = merged.lastOrNull()
            if (last != null && last.style == r.style) merged[merged.lastIndex] = last.copy(text = last.text + r.text) else merged += r
        }
        return p.copy(runs = merged)
    }

    // compiladas uma vez: rodam em todo parágrafo do livro
    private val DIALOG_DASH = Regex("^(?:--|[-–−])\\s*(?=\\S)")
    private val MULTI_SPACE = Regex(" {2,}")
    private val SPACE_BEFORE_PUNCT = Regex(" +([,.;:!?…%)\\]])")
    private val SPACE_AFTER_OPEN = Regex("([(\\[]) +")
    private val STRAIGHT_APOSTROPHE = Regex("(?<=\\p{L})'(?=\\p{L})")

    private val STRAY_LETTER = Regex("(\\p{L}{2,}) (\\p{Ll})(?=[\\s,.;:!?…]|$)")

    private fun fixParagraph(p: Block.Para): Block.Para {
        val runs = p.runs.mapIndexed { i, r -> r.copy(text = fixSpacing(r.text, isFirst = i == 0)) }.toMutableList()
        // travessão de diálogo no começo do parágrafo
        if (runs.isNotEmpty()) {
            val first = runs[0].text
            val dialog = DIALOG_DASH.find(first)
            if (dialog != null && p.kind == Block.Kind.BODY) {
                runs[0] = runs[0].copy(text = "— " + first.substring(dialog.range.last + 1))
            }
        }
        // sobra de células de tabela ("A | B |")
        val last = runs.lastIndex
        if (last >= 0 && runs[last].text.endsWith("|")) runs[last] = runs[last].copy(text = runs[last].text.trimEnd('|', ' '))
        val curly = curlyQuotes(runs.filter { it.text.isNotEmpty() }.toMutableList())
        return p.copy(runs = curly)
    }

    private fun fixSpacing(s: String, isFirst: Boolean): String {
        var t = s.replace(MULTI_SPACE, " ")
            .replace(SPACE_BEFORE_PUNCT, "$1")
            .replace(SPACE_AFTER_OPEN, "$1")
            .replace("--", "—")
            .replace("...", "…")
        // apóstrofo reto entre letras vira tipográfico (d'água -> d’água)
        t = t.replace(STRAIGHT_APOSTROPHE, "’")
        if (isFirst) t = t.trimStart()
        return t
    }

    /** Troca aspas retas por curvas alternando abre/fecha ao longo do parágrafo. */
    private fun curlyQuotes(runs: MutableList<Run>): MutableList<Run> {
        val total = runs.sumOf { r -> r.text.count { it == '"' } }
        if (total == 0 || total % 2 != 0) return runs
        var open = true
        return runs.map { r ->
            if ('"' !in r.text) r else {
                val sb = StringBuilder(r.text.length)
                for (c in r.text) {
                    if (c == '"') { sb.append(if (open) '“' else '”'); open = !open } else sb.append(c)
                }
                r.copy(text = sb.toString())
            }
        }.toMutableList()
    }

    private fun removeIndentAfterBreaks(list: MutableList<Block>): List<Block> {
        var afterBreak = true
        for (i in list.indices) {
            val b = list[i]
            if (b is Block.Para) {
                if (b.kind == Block.Kind.BODY && afterBreak) list[i] = b.copy(flags = b.flags or Block.NO_INDENT)
                afterBreak = b.kind in setOf(Block.Kind.H1, Block.Kind.H2, Block.Kind.H3, Block.Kind.CENTER)
            } else {
                afterBreak = true
            }
        }
        return list
    }
}
