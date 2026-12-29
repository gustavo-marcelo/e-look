package ai.espalha.elook.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import ai.espalha.elook.DnsAction
import ai.espalha.elook.DnsLogEntryDto
import ai.espalha.elook.FlutterError
import ai.espalha.elook.MainActivity
import ai.espalha.elook.ProtectionState
import ai.espalha.elook.VpnStatus
import ai.espalha.elook.attribution.UidResolver
import ai.espalha.elook.bridge.ElookBridge
import ai.espalha.elook.data.DnsLogEntity
import ai.espalha.elook.data.ElookRepository
import ai.espalha.elook.data.Preferences
import ai.espalha.elook.dns.DnsCodec
import ai.espalha.elook.dns.DnsFilterEngine
import ai.espalha.elook.dns.DnsMessage
import ai.espalha.elook.dns.NxDomainBuilder
import ai.espalha.elook.dns.UpstreamResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/**
 * Serviço VPN em modo DNS-only: anuncia 10.0.0.53 como servidor DNS do sistema
 * e roteia apenas a sub-rede 10.0.0.0/24 pela interface TUN. O restante do
 * tráfego continua saindo diretamente pela rede física.
 *
 * Consultas a domínios bloqueados recebem NXDOMAIN localmente; as demais são
 * encaminhadas via socket protegido (`protect()`) ao upstream configurado.
 */
class ElookVpnService : VpnService() {
    private var tunFd: ParcelFileDescriptor? = null
    private var tunThread: Thread? = null
    private val filterEngine = DnsFilterEngine()
    private val upstream = UpstreamResolver(this)
    private val tcpSessions = TcpSessionStore()
    private val writeLock = Any()
    private val queryCount = AtomicLong()
    private val blockedCount = AtomicLong()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var uidResolver: UidResolver
    private val rulesListener = { reloadRules() }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var startInProgress = false
    private var startToken = 0
    private val connectivityManager by lazy {
        getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = handleNetworkChanged()

        override fun onLost(network: Network) = handleNetworkChanged()
    }
    private var lastRefreshMs = 0L
    private var logSequence = 0L
    private var stopped = false
    private var revoked = false
    private var stoppedExplicitly = false
    private var lastError: String? = null

    override fun onCreate() {
        super.onCreate()
        uidResolver = UidResolver(packageManager, connectivityManager)
        serviceInstance = this
        runCatching { connectivityManager?.registerDefaultNetworkCallback(networkCallback) }
    }

