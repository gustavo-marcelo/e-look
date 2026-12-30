package ai.espalha.elook.data

import android.content.Context
import androidx.room.withTransaction
import ai.espalha.elook.BlocklistInfo
import ai.espalha.elook.DomainPage
import ai.espalha.elook.DomainQuery
import ai.espalha.elook.DomainRuleDto
import ai.espalha.elook.DomainMatchType
import ai.espalha.elook.DomainSource
import ai.espalha.elook.LogFilter
import ai.espalha.elook.dns.DnsFilterEngine
import ai.espalha.elook.dns.FilterRule
import ai.espalha.elook.dns.RuleMatchType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.CopyOnWriteArrayList

/// Repositório único do app (UI e VpnService compartilham a mesma instância).
object ElookRepository {
    const val SOURCE_BUILTIN = "BUILTIN"
    const val SOURCE_API = "API"
    const val SOURCE_USER = "USER"
    const val SOURCE_IMPORTED = "IMPORTED"
    private const val REMOTE_VERSION_PREFIX = "remote:"

    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val rulesListeners = CopyOnWriteArrayList<() -> Unit>()
    private val seedMutex = Mutex()

    @Volatile
    private var seeded = false

    fun attach(context: Context) {
        appContext = context.applicationContext
        scope.launch { ensureBuiltinSeeded() }
    }

    fun addRulesListener(listener: () -> Unit) {
        rulesListeners.add(listener)
    }

    fun removeRulesListener(listener: () -> Unit) {
        rulesListeners.remove(listener)
    }

    private fun notifyRulesChanged() {
        for (listener in rulesListeners) {
            scope.launch { runCatching { listener() } }
        }
    }

    private fun db(): ElookDatabase = ElookDatabase.getInstance(appContext)
    private fun prefs(): Preferences = Preferences(appContext)

    /// Carrega a lista StevenBlack embutida na primeira execução ou quando a versão muda.
    suspend fun ensureBuiltinSeeded() = seedMutex.withLock {
        val currentVersion = prefs().builtinListVersion
        if (
            currentVersion == BlocklistImporter.BUILTIN_VERSION ||
            currentVersion?.startsWith(REMOTE_VERSION_PREFIX) == true
        ) {
            seeded = true
            return@withLock
        }
        val content = appContext.assets.open(BlocklistImporter.BUILTIN_ASSET)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        val imported = BlocklistImporter.parse(content, fromHostsFile = true)
        val now = System.currentTimeMillis()

        withContext(Dispatchers.IO) {
            db().withTransaction {
                db().domainRules().deleteBySource(SOURCE_BUILTIN)
                for (chunk in imported.domains.chunked(2000)) {
                    db().domainRules().insertAll(
                        chunk.map {
                            DomainRuleEntity(
                                domain = it,
                                matchType = "SUBDOMAIN",
                                category = "stevenblack",
                                source = SOURCE_BUILTIN,
                                isAllowed = false,
                                enabled = true,
                                createdAtMs = now,
                                updatedAtMs = now,
                            )
                        },
                    )
                }
            }
            prefs().setBuiltinListVersion(BlocklistImporter.BUILTIN_VERSION)
        }
        seeded = true
        notifyRulesChanged()
    }

    suspend fun loadEnabledRules(): List<FilterRule> {
        ensureBuiltinSeeded()
        return withContext(Dispatchers.IO) {
            db().domainRules().getEnabledRules().map { it.toFilterRule() }
        }
    }

