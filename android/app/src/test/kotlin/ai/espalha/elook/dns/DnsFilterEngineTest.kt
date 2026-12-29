package ai.espalha.elook.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsFilterEngineTest {
    @Test
    fun `normaliza maiusculas, ponto final e IDN`() {
        assertEquals("doubleclick.net", DnsFilterEngine.normalizeDomain("DoubleClick.NET."))
        assertEquals("xn--caf-dma.com", DnsFilterEngine.normalizeDomain("café.com"))
        assertEquals("", DnsFilterEngine.normalizeDomain("  .  "))
    }

    @Test
    fun `bloqueia dominio exato e subdominios`() {
        val engine = DnsFilterEngine(
            listOf(FilterRule("ads.exemplo.com", RuleMatchType.SUBDOMAIN)),
        )
        assertTrue(engine.evaluate("ads.exemplo.com").blocked)
        assertTrue(engine.evaluate("a.b.ads.exemplo.com").blocked)
        assertFalse(engine.evaluate("exemplo.com").blocked)
        assertFalse(engine.evaluate("notads.exemplo.com").blocked)
    }

    @Test
    fun `regra exata nao atinge subdominios`() {
        val engine = DnsFilterEngine(
            listOf(FilterRule("ads.exemplo.com", RuleMatchType.EXACT)),
        )
        assertTrue(engine.evaluate("ads.exemplo.com").blocked)
        assertFalse(engine.evaluate("a.ads.exemplo.com").blocked)
    }

    @Test
    fun `allowlist tem precedencia sobre bloqueio`() {
        val engine = DnsFilterEngine(
            listOf(
                FilterRule("exemplo.com", RuleMatchType.SUBDOMAIN, isAllowed = false),
                FilterRule("api.exemplo.com", RuleMatchType.SUBDOMAIN, isAllowed = true),
            ),
        )
        assertTrue(engine.evaluate("banner.exemplo.com").blocked)
        val decision = engine.evaluate("api.exemplo.com")
        assertFalse(decision.blocked)
        assertEquals("api.exemplo.com", decision.rule?.domain)
    }

    @Test
    fun `wildcard funciona por rotulo`() {
        val engine = DnsFilterEngine(
            listOf(FilterRule("*.ads.exemplo.com", RuleMatchType.WILDCARD)),
        )
        assertTrue(engine.evaluate("a.ads.exemplo.com").blocked)
        assertFalse(engine.evaluate("a.b.ads.exemplo.com").blocked)
        assertFalse(engine.evaluate("ads.exemplo.com").blocked)
    }

    @Test
    fun `regras desabilitadas sao ignoradas e substituicao eh atomica`() {
        val engine = DnsFilterEngine(
            listOf(FilterRule("doubleclick.net", enabled = false)),
        )
        assertFalse(engine.evaluate("doubleclick.net").blocked)

        engine.replaceRules(listOf(FilterRule("doubleclick.net")))
        assertTrue(engine.evaluate("doubleclick.net").blocked)
        assertNull(engine.evaluate("example.com").rule)
    }

    @Test
    fun `regra exata nao bloqueia dominio pai nem outros subdominios`() {
        val engine = DnsFilterEngine(
            listOf(FilterRule("ads.exemplo.com", RuleMatchType.EXACT)),
        )
        assertTrue(engine.evaluate("ads.exemplo.com").blocked)
        assertFalse(engine.evaluate("a.ads.exemplo.com").blocked)
        assertFalse(engine.evaluate("exemplo.com").blocked)
    }

    @Test
    fun `regra mais profunda vence e allowlist nao e atropelada por regra rasa`() {
        val engine = DnsFilterEngine(
            listOf(
                FilterRule("exemplo.com", RuleMatchType.SUBDOMAIN),
                FilterRule("api.exemplo.com", RuleMatchType.SUBDOMAIN, isAllowed = true),
                FilterRule("ads.api.exemplo.com", RuleMatchType.SUBDOMAIN),
            ),
        )
        assertTrue(engine.evaluate("banner.exemplo.com").blocked)
        assertFalse(engine.evaluate("api.exemplo.com").blocked)
        assertTrue(engine.evaluate("ads.api.exemplo.com").blocked)
    }

    @Test
    fun `index responde rapido com lista do tamanho da StevenBlack`() {
        val rules = (0 until 85_000).map { FilterRule("domain$it.ads.example.net", id = it.toLong()) }
        val engine = DnsFilterEngine(rules)
        assertEquals(85_000, engine.ruleCount())

        val started = System.nanoTime()
        val blocked = engine.evaluate("sub.domain4242.ads.example.net")
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue(blocked.blocked)
        assertEquals(4242L, blocked.rule?.id)
        assertTrue("Consulta levou ${elapsedMs}ms", elapsedMs < 200)
        assertFalse(engine.evaluate("example.com").blocked)
    }

    @Test
    fun `lista inicial de teste bloqueia dominios conhecidos`() {
        val engine = DnsFilterEngine(DnsFilterEngine.initialTestRules())
        assertTrue(engine.evaluate("googleads.g.doubleclick.net").blocked)
        assertTrue(engine.evaluate("pagead2.googlesyndication.com").blocked)
        assertFalse(engine.evaluate("example.com").blocked)
    }
}
