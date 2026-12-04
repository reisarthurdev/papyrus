package dev.reisarthur.papyrus.dict

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** O dicionário embutido responde (palavra exata e forma flexionada). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DictionaryTest {
    @Test
    fun encontraVerbetes() {
        val d = Dictionary(RuntimeEnvironment.getApplication())
        for (w in listOf("imoral", "coragem", "Sócrates", "pensavam")) {
            val r = d.lookup(w)
            println("$w -> ${r.entries.size} ${r.entries.firstOrNull()?.headword} ${r.entries.firstOrNull()?.definitionHtml?.take(60)}")
        }
        assertTrue(d.lookup("imoral").entries.isNotEmpty())
        assertTrue(d.lookup("pensavam").entries.isNotEmpty()) // via lematizador
    }

    @Test
    fun palavrasForaDaGrafiaExata() {
        val d = Dictionary(RuntimeEnvironment.getApplication())
        fun check(word: String, kind: Relation.Kind?, base: String, kinds: Set<Relation.Kind?> = setOf(kind)) {
            val r = d.lookup(word)
            println("$word -> ${r.relation} ${r.entries.firstOrNull()?.headword} (${r.entries.firstOrNull()?.source})")
            assertTrue("$word sem definição", r.entries.isNotEmpty())
            assertTrue("$word: ${r.relation?.kind}", r.relation?.kind in kinds)
            assertTrue("$word -> ${r.entries.first().headword}", dev.reisarthur.papyrus.util.TextUtil.foldKey(r.entries.first().headword).startsWith(base))
        }
        check("xogum", null, "xogum")                                     // Wikcionário
        check("alume", Relation.Kind.VARIANT, "alum", setOf(Relation.Kind.VARIANT, null)) // o Wikcionário pode ter "alume"
        check("autoimolação", Relation.Kind.PREFIX, "", setOf(Relation.Kind.PREFIX, null))
        // "iconoclástico" (Wikcionário, flexão) ou "iconoclasta" (derivação): os dois servem
        check("iconoclástica", Relation.Kind.DERIVED, "iconocl", setOf(Relation.Kind.DERIVED, Relation.Kind.INFLECTION))
        check("inococlástica", Relation.Kind.SUGGESTION, "iconocl")  // erro de digitação
        check("casas", Relation.Kind.INFLECTION, "casa")                   // flexão continua indo ao verbete base
    }

    @Test
    fun distanciaDeEdicao() {
        assertEquals(1, Morphology.distance("casa", "caas", 2))   // letras vizinhas trocadas
        assertEquals(2, Morphology.distance("inococlasta", "iconoclasta", 2))
        assertEquals(3, Morphology.distance("abcdef", "uvwxyz", 2)) // passou do limite
    }

    @Test
    fun definicaoCurtaUmaAcepcaoPorLinhaComPonto() {
        val d = Dictionary(RuntimeEnvironment.getApplication())
        for (w in listOf("casa", "xogum", "cerimónia", "coragem", "harmonia")) {
            val text = Definitions.lookup(d, w).toString()
            println("$w => ${text.replace("\n", " | ")}")
            val lines = text.substringAfter(" — ").split("\n")
            assertTrue("$w: $text", lines.all { it.isNotEmpty() && it.last() in ".!?…" })
            assertTrue("$w: $text", lines.none { it.startsWith("(V.") || it.startsWith("O mesmo que") })
        }
        assertTrue(Definitions.lookup(d, "casa").toString().contains("\n")) // várias acepções, várias linhas
        assertEquals("(História) Chefe militar.", Definitions.asSentence("(História) chefe militar;"))
    }

    /** Palavra que não existe percorre todas as etapas: tem de continuar rápida. */
    @Test
    fun palavraInexistenteNaoDemora() {
        val d = Dictionary(RuntimeEnvironment.getApplication())
        d.lookup("casa") // abre os dicionários fora da medição
        for (w in listOf("okakura", "contraxyzwq", "inococlástica", "autoimolação")) {
            val t = System.nanoTime()
            d.lookup(w)
            val ms = (System.nanoTime() - t) / 1_000_000
            println("tempo $w: $ms ms")
            assertTrue("$w levou $ms ms", ms < 1500)
        }
    }
}
