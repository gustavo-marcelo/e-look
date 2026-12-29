package br.com.elook.bridge

import android.content.Context
import android.content.Intent
import android.net.VpnService
import br.com.elook.AppSettingsDto
import br.com.elook.DnsLogEntryDto
import br.com.elook.DomainMatchType
import br.com.elook.DomainRuleDto
import br.com.elook.ElookHostApi
import br.com.elook.FlutterError
import br.com.elook.LogFilter
import br.com.elook.LogStats
import br.com.elook.ProtectionState
import br.com.elook.UpstreamType
import br.com.elook.VpnStatus
import br.com.elook.vpn.ElookVpnService
import io.flutter.plugin.common.BinaryMessenger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Ponte entre Flutter e o módulo nativo Android.
 *
 * Fase 1: consentimento VPN real, status e log em tempo real do motor DNS.
 * As demais operações (Room, lista versionada, configurações) entram nas Fases 2–3.
 */
object ElookBridge : ElookHostApi {
    private lateinit var appContext: Context

    private val statusFlow = MutableSharedFlow<VpnStatus>(extraBufferCapacity = 16)
    private val logFlow = MutableSharedFlow<DnsLogEntryDto>(extraBufferCapacity = 256)

    private var prepareLauncher: ((Intent) -> Unit)? = null
    private var prepareContinuation: kotlinx.coroutines.CancellableContinuation<Boolean>? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    fun register(messenger: BinaryMessenger) {
        ElookHostApi.setUp(messenger, this)
    }

    fun registerPrepareLauncher(launcher: (Intent) -> Unit) {
        prepareLauncher = launcher
    }

    fun onPrepareResult(granted: Boolean) {
        prepareContinuation?.resume(granted) {}
        prepareContinuation = null
    }

    fun emitStatus(status: VpnStatus) {
        statusFlow.tryEmit(status)
    }

    fun emitLog(entry: DnsLogEntryDto) {
        logFlow.tryEmit(entry)
    }

    private fun notImplemented(feature: String): Nothing {
        throw FlutterError(
            "NOT_IMPLEMENTED",
            "$feature será implementado nas próximas fases do projeto.",
            null,
        )
    }

    private fun defaultStatus(): VpnStatus = VpnStatus(
        state = if (ElookVpnService.isRunning) ProtectionState.ACTIVE else ProtectionState.OFF,
        upstreamLabel = "Cloudflare DoH (1.1.1.1)",
        blockedToday = 0L,
        queriesToday = 0L,
        privateDnsWarning = false,
        errorMessage = null,
    )

    private fun defaultSettings(): AppSettingsDto = AppSettingsDto(
        upstreamType = UpstreamType.DOH,
        upstreamEndpoint = "https://1.1.1.1/dns-query",
        logAllowedQueries = true,
        logRetentionDays = 7L,
        maxLogEntries = 5000L,
        autoStartOnBoot = false,
        batteryOptimizationExempt = false,
        apiSyncEnabled = false,
        apiEndpoint = null,
    )

    override suspend fun getStatus(): VpnStatus = defaultStatus()

    override suspend fun prepareProtection(): Boolean {
        val consentIntent = VpnService.prepare(appContext) ?: return true
        val launcher = prepareLauncher
            ?: throw FlutterError("NO_ACTIVITY", "Activity principal não está disponível.", null)

        return suspendCancellableCoroutine { continuation ->
            prepareContinuation = continuation
            continuation.invokeOnCancellation { prepareContinuation = null }
            launcher(consentIntent)
        }
    }

    override suspend fun startProtection() {
        ElookVpnService.start(appContext)
    }

    override suspend fun stopProtection() {
        ElookVpnService.stop(appContext)
    }

    override suspend fun getLogs(filter: LogFilter): List<DnsLogEntryDto> = emptyList()

    override suspend fun getLogStats(): LogStats = LogStats(0L, 0L, 0L)

    override suspend fun clearLogs() = notImplemented("A limpeza do log")

    override suspend fun getDomains(): List<DomainRuleDto> = emptyList()

    override suspend fun addDomain(
        domain: String,
        matchType: DomainMatchType,
        category: String,
        isAllowed: Boolean,
    ) = notImplemented("A edição da lista de domínios")

    override suspend fun removeDomain(id: Long) = notImplemented("A remoção de domínios")

    override suspend fun setDomainEnabled(id: Long, enabled: Boolean) =
        notImplemented("A ativação de regras")

    override suspend fun importHosts(content: String): Long =
        notImplemented("A importação de listas hosts")

    override suspend fun getSettings(): AppSettingsDto = defaultSettings()

    override suspend fun setSettings(settings: AppSettingsDto) =
        notImplemented("As configurações")

    override suspend fun requestBatteryOptimizationExemption(): Boolean =
        notImplemented("A isenção de otimização de bateria")

    override suspend fun isBatteryOptimizationExempt(): Boolean = false

    override fun watchStatus(): Flow<VpnStatus> = statusFlow.asSharedFlow()

    override fun watchLogs(): Flow<DnsLogEntryDto> = logFlow.asSharedFlow()
}