    suspend fun addDomain(
        rawDomain: String,
        matchType: String,
        category: String,
        isAllowed: Boolean,
    ) {
        ensureBuiltinSeeded()
        val domain = DnsFilterEngine.normalizeDomain(rawDomain)
        require(domain.isNotEmpty()) { "Domínio inválido: $rawDomain" }
        val now = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            val dao = db().domainRules()
            val existing = dao.findByDomain(domain, isAllowed)
            if (existing == null) {
                dao.insert(
                    DomainRuleEntity(
                        domain = domain,
                        matchType = matchType,
                        category = category,
                        source = SOURCE_USER,
                        isAllowed = isAllowed,
                        enabled = true,
                        createdAtMs = now,
                        updatedAtMs = now,
                    ),
                )
            } else {
                dao.update(
                    existing.copy(
                        matchType = matchType,
                        category = if (category.isBlank()) existing.category else category,
                        source = SOURCE_USER,
                        isAllowed = isAllowed,
                        enabled = true,
                        updatedAtMs = now,
                    ),
                )
            }
        }
        notifyRulesChanged()
    }

    suspend fun removeDomain(id: Long) {
        withContext(Dispatchers.IO) { db().domainRules().deleteById(id) }
        notifyRulesChanged()
    }

    suspend fun setDomainEnabled(id: Long, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            val dao = db().domainRules()
            dao.findById(id)?.let { dao.update(it.copy(enabled = enabled, updatedAtMs = System.currentTimeMillis())) }
        }
        notifyRulesChanged()
    }

    /// Importa uma lista `hosts` (ou domínio por linha); retorna o número de regras inseridas.
    suspend fun importHosts(content: String): Int {
        ensureBuiltinSeeded()
        val fromHosts = content.lineSequence()
            .map { it.substringBefore('#').trim() }
            .firstOrNull { it.isNotEmpty() }
            ?.split(Regex("\\s+"))
            ?.firstOrNull()
            ?.let { it == "0.0.0.0" || it == "127.0.0.1" || it == "::1" || it == "::" }
            ?: false
        val parsed = BlocklistImporter.parse(content, fromHostsFile = fromHosts)
        val now = System.currentTimeMillis()
        val inserted = withContext(Dispatchers.IO) {
            db().withTransaction {
                var count = 0
                for (chunk in parsed.domains.chunked(2000)) {
                    val ids = db().domainRules().insertAll(
                        chunk.map {
                            DomainRuleEntity(
                                domain = it,
                                matchType = "SUBDOMAIN",
                                category = "imported",
                                source = SOURCE_IMPORTED,
                                isAllowed = false,
                                enabled = true,
                                createdAtMs = now,
                                updatedAtMs = now,
                            )
                        },
                    )
                    count += ids.count { it >= 0L }
                }
                count
            }
        }
        if (inserted > 0) notifyRulesChanged()
        return inserted
    }

    /// Grava um registro de consulta respeitando a flag de privacidade e a retenção.
    suspend fun recordLog(entry: DnsLogEntity) {
        val p = prefs()
        if (entry.action == "ALLOWED" && !p.logAllowedQueries) return
        withContext(Dispatchers.IO) {
            db().dnsLog().insert(entry)
            val now = System.currentTimeMillis()
            if (now - p.lastLogPruneMs > 30_000L) {
                val cutoff = now - p.logRetentionDays * 86_400_000L
                db().withTransaction {
                    db().dnsLog().deleteOlderThan(cutoff)
                    db().dnsLog().pruneToMax(p.maxLogEntries)
                }
                p.setLastLogPruneMs(now)
            }
        }
    }

    /// Informações da lista base ativa (embutida no APK ou atualizada online).
    suspend fun blocklistInfo(): BlocklistInfo {
        ensureBuiltinSeeded()
        val count = withContext(Dispatchers.IO) { db().domainRules().countBySource(SOURCE_BUILTIN) }
        val p = prefs()
        val remote = p.builtinListVersion?.startsWith(REMOTE_VERSION_PREFIX) == true
        return BlocklistInfo(
            domains = count.toLong(),
            source = if (remote) "online" else "embedded",
            updatedAtMs = p.blocklistUpdatedAtMs,
        )
    }

    /// Baixa a lista mais recente do StevenBlack/hosts por HTTPS, valida e
    /// substitui as regras da lista base de forma transacional. Regras do
    /// usuário/importadas e exceções são preservadas; o filtro em memória é
    /// recarregado em seguida (efeito imediato sem reiniciar a VPN).
    suspend fun updateBuiltinBlocklist(): BlocklistInfo {
        ensureBuiltinSeeded()
        val domains = withContext(Dispatchers.IO) {
            BlocklistUpdater.validateAndParse(BlocklistUpdater.fetchHosts())
        }
        val now = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            db().withTransaction {
                db().domainRules().deleteBySource(SOURCE_BUILTIN)
                for (chunk in domains.chunked(2000)) {
                    db().domainRules().insertAll(
                        chunk.map {
                            DomainRuleEntity(
                                domain = it,
                                matchType = "SUBDOMAIN",
                                category = "stevenblack",
                                source = SOURCE_BUILTIN,
                                isAllowed = false,
                                enabled = true,
                                createdAtMs = now,
                                updatedAtMs = now,
                            )
                        },
                    )
                }
            }
            val p = prefs()
            p.setBuiltinListVersion("$REMOTE_VERSION_PREFIX$now")
            p.setBlocklistUpdatedAtMs(now)
        }
        notifyRulesChanged()
        return BlocklistInfo(
            domains = domains.size.toLong(),
            source = "online",
            updatedAtMs = now,
        )
    }

    suspend fun queryLogs(filter: LogFilter): List<DnsLogEntity> = withContext(Dispatchers.IO) {
        db().dnsLog().queryPage(
            limit = filter.limit.coerceIn(1L, 500L).toInt(),
            offset = filter.offset.coerceAtLeast(0L).toInt(),
            action = filter.action?.name,
            query = filter.query?.takeIf { it.isNotBlank() },
            packageName = filter.packageName,
        )
    }

    suspend fun countAll(): Int = withContext(Dispatchers.IO) { db().dnsLog().countAll() }
    suspend fun countSince(sinceMs: Long): Int = withContext(Dispatchers.IO) { db().dnsLog().countSince(sinceMs) }
    suspend fun countBlockedSince(sinceMs: Long): Int =
        withContext(Dispatchers.IO) { db().dnsLog().countBlockedSince(sinceMs) }

    suspend fun clearLogs() = withContext(Dispatchers.IO) {
        db().dnsLog().deleteAll()
    }

    suspend fun queryDomainPage(query: DomainQuery): DomainPage {
        ensureBuiltinSeeded()
        return withContext(Dispatchers.IO) {
            val dao = db().domainRules()
        val search = query.query?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val source = query.source?.name
        val isAllowed = query.isAllowed
        val onlyEnabled = query.onlyEnabled
        val items = dao.queryPage(
            limit = query.limit.coerceIn(1L, 500L).toInt(),
            offset = query.offset.coerceAtLeast(0L).toInt(),
            query = search,
            source = source,
            isAllowed = isAllowed,
            onlyEnabled = onlyEnabled,
        )
            DomainPage(
                items = items.map { it.toDto() },
                total = dao.countPage(search, source, isAllowed, onlyEnabled).toLong(),
                blockedCount = dao.countBlocked().toLong(),
                allowedCount = dao.countAllowed().toLong(),
                builtinCount = dao.countBySource(SOURCE_BUILTIN).toLong(),
                userCount = dao.countBySource(SOURCE_USER).toLong(),
                importedCount = dao.countBySource(SOURCE_IMPORTED).toLong(),
            )
        }
    }

    private fun DomainRuleEntity.toDto(): DomainRuleDto = DomainRuleDto(
        id = id,
        domain = domain,
        matchType = DomainMatchType.valueOf(matchType),
        category = category,
        source = DomainSource.valueOf(source),
        isAllowed = isAllowed,
        enabled = enabled,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs,
    )

    private fun DomainRuleEntity.toFilterRule(): FilterRule = FilterRule(
        domain = domain,
        matchType = when (matchType) {
            "EXACT" -> RuleMatchType.EXACT
            "WILDCARD" -> RuleMatchType.WILDCARD
            else -> RuleMatchType.SUBDOMAIN
        },
        isAllowed = isAllowed,
        enabled = enabled,
        id = id,
        category = category,
    )
}
