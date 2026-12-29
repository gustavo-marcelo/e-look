package ai.espalha.elook.dns

import java.net.IDN
import java.util.Locale
import java.util.regex.Pattern

enum class RuleMatchType { EXACT, SUBDOMAIN, WILDCARD }

data class FilterRule(
    val domain: String,
    val matchType: RuleMatchType = RuleMatchType.SUBDOMAIN,
    val isAllowed: Boolean = false,
    val enabled: Boolean = true,
    val id: Long? = null,
    val category: String = "",
)

data class FilterDecision(
    val blocked: Boolean,
    val rule: FilterRule? = null,
)

/// Motor de casamento de domínios indexado em memória, atualizável sem reiniciar a VPN.
///
/// Suporta dezenas de milhares de regras (ex.: lista StevenBlack ~85k domínios)
/// com busca O(rótulos do domínio) via mapas de sufixo, sem varredura linear.
///
/// Precedência: regra mais específica (mais profunda) vence; no mesmo domínio,
/// EXACT > SUBDOMAIN > WILDCARD e allowlist > bloqueio.
class DnsFilterEngine(initialRules: List<FilterRule> = emptyList()) {
    @Volatile
    private var index: RuleIndex = RuleIndex(initialRules)

    fun replaceRules(rules: List<FilterRule>) {
        index = RuleIndex(rules)
    }

    fun ruleCount(): Int = index.size

    fun evaluate(rawDomain: String): FilterDecision {
        val domain = normalizeDomain(rawDomain)
        if (domain.isEmpty()) return FilterDecision(blocked = false)
        return index.evaluate(domain)
    }

    private class RuleIndex(rules: List<FilterRule>) {
        private val exact = HashMap<String, CompiledRule>()
        private val suffix = HashMap<String, CompiledRule>()
        private val wildcards = ArrayList<CompiledRule>()

        val size: Int
            get() = exact.size + suffix.size + wildcards.size

        init {
            for (rule in rules) {
                if (!rule.enabled) continue
                val normalized = normalizeDomain(rule.domain)
                if (normalized.isEmpty()) continue
                val compiled = CompiledRule(rule.copy(domain = normalized))
                when (rule.matchType) {
                    RuleMatchType.EXACT -> putPreferringAllow(exact, normalized, compiled)
                    RuleMatchType.SUBDOMAIN -> putPreferringAllow(suffix, normalized, compiled)
                    RuleMatchType.WILDCARD -> {
                        compiled.pattern = Pattern.compile(wildcardToRegex(normalized))
                        wildcards.add(compiled)
                    }
                }
            }
        }

        fun evaluate(domain: String): FilterDecision {
            var candidate: String? = domain
            var isFullDomain = true
            while (candidate != null) {
                val exactMatch = if (isFullDomain) exact[candidate] else null
                val suffixMatch = suffix[candidate]
                val best = chooseBest(exactMatch, suffixMatch)
                if (best != null) {
                    return FilterDecision(blocked = !best.rule.isAllowed, rule = best.rule)
                }
                val dot = candidate.indexOf('.')
                candidate = if (dot >= 0) candidate.substring(dot + 1) else null
                isFullDomain = false
            }

            var bestWildcard: CompiledRule? = null
            for (entry in wildcards) {
                if (entry.pattern?.matcher(domain)?.matches() != true) continue
                bestWildcard = chooseBest(bestWildcard, entry)
            }
            return if (bestWildcard != null) {
                FilterDecision(blocked = !bestWildcard.rule.isAllowed, rule = bestWildcard.rule)
            } else {
                FilterDecision(blocked = false)
            }
        }

        private fun chooseBest(a: CompiledRule?, b: CompiledRule?): CompiledRule? {
            if (a == null) return b
            if (b == null) return a
            return when {
                a.rule.isAllowed != b.rule.isAllowed -> if (a.rule.isAllowed) a else b
                a.rule.domain.length >= b.rule.domain.length -> a
                else -> b
            }
        }

        private fun putPreferringAllow(
            map: MutableMap<String, CompiledRule>,
            key: String,
            value: CompiledRule,
        ) {
            val existing = map[key]
            if (existing == null || (value.rule.isAllowed && !existing.rule.isAllowed)) {
                map[key] = value
            }
        }
    }

    private class CompiledRule(
        val rule: FilterRule,
        var pattern: Pattern? = null,
    )

    companion object {
        /// Normaliza para ASCII (IDNA/Punycode), minúsculas e sem ponto final.
        fun normalizeDomain(input: String): String {
            val trimmed = input.trim().trimEnd('.').lowercase(Locale.ROOT)
            if (trimmed.isEmpty()) return ""
            val ascii = runCatching {
                IDN.toASCII(trimmed, IDN.ALLOW_UNASSIGNED)
            }.getOrDefault(trimmed)
            return ascii.lowercase(Locale.ROOT)
        }

        private fun wildcardToRegex(domain: String): String {
            val builder = StringBuilder("^")
            var i = 0
            while (i < domain.length) {
                when (domain[i]) {
                    '*' -> {
                        if (i + 1 < domain.length && domain[i + 1] == '*') {
                            builder.append(".*")
                            i += 2
                        } else {
                            builder.append("[^.]+")
                            i++
                        }
                    }
                    '.' -> {
                        builder.append("\\.")
                        i++
                    }
                    else -> {
                        builder.append(Pattern.quote(domain[i].toString()))
                        i++
                    }
                }
            }
            return builder.append('$').toString()
        }

        /// Regras mínimas para validação da Fase 1; a Fase 2 carrega a lista StevenBlack do Room.
        fun initialTestRules(): List<FilterRule> = listOf(
            "doubleclick.net",
            "googlesyndication.com",
            "googletagservices.com",
            "google-analytics.com",
            "googletagmanager.com",
            "adservice.google.com",
            "adnxs.com",
            "scorecardresearch.com",
            "taboola.com",
            "outbrain.com",
            "facebook.net",
        ).map { FilterRule(it) }
    }
}