    /// Ao trocar de rede (Wi-Fi ↔ 4G, modo avião), descarta conexões antigas
    /// do upstream e o cache de atribuição para não reutilizar sockets mortos.
    private fun handleNetworkChanged() {
        if (!isRunning) return
        serviceScope.launch {
            runCatching {
                upstream.resetConnections()
                uidResolver.clearCache()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == VpnConfig.ACTION_STOP) {
            // Encerra imediatamente (também usado pelo botão "Parar" da notificação).
            shutdownNow()
            return START_NOT_STICKY
        }
        if (isRunning || startInProgress) return START_STICKY

        stopped = false
        revoked = false
        stoppedExplicitly = false
        lastError = null
        startInProgress = true
        val token = ++startToken
        queryCount.set(0)
        blockedCount.set(0)
        emitStatus(ProtectionState.STARTING)

        try {
            val p = Preferences(this)
            upstream.configure(p.upstreamType, p.upstreamEndpoint)
            // Sobe o serviço em primeiro plano imediatamente (exigência do
            // Android e notificação visível enquanto a lista é preparada).
            startVpnForeground()
        } catch (error: Exception) {
            startInProgress = false
            lastError = error.message ?: "Falha ao iniciar a VPN"
            cleanup()
            stopSelf()
            return START_NOT_STICKY
        }

        // Carrega a lista e regras em segundo plano para não bloquear a thread
        // principal (evita ANR no primeiro uso, enquanto a lista é semeada).
        serviceScope.launch {
            try {
                ElookRepository.ensureBuiltinSeeded()
                filterEngine.replaceRules(ElookRepository.loadEnabledRules())
            } catch (error: Exception) {
                Log.w(
                    TAG,
                    "Falha ao carregar regras: ${error.javaClass.simpleName}: ${error.message}",
                )
            }
            mainHandler.post { finishStart(token) }
        }
        return START_STICKY
    }

    /// Estabelece a interface TUN depois que a lista de regras foi carregada.
    /// Executa na thread principal, sem bloquear.
    private fun finishStart(token: Int) {
        if (!startInProgress || token != startToken) return
        if (stopped || stoppedExplicitly) {
            startInProgress = false
            return
        }
        try {
            ElookRepository.addRulesListener(rulesListener)
            val fd = Builder()
                .addAddress(VpnConfig.VPN_ADDRESS, VpnConfig.VPN_PREFIX)
                .addRoute("10.0.0.0", VpnConfig.VPN_PREFIX)
                .addDnsServer(VpnConfig.DNS_SERVER)
                .setMtu(VpnConfig.MTU)
                .setBlocking(true)
                .establish()
                ?: throw IOException("Não foi possível estabelecer a interface VPN")

            tunFd = fd
            isRunning = true
            startInProgress = false
            tunThread = Thread({ runTunLoop(fd) }, "elook-tun").apply {
                isDaemon = true
                start()
            }
            emitStatus(ProtectionState.ACTIVE)
        } catch (error: Exception) {
            // Mantém o erro: onDestroy emitirá ERROR, não OFF.
            startInProgress = false
            lastError = error.message ?: "Falha ao iniciar a VPN"
            cleanup()
            stopSelf()
        }
    }

    /// O sistema revoga a VPN (ex.: usuário ativou outra VPN nas configurações).
    override fun onRevoke() {
        revoked = true
        cleanup()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        emitStatus(ProtectionState.REVOKED)
        stopSelf()
    }

    /// Encerra de forma explícita: fecha a TUN (derruba a VPN), remove a
    /// notificação e finaliza o serviço. Enquanto a VPN está ativa o sistema
    /// mantém um binding neste VpnService, então `stopService()` sozinho não
    /// dispara `onDestroy` enquanto o vínculo existir.
    private fun shutdownNow() {
        lastError = null
        revoked = false
        stoppedExplicitly = true
        startInProgress = false
        // Libera a UI e remove a notificação primeiro; o fechamento dos
        // recursos ocorre em seguida, sem possibilidade de travar o botão.
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }.onFailure {
            Log.w(TAG, "Falha ao remover notificação: ${it.javaClass.simpleName}: ${it.message}")
        }
        runCatching { emitStatus(ProtectionState.OFF) }.onFailure {
            Log.w(TAG, "Falha ao emitir OFF: ${it.javaClass.simpleName}: ${it.message}")
        }
        runCatching { cleanup() }.onFailure {
            Log.w(TAG, "Falha no cleanup ao parar: ${it.javaClass.simpleName}: ${it.message}")
        }
        runCatching { stopSelf() }
    }

    override fun onDestroy() {
        cleanup()
        serviceScope.cancel()
        serviceInstance = null
        val error = lastError
        if (revoked) {
            // REVOKED já foi emitido em onRevoke().
        } else if (stoppedExplicitly) {
            // OFF já foi emitido no encerramento explícito.
        } else if (error != null) {
            emitStatus(ProtectionState.ERROR, error)
        } else {
            emitStatus(ProtectionState.OFF)
        }
        super.onDestroy()
    }

    private fun reloadRules() {
        serviceScope.launch {
            runCatching {
                filterEngine.replaceRules(ElookRepository.loadEnabledRules())
            }
        }
    }

