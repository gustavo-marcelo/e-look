package br.com.elook.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import br.com.elook.DnsAction
import br.com.elook.DnsLogEntryDto
import br.com.elook.bridge.ElookBridge
import br.com.elook.FlutterError
import br.com.elook.MainActivity
import br.com.elook.ProtectionState
import br.com.elook.VpnStatus
import br.com.elook.dns.DnsFilterEngine
import br.com.elook.dns.DnsCodec
import br.com.elook.dns.NxDomainBuilder
import br.com.elook.dns.UpstreamResolver
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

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
    private var filterEngine = DnsFilterEngine(DnsFilterEngine.initialTestRules())
    private var upstream = UpstreamResolver(this)
    private val writeLock = Any()
    private var stopped = false
    private var revoked = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == VpnConfig.ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (isRunning) return START_STICKY

        stopped = false
        revoked = false
        emitStatus(ProtectionState.STARTING)

        try {
            startVpnForeground()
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
            tunThread = Thread({ runTunLoop(fd) }, "elook-tun").apply {
                isDaemon = true
                start()
            }
            emitStatus(ProtectionState.ACTIVE)
        } catch (error: Exception) {
            emitStatus(ProtectionState.ERROR, error.message)
            cleanup()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    /// O sistema revoga a VPN (ex.: usuário ativou outra VPN nas configurações).
    override fun onRevoke() {
        revoked = true
        cleanup()
        emitStatus(ProtectionState.REVOKED)
        stopSelf()
    }

    override fun onDestroy() {
        cleanup()
        if (!revoked) emitStatus(ProtectionState.OFF)
        super.onDestroy()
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
            .setContentText("Filtro DNS ativo · toque para abrir")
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
        var logSequence = 0L

        while (!stopped) {
            val length = try {
                input.read(buffer)
            } catch (_: IOException) {
                break
            }
            if (length <= 0) break

            val packet = TunPacket.parse(buffer, length) ?: continue
            if (packet.dstPort != 53) continue

            val message = DnsCodec.parse(packet.payload) ?: continue
            val question = message.question ?: continue
            val domain = DnsFilterEngine.normalizeDomain(question.name)
            if (domain.isEmpty()) continue

            val decision = filterEngine.evaluate(domain)
            val startedAt = SystemClock.elapsedRealtime()

            val result: DnsResult = if (decision.blocked) {
                DnsResult(
                    response = NxDomainBuilder.build(message),
                    action = DnsAction.BLOCKED,
                    detail = decision.rule?.domain,
                )
            } else {
                try {
                    DnsResult(upstream.resolve(packet.payload), DnsAction.ALLOWED, null)
                } catch (error: Exception) {
                    DnsResult(
                        response = NxDomainBuilder.servfail(message),
                        action = DnsAction.ERROR,
                        detail = error.message,
                    )
                }
            }

            val latencyMs = SystemClock.elapsedRealtime() - startedAt
            val reply = when (packet.protocol) {
                TunPacket.PROTOCOL_UDP -> TunPacket.buildUdpResponse(packet, result.response)
                TunPacket.PROTOCOL_TCP ->
                    if (packet.payload.size >= 2) TunPacket.buildTcpResponse(packet, result.response)
                    else null
                else -> null
            }
            if (reply != null) {
                try {
                    synchronized(writeLock) { output.write(reply) }
                } catch (_: IOException) {
                    break
                }
            }

            // Fase 2: substituir por escrita em Room + resolução de UID/app.
            ElookBridge.emitLog(
                DnsLogEntryDto(
                    id = ++logSequence,
                    timestampMs = System.currentTimeMillis(),
                    domain = domain,
                    qtype = DnsCodec.qtypeName(question.qtype),
                    action = result.action,
                    uid = null,
                    packageName = null,
                    appLabel = null,
                    matchedRuleId = null,
                    latencyMs = latencyMs,
                    detail = result.detail,
                ),
            )
        }
    }

    private fun cleanup() {
        stopped = true
        isRunning = false
        tunThread?.interrupt()
        tunThread = null
        runCatching { tunFd?.close() }
        tunFd = null
        upstream.close()
    }

    private fun emitStatus(state: ProtectionState, errorMessage: String? = null) {
        ElookBridge.emitStatus(
            VpnStatus(
                state = state,
                upstreamLabel = "Cloudflare DoH (1.1.1.1)",
                blockedToday = 0L,
                queriesToday = 0L,
                privateDnsWarning = PrivateDnsDetector.isStrictMode(this),
                errorMessage = errorMessage,
            ),
        )
    }

    private data class DnsResult(
        val response: ByteArray,
        val action: DnsAction,
        val detail: String?,
    )

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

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
            context.stopService(Intent(context, ElookVpnService::class.java))
        }
    }
}
