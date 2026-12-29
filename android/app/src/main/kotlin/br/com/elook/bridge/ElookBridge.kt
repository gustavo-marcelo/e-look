package br.com.elook.bridge

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.PowerManager
import android.provider.Settings
import br.com.elook.AppSettingsDto
import br.com.elook.DnsAction
import br.com.elook.DnsLogEntryDto
import br.com.elook.DomainMatchType
import br.com.elook.DomainPage
import br.com.elook.DomainQuery
import br.com.elook.DomainRuleDto
import br.com.elook.DomainSource
import br.com.elook.ElookHostApi
import br.com.elook.FlutterError
import br.com.elook.LogFilter
import br.com.elook.LogStats
import br.com.elook.ProtectionState
import br.com.elook.UpstreamType
import br.com.elook.VpnStatus
import br.com.elook.data.DnsLogEntity
import br.com.elook.data.DomainRuleEntity
import br.com.elook.data.ElookRepository
import br.com.elook.data.Preferences
import br.com.elook.dns.UpstreamProtocol
import br.com.elook.vpn.ElookVpnService
import io.flutter.plugin.common.BinaryMessenger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Calendar
import kotlin.coroutines.resume

/// Ponte entre Flutter e o módulo nativo Android (Room, lista de domínios,
/// configurações, log e serviço VPN).
object ElookBridge : ElookHostApi {
    private lateinit var appContext: Context

    private val statusFlow = MutableSharedFlow<VpnStatus>(extraBufferCapacity = 16)
    private val logFlow = MutableSharedFlow<DnsLogEntryDto>(extraBufferCapacity = 256)

    private var activityLauncher: ((Int, Intent) -> Unit)? = null
    private var pendingRequestCode: Int? = null
    private var pendingContinuation: kotlinx.coroutines.CancellableContinuation<Boolean>? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
        ElookRepository.attach(appContext)
    }

    fun register(messenger: BinaryMessenger) {
        ElookHostApi.setUp(messenger, this)
    }

    fun registerActivityLauncher(launcher: (Int, Intent) -> Unit) {
        activityLauncher = launcher
    }

    fun onActivityResult(requestCode: Int, resultCode: Int) {
        if (pendingRequestCode != requestCode) return
        pendingContinuation?.resume(resultCode == android.app.Activity.RESULT_OK) {}
        pendingContinuation = null
        pendingRequestCode = null
    }

    fun emitStatus(status: VpnStatus) {
        statusFlow.tryEmit(status)
    }

    fun emitLog(entry: DnsLogEntryDto) {
        logFlow.tryEmit(entry)
    }

    private fun prefs(): Preferences = Preferences(appContext)

    private suspend fun launchForResult(requestCode: Int, intent: Intent): Boolean {
        val launcher = activityLauncher
            ?: throw FlutterError("NO_ACTIVITY", "Activity principal não está disponível.", null)
        return suspendCancellableCoroutine { continuation ->
            pendingRequestCode = requestCode
            pendingContinuation = continuation
            continuation.invokeOnCancellation {
                pendingContinuation = null
                pendingRequestCode = null
            }
            launcher(requestCode, intent)
        }
    }

    private fun upstreamLabel(): String {
        val p = prefs()
        return when (p.upstreamType) {
            UpstreamProtocol.DOH -> "DoH (${p.upstreamEndpoint})"
            UpstreamProtocol.DOT -> "DoT (${p.upstreamEndpoint})"
            UpstreamProtocol.UDP -> "UDP (${p.upstreamEndpoint})"
        }
    }

    override suspend fun getStatus(): VpnStatus {
        val counters = ElookVpnService.counters()
        return VpnStatus(
            state = if (ElookVpnService.isRunning) ProtectionState.ACTIVE else ProtectionState.OFF,
            upstreamLabel = upstreamLabel(),
            blockedToday = counters.second,
            queriesToday = counters.first,
            privateDnsWarning = br.com.elook.vpn.PrivateDnsDetector.isStrictMode(appContext),
            errorMessage = null,
        )
    }

    override suspend fun prepareProtection(): Boolean {
        val consentIntent = VpnService.prepare(appContext) ?: return true
        return launchForResult(REQUEST_VPN_PREPARE, consentIntent)
    }

    override suspend fun startProtection() {
        ElookVpnService.start(appContext)
    }

    override suspend fun stopProtection() {
        ElookVpnService.stop(appContext)
    }

    override suspend fun getLogs(filter: LogFilter): List<DnsLogEntryDto> {
        ElookRepository.ensureBuiltinSeeded()
        return ElookRepository.queryLogs(filter).map { it.toDto() }
    }

    override suspend fun getLogStats(): LogStats {
        ElookRepository.ensureBuiltinSeeded()
        val sinceMs = startOfTodayMs()
        return LogStats(
            queriesToday = ElookRepository.countSince(sinceMs).toLong(),
            blockedToday = ElookRepository.countBlockedSince(sinceMs).toLong(),
            totalEntries = ElookRepository.countAll().toLong(),
        )
    }

    override suspend fun clearLogs() = ElookRepository.clearLogs()

    override suspend fun getDomains(query: DomainQuery): DomainPage = ElookRepository.queryDomainPage(query)

    override suspend fun addDomain(
        domain: String,
        matchType: DomainMatchType,
        category: String,
        isAllowed: Boolean,
    ) {
        try {
            ElookRepository.addDomain(
                rawDomain = domain,
                matchType = matchType.name,
                category = category,
                isAllowed = isAllowed,
            )
        } catch (error: IllegalArgumentException) {
            throw FlutterError("INVALID_DOMAIN", error.message ?: "Domínio inválido.", null)
        }
    }

    override suspend fun removeDomain(id: Long) = ElookRepository.removeDomain(id)

    override suspend fun setDomainEnabled(id: Long, enabled: Boolean) =
        ElookRepository.setDomainEnabled(id, enabled)

    override suspend fun importHosts(content: String): Long =
        ElookRepository.importHosts(content).toLong()

    override suspend fun getSettings(): AppSettingsDto =
        prefs().toDto().copy(batteryOptimizationExempt = isBatteryOptimizationExempt())

    override suspend fun setSettings(settings: AppSettingsDto) {
        prefs().save(settings)
        ElookVpnService.applySettings(appContext)
    }

    override suspend fun requestBatteryOptimizationExemption(): Boolean {
        if (isBatteryOptimizationExempt()) return true
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = android.net.Uri.parse("package:$packageName")
        }
        return runCatching { launchForResult(REQUEST_BATTERY_EXEMPTION, intent) }.getOrDefault(false)
    }

    override suspend fun isBatteryOptimizationExempt(): Boolean {
        val manager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        return manager.isIgnoringBatteryOptimizations(appContext.packageName)
    }

    override fun watchStatus(): Flow<VpnStatus> = statusFlow.asSharedFlow()

    override fun watchLogs(): Flow<DnsLogEntryDto> = logFlow.asSharedFlow()

    private val packageName: String get() = appContext.packageName

    private fun startOfTodayMs(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun DnsLogEntity.toDto(): DnsLogEntryDto = DnsLogEntryDto(
        id = id,
        timestampMs = timestampMs,
        domain = domain,
        qtype = qtype,
        action = DnsAction.valueOf(action),
        uid = uid,
        packageName = packageName,
        appLabel = appLabel,
        matchedRuleId = matchedRuleId,
        latencyMs = latencyMs,
        detail = detail,
    )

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

    private const val REQUEST_VPN_PREPARE = 6101
    private const val REQUEST_BATTERY_EXEMPTION = 6102
}
