package dev.reisarthur.papyrus.data

import android.content.Context
import android.content.SharedPreferences
import dev.reisarthur.papyrus.ui.ReaderTheme

/** Preferências do usuário, com valores padrão razoáveis. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.getSharedPreferences("papyrus", Context.MODE_PRIVATE)
    }

    /** Pasta escolhida pelo usuário (URI da árvore do SAF). */
    var libraryTreeUri: String?
        get() = sp.getString("tree", null)
        set(v) = sp.edit().putString("tree", v).apply()

    /** Tema das telas do app (não do leitor): seguir o sistema, sempre claro ou sempre escuro. */
    enum class AppTheme { SYSTEM, LIGHT, DARK }

    var appTheme: AppTheme
        get() = AppTheme.entries.getOrElse(sp.getInt("appTheme", 0)) { AppTheme.SYSTEM }
        set(v) = sp.edit().putInt("appTheme", v.ordinal).apply()

    /** Cores do papel de parede (Material You, Android 12+); desligado = paleta fixa do app. */
    var dynamicColors: Boolean
        get() = sp.getBoolean("dynamicColors", true)
        set(v) = sp.edit().putBoolean("dynamicColors", v).apply()

    /** Ordem da lista "Todos os livros". */
    enum class LibrarySort(val label: String) {
        RECENT("Lidos por último"), ADDED("Adicionados por último"), TITLE("Título (A–Z)"),
        AUTHOR("Autor (A–Z)"), PROGRESS("Progresso"),
    }

    var librarySort: LibrarySort
        get() = LibrarySort.entries.getOrElse(sp.getInt("librarySort", 0)) { LibrarySort.RECENT }
        set(v) = sp.edit().putInt("librarySort", v.ordinal).apply()

    /** Filtro de formato da lista ("" = todos; senão o nome do formato: EPUB, PDF, TXT). */
    var libraryFormat: String
        get() = sp.getString("libraryFormat", "") ?: ""
        set(v) = sp.edit().putString("libraryFormat", v).apply()

    /** Todas as preferências, para a exportação (sem a pasta: ela só vale neste aparelho). */
    fun exportable(): Map<String, Any?> = sp.all.filterKeys { it != "tree" }

    /** Livro aberto no leitor agora (-1 = nenhum). O tema é lembrado por livro. */
    var openBookId: Long = -1

    /**
     * Tema do livro aberto: cada livro lembra o seu (um pode ficar claro e outro escuro).
     * Livro que nunca teve tema escolhido usa o último tema escolhido em qualquer livro.
     */
    var theme: ReaderTheme
        get() {
            val default = sp.getInt("theme", ReaderTheme.DARK.ordinal)
            val ordinal = if (openBookId < 0) default else sp.getInt("theme_$openBookId", default)
            return ReaderTheme.entries.getOrElse(ordinal) { ReaderTheme.DARK }
        }
        set(v) {
            val e = sp.edit().putInt("theme", v.ordinal)
            if (openBookId >= 0) e.putInt("theme_$openBookId", v.ordinal)
            e.apply()
        }

    /** Livro excluído: esquece o tema dele. */
    fun forgetBook(id: Long) = sp.edit().remove("theme_$id").apply()

    /** Tamanho da fonte do EPUB em sp. */
    var fontSize: Float
        get() = sp.getFloat("fontSize", 19f)
        set(v) = sp.edit().putFloat("fontSize", v.coerceIn(MIN_FONT, MAX_FONT)).apply()

    var lineSpacing: Float
        get() = sp.getFloat("lineSpacing", 1.45f)
        set(v) = sp.edit().putFloat("lineSpacing", v).apply()

    /** Margem lateral em dp. */
    var margin: Int
        get() = sp.getInt("margin", 24)
        set(v) = sp.edit().putInt("margin", v).apply()

    /** Inverte as cores do PDF quando o tema escuro está ativo. */
    var pdfDarkInvert: Boolean
        get() = sp.getBoolean("pdfInvert", true)
        set(v) = sp.edit().putBoolean("pdfInvert", v).apply()

    /** Zoom consolidado do PDF: 1.0, 1.25, 1.5, 1.75 ou 2.0. */
    /**
     * Tamanho da área de leitura na última vez que um livro foi aberto (largura, altura, recortes
     * de cima e de baixo). Com isso a importação já deixa o livro paginado: abrir fica instantâneo.
     */
    var readerGeometry: IntArray?
        get() = sp.getString("readerGeometry", null)?.split(',')?.mapNotNull { it.toIntOrNull() }
            ?.takeIf { it.size == 4 }?.toIntArray()
        set(v) = sp.edit().putString("readerGeometry", v?.joinToString(",")).apply()

    var lastHighlightColor: Int
        get() = sp.getInt("hlColor", 0)
        set(v) = sp.edit().putInt("hlColor", v).apply()

    const val MIN_FONT = 12f
    const val MAX_FONT = 40f
}
