package br.com.elook.dns

import java.net.IDN
import java.util.Locale
import java.util.regex.Pattern

enum class RuleMatchType { EXACT, SUBDOMAIN, WILDCARD }

data class FilterRule(
    val domain: String,
    val matchType: RuleMatchType = RuleMatchType.SUBDOMAIN,
    val isAllowed: Boolean = false,
    val enabled: Boolean = true,
)

data class FilterDecision(
    val blocked: Boolean,
    val rule: FilterRule? = null,
)

/// Motor de casamento de domínios em memória, atualizável sem reiniciar a VPN.
///
/// Precedência (mais específico vence; em empate, allowlist vence):
///   1. EXACT
///   2. SUBDOMAIN (cobre o domínio e todos os subdomínios)
///   3. WILDCARD (padrão com `*` por rótulo)
class DnsFilterEngine(initialRules: List<FilterRule> = emptyList()) {
    @Volatile
    private var compiled: List<CompiledRule> = compile(initialRules)

    fun replaceRules(rules: List<FilterRule>) {
        compiled = compile(rules)
    }

    fun ruleCount(): Int = compiled.size

    fun evaluate(rawDomain: String): FilterDecision {
        val domain = normalizeDomain(rawDomain)
        if (domain.isEmpty()) return FilterDecision(blocked = false)

        var bestScore = -1
        var bestRule: FilterRule? = null

        for (entry in compiled) {
            val specificity = entry.specificityFor(domain) ?: continue
            // Empate: allowlist tem prioridade sobre bloqueio.
            val beatsBest = specificity > bestScore ||
                (specificity == bestScore && entry.rule.isAllowed && bestRule?.isAllowed != true)
            if (beatsBest) {
                bestScore = specificity
                bestRule = entry.rule
            }
        }

        return FilterDecision(blocked = bestRule?.isAllowed == false, rule = bestRule)
    }

    private data class CompiledRule(
        val rule: FilterRule,
        val pattern: Pattern? = null,
    ) {
        fun specificityFor(domain: String): Int? = when (rule.matchType) {
            RuleMatchType.EXACT ->
                if (domain == rule.domain) 3_000_000 + rule.domain.length else null

            RuleMatchType.SUBDOMAIN ->
                if (domain == rule.domain || domain.endsWith(".${rule.domain}")) {
                    2_000_000 + rule.domain.length
                } else {
                    null
                }

            RuleMatchType.WILDCARD ->
                if (pattern != null && pattern.matcher(domain).matches()) {
                    1_000_000 + rule.domain.length
                } else {
                    null
                }
        }
    }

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

        private fun compile(rules: List<FilterRule>): List<CompiledRule> {
            return rules.filter { it.enabled }.map { rule ->
                val normalized = normalizeDomain(rule.domain)
                val fixed = rule.copy(domain = normalized)
                val pattern = if (fixed.matchType == RuleMatchType.WILDCARD) {
                    Pattern.compile(wildcardToRegex(normalized))
                } else {
                    null
                }
                CompiledRule(fixed, pattern)
            }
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

        /// Lista mínima de domínios de propaganda/telemetria para validação da Fase 1.
        /// A Fase 2 substitui esta lista pela base versionada carregada do APK/Room.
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
