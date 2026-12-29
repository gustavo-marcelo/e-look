package ai.espalha.elook.data

/// Resultado da importação de uma lista em formato `hosts` (ou domínio por linha).
data class ImportResult(
    val domains: List<String>,
    val skipped: Int,
)

/// Parser/validador de listas `hosts` e domínio-por-linha.
///
/// Aceita linhas `0.0.0.0 dominio.com`, `127.0.0.1 a.com b.com`, comentários `#`
/// e domínios puros. Rejeita IPs literais, nomes reservados, curingas fora de
/// contexto e rótulos inválidos; deduplica mantendo a ordem de aparição.
object BlocklistImporter {
    const val BUILTIN_VERSION = "stevenblack-unified-v1"
    const val BUILTIN_ASSET = "blocklist/hosts-stevenblack.txt"

    private val RESERVED_NAMES = setOf(
        "localhost",
        "localhost.localdomain",
        "local",
        "broadcasthost",
        "ip6-localhost",
        "ip6-loopback",
        "ip6-localnet",
        "ip6-mcastprefix",
        "ip6-allnodes",
        "ip6-allrouters",
        "ip6-allhosts",
    )

    private val LABEL = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")
    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    fun parse(content: String, fromHostsFile: Boolean = false): ImportResult {
        val seen = LinkedHashSet<String>()
        var skipped = 0

        content.lineSequence().forEach { rawLine ->
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach

            val tokens = line.split(Regex("\\s+"))
            var candidates = tokens
            if (fromHostsFile) {
                // Primeiro token é o IP de destino; ignora entradas de mapeamento
                // que não sejam bloqueio (ex.: 127.0.0.1 localhost, ::1 ...).
                val ip = tokens.first()
                if (!isBlockingAddress(ip)) {
                    skipped += tokens.size - 1
                    return@forEach
                }
                candidates = tokens.drop(1)
            }

            for (token in candidates) {
                val normalized = normalize(token)
                if (normalized != null && seen.add(normalized)) {
                    // válido
                } else {
                    skipped++
                }
            }
        }
        return ImportResult(seen.toList(), skipped)
    }

    /// Normaliza um domínio para armazenamento; retorna null se inválido.
    fun normalize(raw: String): String? {
        val candidate = ai.espalha.elook.dns.DnsFilterEngine.normalizeDomain(raw)
        if (candidate.isEmpty() || candidate.length > 253) return null
        if (candidate in RESERVED_NAMES) return null
        if (IPV4.matches(candidate)) return null
        if (candidate.contains(':')) return null // IPv6 literal
        if (candidate.contains('*') || candidate.contains('_')) return null
        val labels = candidate.split('.')
        if (labels.size < 2) return null // exige pelo menos um ponto (domínio qualificado)
        if (labels.any { !LABEL.matches(it) }) return null
        return candidate
    }

    private fun isBlockingAddress(ip: String): Boolean =
        ip == "0.0.0.0" || ip == "127.0.0.1" || ip == "::1" || ip == "::"
}
