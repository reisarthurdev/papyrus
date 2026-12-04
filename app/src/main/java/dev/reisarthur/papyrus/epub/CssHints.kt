package dev.reisarthur.papyrus.epub

/**
 * Lê só o que importa do CSS do livro: quais classes são itálico, negrito,
 * centralizadas, alinhadas à direita ou versalete. O resto do CSS é ignorado
 * de propósito: a tipografia é sempre a do app (Literata, margens, espaçamento).
 */
class CssHints {
    private val italic = HashSet<String>()
    private val bold = HashSet<String>()
    private val center = HashSet<String>()
    private val right = HashSet<String>()
    private val smallCaps = HashSet<String>()
    /** Classes que transformam um bloco (p, div…) em elemento de linha (display: inline…). */
    private val inline = HashSet<String>()

    fun addStylesheet(css: String) {
        val clean = css.replace(COMMENT, "")
        RULE.findAll(clean).forEach { m ->
            val decl = m.groupValues[2].lowercase()
            val classes = m.groupValues[1].split(',').mapNotNull { sel ->
                // aceita ".x", "p.x", "span.x" (o último seletor simples de cada lista)
                sel.trim().split(SPACES).lastOrNull()?.substringAfter('.', "")?.takeIf { it.isNotEmpty() }
            }
            if (classes.isEmpty()) return@forEach
            if (decl.contains("italic") || decl.contains("oblique")) italic += classes
            if (BOLD_DECL.containsMatchIn(decl)) bold += classes
            if (ALIGN_CENTER.containsMatchIn(decl)) center += classes
            if (ALIGN_RIGHT.containsMatchIn(decl)) right += classes
            if (decl.contains("small-caps")) smallCaps += classes
            if (INLINE_DISPLAY.containsMatchIn(decl)) inline += classes
        }
    }

    /** Estilo inline (bits de [Style]) para um elemento. */
    fun inlineStyle(classAttr: String?, styleAttr: String?): Int {
        var s = 0
        classAttr?.split(SPACES)?.forEach { c ->
            if (c in italic) s = s or Style.ITALIC
            if (c in bold) s = s or Style.BOLD
            if (c in smallCaps) s = s or Style.SMALL_CAPS
        }
        styleAttr?.lowercase()?.let { st ->
            if (st.contains("italic")) s = s or Style.ITALIC
            if (BOLD_DECL.containsMatchIn(st)) s = s or Style.BOLD
            if (st.contains("small-caps")) s = s or Style.SMALL_CAPS
        }
        return s
    }

    /**
     * Bloco que o CSS do livro põe na mesma linha do texto vizinho: créditos e fichas técnicas
     * costumam ser "<p>Composição</p><p>|</p><p>Fulano</p>" com display: inline, para ficarem
     * "Composição | Fulano". Sem isso, cada pedaço virava um parágrafo próprio.
     */
    fun isInline(classAttr: String?, styleAttr: String?): Boolean =
        styleAttr?.lowercase()?.let { INLINE_DISPLAY.containsMatchIn(it) } == true ||
            classAttr?.split(SPACES)?.any { it in inline } == true

    /** Alinhamento indicado por classe, atributo align ou style. */
    fun alignment(classAttr: String?, styleAttr: String?, alignAttr: String?): Block.Kind? {
        val st = styleAttr?.lowercase().orEmpty()
        val al = alignAttr?.lowercase().orEmpty()
        val classes = classAttr?.split(SPACES).orEmpty()
        return when {
            al == "center" || ALIGN_CENTER.containsMatchIn(st) || classes.any { it in center } -> Block.Kind.CENTER
            al == "right" || ALIGN_RIGHT.containsMatchIn(st) || classes.any { it in right } -> Block.Kind.RIGHT
            else -> null
        }
    }

    private companion object {
        val COMMENT = Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL)
        /** Separa as classes de class="a b": compilada uma vez, roda em todo elemento do livro. */
        val SPACES = Regex("\\s+")
        val RULE = Regex("([^{}@]+)\\{([^}]*)\\}")
        // precisa ser exatamente text-align: (evita "background-position: center" etc.)
        val ALIGN_CENTER = Regex("text-align\\s*:\\s*center")
        val ALIGN_RIGHT = Regex("text-align\\s*:\\s*(right|end)")
        val BOLD_DECL = Regex("font-weight\\s*:\\s*(bold|bolder|[6-9]00)")
        // (float fica de fora: é usado em caixas laterais, que continuam sendo parágrafos)
        val INLINE_DISPLAY = Regex("display\\s*:\\s*(inline|inline-block|table-cell)\\b")
    }
}