    private fun startVpnForeground() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                VpnConfig.CHANNEL_ID,
                "Proteção DNS e-look",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Notificação persistente da proteção de DNS"
            },
        )

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                VpnConfig.NOTIFICATION_ID,
                buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(VpnConfig.NOTIFICATION_ID, buildNotification())
        }
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ElookVpnService::class.java).setAction(VpnConfig.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return Notification.Builder(this, VpnConfig.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("e-look protegendo sua rede")
            .setContentText(
                "${blockedCount.get()} bloqueios · ${queryCount.get()} consultas · toque para abrir",
            )
            .setContentIntent(openApp)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Parar", stopIntent)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    private fun runTunLoop(fd: ParcelFileDescriptor) {
        val input = FileInputStream(fd.fileDescriptor)
        val output = FileOutputStream(fd.fileDescriptor)
        val buffer = ByteArray(VpnConfig.MTU + 256)

        while (!stopped) {
            val length = try {
                input.read(buffer)
            } catch (_: IOException) {
                break
            }
            if (length <= 0) break

            val packet = TunPacket.parse(buffer, length) ?: continue
            if (packet.dstPort != 53) continue

            try {
                when (packet.protocol) {
                    TunPacket.PROTOCOL_UDP -> handleUdp(packet, output)
                    TunPacket.PROTOCOL_TCP -> handleTcp(packet, output)
                }
            } catch (_: IOException) {
                break
            } catch (_: Exception) {
                // Pacote malformado não pode derrubar o serviço.
            }
        }
    }

    private fun handleUdp(packet: IpPacket, output: FileOutputStream) {
        val (_, result) = resolveQuery(packet, packet.payload) ?: return
        val maxDns = VpnConfig.MTU - 20 - 8
        val response = if (result.response.size > maxDns) {
            // Sinaliza TC=1 para o cliente repetir a consulta via TCP/53.
            val truncated = result.response.copyOf(maxDns)
            truncated[2] = (truncated[2].toInt() or 0x02).toByte()
            truncated
        } else {
            result.response
        }
        TunPacket.buildUdpResponse(packet, response)?.let { writePacket(output, it) }
        emitLog(result)
    }

    private fun handleTcp(packet: IpPacket, output: FileOutputStream) {
        when (val event = tcpSessions.handle(packet)) {
            TcpEvent.Ignore -> Unit
            is TcpEvent.Reply -> writePackets(output, event.packets)
            is TcpEvent.DnsQuery -> {
                val (_, result) = resolveQuery(packet, event.dns) ?: return
                writePackets(output, tcpSessions.submitResponse(packet, result.response))
                emitLog(result)
            }
        }
    }

    /// Aplica o filtro ou encaminha ao upstream, devolvendo o resultado e o log da consulta.
    private fun resolveQuery(packet: IpPacket, dnsQuery: ByteArray): Pair<DnsMessage, DnsResult>? {
        val message = DnsCodec.parse(dnsQuery) ?: return null
        val question = message.question ?: return null
        val domain = DnsFilterEngine.normalizeDomain(question.name)
        if (domain.isEmpty()) return null

        val decision = filterEngine.evaluate(domain)
        val startedAt = SystemClock.elapsedRealtime()
        val identity = runCatching {
            uidResolver.resolve(
                protocol = packet.protocol,
                srcIp = packet.srcIp,
                srcPort = packet.srcPort,
                dstIp = packet.dstIp,
                dstPort = packet.dstPort,
            )
        }.getOrNull()

        val result: DnsResult = if (decision.blocked) {
            blockedCount.incrementAndGet()
            DnsResult(
                response = NxDomainBuilder.build(message),
                action = DnsAction.BLOCKED,
                domain = domain,
                qtype = DnsCodec.qtypeName(question.qtype),
                latencyMs = 0L,
                uid = identity?.uid?.toLong(),
                packageName = identity?.packageName,
                appLabel = identity?.appLabel,
                matchedRuleId = decision.rule?.id,
                detail = decision.rule?.domain,
            )
        } else {
            var upstreamError: String? = null
            val upstreamResponse = try {
                upstream.resolve(dnsQuery)
            } catch (error: Exception) {
                upstreamError = error.message ?: error.javaClass.simpleName
                null
            }
            if (upstreamResponse != null && isValidUpstreamResponse(message.id, upstreamResponse)) {
                DnsResult(
                    response = upstreamResponse,
                    action = DnsAction.ALLOWED,
                    domain = domain,
                    qtype = DnsCodec.qtypeName(question.qtype),
                    latencyMs = 0L,
                    uid = identity?.uid?.toLong(),
                    packageName = identity?.packageName,
                    appLabel = identity?.appLabel,
                    matchedRuleId = null,
                    detail = null,
                )
            } else {
                DnsResult(
                    response = NxDomainBuilder.servfail(message),
                    action = DnsAction.ERROR,
                    domain = domain,
                    qtype = DnsCodec.qtypeName(question.qtype),
                    latencyMs = 0L,
                    uid = identity?.uid?.toLong(),
                    packageName = identity?.packageName,
                    appLabel = identity?.appLabel,
                    matchedRuleId = null,
                    detail = when {
                        upstreamResponse != null -> "Resposta upstream inválida"
                        upstreamError != null -> "Upstream indisponível: $upstreamError"
                        else -> "Upstream indisponível"
                    },
                )
            }
        }

        queryCount.incrementAndGet()
        val latencyMs = SystemClock.elapsedRealtime() - startedAt
        refreshStatusAndNotification(latencyMs)
        return message to result.copy(latencyMs = latencyMs)
    }

    private fun isValidUpstreamResponse(expectedId: Int, data: ByteArray): Boolean {
        if (data.size < 12) return false
        val flags = DnsCodec.readUShort(data, 2)
        return DnsCodec.readUShort(data, 0) == expectedId &&
            (flags and 0x8000) != 0 && // QR = resposta
            (flags and 0x7800) == 0 // OPCODE = QUERY
    }

    private fun emitLog(result: DnsResult) {
        val p = Preferences(this)
        val loggable = result.action != DnsAction.ALLOWED || p.logAllowedQueries
        if (!loggable) return

        val id = ++logSequence
        val timestampMs = System.currentTimeMillis()
        val entity = DnsLogEntity(
            id = 0L,
            timestampMs = timestampMs,
            domain = result.domain,
            qtype = result.qtype,
            action = result.action.name,
            uid = result.uid,
            packageName = result.packageName,
            appLabel = result.appLabel,
            matchedRuleId = result.matchedRuleId,
            latencyMs = result.latencyMs,
            detail = result.detail,
        )
        serviceScope.launch {
            runCatching { ElookRepository.recordLog(entity) }
        }
        ElookBridge.emitLog(
            DnsLogEntryDto(
                id = id,
                timestampMs = timestampMs,
                domain = result.domain,
                qtype = result.qtype,
                action = result.action,
                uid = result.uid,
                packageName = result.packageName,
                appLabel = result.appLabel,
                matchedRuleId = result.matchedRuleId,
                latencyMs = result.latencyMs,
                detail = result.detail,
            ),
        )
    }

    private fun writePackets(output: FileOutputStream, packets: List<ByteArray>) {
        for (packet in packets) writePacket(output, packet)
    }

    private fun writePacket(output: FileOutputStream, packet: ByteArray) {
        synchronized(writeLock) { output.write(packet) }
    }

    private fun refreshStatusAndNotification(latencyMs: Long) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastRefreshMs < 500L) return
        lastRefreshMs = now
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(VpnConfig.NOTIFICATION_ID, buildNotification())
        emitStatus(ProtectionState.ACTIVE)
    }

    private fun cleanup() {
        stopped = true
        isRunning = false
        startInProgress = false
        runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
        runCatching { ElookRepository.removeRulesListener(rulesListener) }
        runCatching { tunThread?.interrupt() }
        tunThread = null
        runCatching { tunFd?.close() }
        tunFd = null
        runCatching { tcpSessions.clear() }.onFailure {
            Log.w(TAG, "Falha ao limpar sessões TCP: ${it.javaClass.simpleName}: ${it.message}")
        }
        // Fechar sockets/evictar conexões do OkHttp na thread principal lança
        // NetworkOnMainThreadException; faz em thread própria (daemon).
        runCatching {
            Thread({ runCatching { upstream.close() } }, "elook-upstream-close").apply {
                isDaemon = true
                start()
            }
        }.onFailure {
            Log.w(TAG, "Falha ao agendar fechamento do upstream: ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    private fun emitStatus(state: ProtectionState, errorMessage: String? = null) {
        val p = Preferences(this)
        val label = when (p.upstreamType) {
            ai.espalha.elook.dns.UpstreamProtocol.DOH -> "DoH (${p.upstreamEndpoint})"
            ai.espalha.elook.dns.UpstreamProtocol.DOT -> "DoT (${p.upstreamEndpoint})"
            ai.espalha.elook.dns.UpstreamProtocol.UDP -> "UDP (${p.upstreamEndpoint})"
        }
        ElookBridge.emitStatus(
            VpnStatus(
                state = state,
                upstreamLabel = label,
                blockedToday = blockedCount.get(),
                queriesToday = queryCount.get(),
                privateDnsWarning = PrivateDnsDetector.isStrictMode(this),
                errorMessage = errorMessage,
            ),
        )
    }

    private data class DnsResult(
        val response: ByteArray,
        val action: DnsAction,
        val domain: String,
        val qtype: String,
        val latencyMs: Long,
        val uid: Long?,
        val packageName: String?,
        val appLabel: String?,
        val matchedRuleId: Long?,
        val detail: String?,
    )

    companion object {
        private const val TAG = "ElookVpn"

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        private var serviceInstance: ElookVpnService? = null

        fun counters(): Pair<Long, Long> =
            serviceInstance?.let { it.queryCount.get() to it.blockedCount.get() } ?: (0L to 0L)

        /// Aplica alterações de configuração sem reiniciar a interface TUN.
        fun applySettings(context: Context) {
            val instance = serviceInstance ?: return
            val p = Preferences(context)
            instance.upstream.configure(p.upstreamType, p.upstreamEndpoint)
        }

        fun start(context: Context) {
            if (VpnService.prepare(context) != null) {
                throw FlutterError(
                    "VPN_CONSENT_REQUIRED",
                    "O consentimento da VPN do Android ainda não foi concedido.",
                    null,
                )
            }
            context.startForegroundService(Intent(context, ElookVpnService::class.java))
        }

        fun stop(context: Context) {
            val instance = serviceInstance
            if (instance != null) {
                instance.shutdownNow()
            } else {
                context.stopService(Intent(context, ElookVpnService::class.java))
            }
        }
    }
}
