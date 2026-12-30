package ai.espalha.elook.bridge

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import ai.espalha.elook.AppSettingsDto
import ai.espalha.elook.BlocklistInfo
import ai.espalha.elook.DnsAction
import ai.espalha.elook.DnsLogEntryDto
import ai.espalha.elook.DomainMatchType
import ai.espalha.elook.DomainPage
import ai.espalha.elook.DomainQuery
import ai.espalha.elook.DomainRuleDto
import ai.espalha.elook.DomainSource
import ai.espalha.elook.ElookHostApi
import ai.espalha.elook.FlutterError
import ai.espalha.elook.LogFilter
import ai.espalha.elook.LogStats
import ai.espalha.elook.ProtectionState
import ai.espalha.elook.UpstreamType
import ai.espalha.elook.VpnStatus
import ai.espalha.elook.data.DnsLogEntity
import ai.espalha.elook.data.DomainRuleEntity
import ai.espalha.elook.data.ElookRepository
import ai.espalha.elook.data.Preferences
import ai.espalha.elook.dns.UpstreamProtocol
import ai.espalha.elook.vpn.ElookVpnService
import ai.espalha.elook.vpn.PrivateDnsDetector
import io.flutter.plugin.common.BinaryMessenger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.coroutines.resume

/// Ponte entre Flutter e o módulo nativo Android (Room, lista de domínios,
/// configurações, log e serviço VPN).
object ElookBridge : ElookHostApi {
    private lateinit var appContext: Context

    private val statusFlow = MutableSharedFlow<VpnStatus>(extraBufferCapacity = 16)
    private val logFlow = MutableSharedFlow<DnsLogEntryDto>(extraBufferCapacity = 256)

    private var activityLauncher: ((Int, Intent) -> Unit)? = null
    private var permissionLauncher: ((Int, Array<String>) -> Unit)? = null
    private var pendingRequestCode: Int? = null
    private var pendingContinuation: kotlinx.coroutines.CancellableContinuation<Boolean>? = null
    private var pendingFileContinuation: kotlinx.coroutines.CancellableContinuation<String?>? = null
    private var pendingPermissionContinuation: kotlinx.coroutines.CancellableContinuation<Boolean>? = null

    fun attach(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        ElookRepository.attach(appContext)
    }

    fun register(messenger: BinaryMessenger) {
        ElookHostApi.setUp(messenger, this)
    }

    fun registerActivityLauncher(launcher: (Int, Intent) -> Unit) {
        activityLauncher = launcher
    }

    fun registerPermissionLauncher(launcher: (Int, Array<String>) -> Unit) {
        permissionLauncher = launcher
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQUEST_PICK_HOSTS) {
            val continuation = pendingFileContinuation
            pendingFileContinuation = null
            if (continuation == null) return
            if (resultCode != android.app.Activity.RESULT_OK) {
                continuation.resume(null) {}
                return
            }
            val uri = data?.data
            if (uri == null) {
                continuation.resume(null) {}
                return
            }
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                val content = runCatching { readUriText(uri) }.getOrNull()
                continuation.resume(content) {}
            }
            return
        }
        if (pendingRequestCode != requestCode) return
        pendingContinuation?.resume(resultCode == android.app.Activity.RESULT_OK) {}
        pendingContinuation = null
        pendingRequestCode = null
    }

    fun onRequestPermissionsResult(requestCode: Int, granted: Boolean) {
        if (requestCode != REQUEST_NOTIFICATION_PERMISSION) return
        pendingPermissionContinuation?.resume(granted) {}
        pendingPermissionContinuation = null
    }

    private fun readUriText(uri: Uri): String {
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw java.io.IOException("Não foi possível abrir o arquivo")
        input.use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (out.size() < MAX_HOSTS_FILE_BYTES) {
                val remaining = MAX_HOSTS_FILE_BYTES - out.size()
                val read = stream.read(buffer, 0, minOf(buffer.size, remaining))
                if (read <= 0) break
                out.write(buffer, 0, read)
            }
            return out.toByteArray().toString(Charsets.UTF_8)
        }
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
            privateDnsWarning = ai.espalha.elook.vpn.PrivateDnsDetector.isStrictMode(appContext),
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
        if (ElookVpnService.isRunning) {
            val counters = ElookVpnService.counters()
            emitStatus(
                VpnStatus(
                    state = ProtectionState.STOPPING,
                    upstreamLabel = upstreamLabel(),
                    blockedToday = counters.second,
                    queriesToday = counters.first,
                    privateDnsWarning = PrivateDnsDetector.isStrictMode(appContext),
                    errorMessage = null,
                ),
            )
        }
        try {
            ElookVpnService.stop(appContext)
        } catch (error: Throwable) {
            Log.w("ElookBridge", "Falha ao parar proteção: ${error.javaClass.simpleName}: ${error.message}")
            val counters = ElookVpnService.counters()
            emitStatus(
                VpnStatus(
                    state = if (ElookVpnService.isRunning) {
                        ProtectionState.ERROR
                    } else {
                        ProtectionState.OFF
                    },
                    upstreamLabel = upstreamLabel(),
                    blockedToday = counters.second,
                    queriesToday = counters.first,
                    privateDnsWarning = PrivateDnsDetector.isStrictMode(appContext),
                    errorMessage = "Falha ao parar: ${error.message ?: error.javaClass.simpleName}",
                ),
            )
            throw error
        }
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

    override suspend fun getBlocklistInfo(): BlocklistInfo = ElookRepository.blocklistInfo()

    override suspend fun updateBlocklist(): BlocklistInfo {
        return try {
            ElookRepository.updateBuiltinBlocklist()
        } catch (error: Exception) {
            throw FlutterError(
                "BLOCKLIST_UPDATE_FAILED",
                error.message ?: "Não foi possível atualizar a lista de bloqueios.",
                null,
            )
        }
    }

    override suspend fun pickHostsFile(): String? {
        val launcher = activityLauncher
            ?: throw FlutterError("NO_ACTIVITY", "Activity principal não está disponível.", null)
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/*", "application/octet-stream"))
        }
        return suspendCancellableCoroutine { continuation ->
            pendingFileContinuation = continuation
            continuation.invokeOnCancellation { pendingFileContinuation = null }
            launcher(REQUEST_PICK_HOSTS, intent)
        }
    }

    override suspend fun requestNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        if (appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return true
        }
        val launcher = permissionLauncher ?: return false
        return suspendCancellableCoroutine { continuation ->
            pendingPermissionContinuation = continuation
            continuation.invokeOnCancellation { pendingPermissionContinuation = null }
            launcher(REQUEST_NOTIFICATION_PERMISSION, arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
    }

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
    private const val REQUEST_PICK_HOSTS = 6103
    private const val REQUEST_NOTIFICATION_PERMISSION = 6104
    private const val MAX_HOSTS_FILE_BYTES = 8 * 1024 * 1024
}
