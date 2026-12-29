package ai.espalha.elook.attribution

import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Process
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap

data class ProcSocket(
    val localPort: Int,
    val uid: Int,
    val inode: Long,
    val state: String,
)

/// Parser das tabelas `/proc/net/{udp,tcp,udp6,tcp6}` (formato hexadecimal).
object ProcNetParser {
    fun parse(content: String): List<ProcSocket> {
        val result = ArrayList<ProcSocket>()
        val lines = content.lineSequence()
        if (!lines.iterator().hasNext()) return result
        for (line in lines.drop(1)) {
            // sl  local_address rem_address   st tx_queue:rx_queue tr:tm->when retrnsmt   uid  timeout inode
            val fields = line.trim().split(Regex("\\s+"))
            if (fields.size < 10) continue
            val local = fields[1]
            val colon = local.lastIndexOf(':')
            if (colon < 0) continue
            val port = local.substring(colon + 1).toIntOrNull(16) ?: continue
            val uid = fields[7].toIntOrNull() ?: continue
            val inode = fields[9].toLongOrNull() ?: continue
            result.add(ProcSocket(port, uid, inode, fields[3]))
        }
        return result
    }
}

/// Atribui uma consulta DNS ao aplicativo chamador, por melhor esforço.
///
/// No Android 12+ o resolvedor do sistema (`netd`) encaminha a consulta ao
/// domínio virtual da VPN; o UID do app chamador é obtido pela API oficial
/// `ConnectivityManager.getConnectionOwnerUid` sobre o 5-tuple do pacote
/// (protocolo, IP/porta de origem e destino). Se a ROM não expuser o dono do
/// socket (ex.: `enforceDnsUid` de alguns OEMs ou restrição de `/proc`),
/// tenta `/proc/net/*` como fallback e, por fim, retorna null para a UI exibir
/// "App não identificado".
class UidResolver(
    private val packageManager: PackageManager?,
    private val connectivityManager: ConnectivityManager? = null,
    private val procRoot: File = File("/proc"),
    private val cacheTtlMs: Long = 2000L,
    private val identityTtlMs: Long = 60_000L,
) {
    data class AppIdentity(
        val uid: Int,
        val packageName: String?,
        val appLabel: String?,
    )

    private data class CachedIdentity(val value: AppIdentity?, val expiresAtMs: Long)

    private val socketCache = ConcurrentHashMap<String, CachedIdentity>()
    private val identityCache = ConcurrentHashMap<Int, CachedIdentity>()
    private val scanLock = Any()
    private var lastScanMs = 0L
    private var socketsByPort: Map<Int, List<ProcSocket>> = emptyMap()

    /// Resolve o app dono de um pacote DNS capturado na TUN.
    fun resolve(
        protocol: Int,
        srcIp: ByteArray,
        srcPort: Int,
        dstIp: ByteArray,
        dstPort: Int,
    ): AppIdentity? {
        val now = System.currentTimeMillis()
        val key = "socket:$protocol:$srcPort"
        socketCache[key]?.let { cached ->
            if (cached.expiresAtMs > now) return cached.value
        }
        val uid = ownerUidFromConnectivity(protocol, srcIp, srcPort, dstIp, dstPort)
            ?: uidFromProc(srcPort)
        val identity = if (uid != null && uid >= FIRST_APP_UID) {
            identityForUid(uid, now)
        } else {
            null
        }
        socketCache[key] = CachedIdentity(identity, now + cacheTtlMs)
        return identity
    }

    /// Resolve apenas por porta local usando `/proc/net` (fallback e testes).
    fun resolve(localPort: Int): AppIdentity? {
        val now = System.currentTimeMillis()
        val key = "proc:$localPort"
        socketCache[key]?.let { cached ->
            if (cached.expiresAtMs > now) return cached.value
        }
        val uid = uidFromProc(localPort)
        val identity = if (uid != null && uid >= FIRST_APP_UID) {
            identityForUid(uid, now)
        } else {
            null
        }
        socketCache[key] = CachedIdentity(identity, now + cacheTtlMs)
        return identity
    }

    fun clearCache() {
        synchronized(scanLock) {
            lastScanMs = 0L
            socketsByPort = emptyMap()
        }
        socketCache.clear()
        identityCache.clear()
    }

    private fun ownerUidFromConnectivity(
        protocol: Int,
        srcIp: ByteArray,
        srcPort: Int,
        dstIp: ByteArray,
        dstPort: Int,
    ): Int? {
        val manager = connectivityManager ?: return null
        val uid = runCatching {
            manager.getConnectionOwnerUid(
                protocol,
                InetSocketAddress(InetAddress.getByAddress(srcIp), srcPort),
                InetSocketAddress(InetAddress.getByAddress(dstIp), dstPort),
            )
        }.getOrNull()
        return uid?.takeIf { it >= 0 && it != Process.INVALID_UID }
    }

    private fun uidFromProc(localPort: Int): Int? {
        val now = System.currentTimeMillis()
        refreshTablesIfNeeded(now)
        val candidates = socketsByPort[localPort].orEmpty().map { it.uid }.distinct()
        return if (candidates.size == 1) candidates.first() else null
    }

    private fun refreshTablesIfNeeded(now: Long) {
        if (now - lastScanMs < cacheTtlMs && socketsByPort.isNotEmpty()) return
        synchronized(scanLock) {
            if (now - lastScanMs < cacheTtlMs && socketsByPort.isNotEmpty()) return
            val files = listOf("udp", "tcp", "udp6", "tcp6")
            val grouped = HashMap<Int, MutableList<ProcSocket>>()
            for (name in files) {
                val file = File(procRoot, "net/$name")
                val content = runCatching { file.readText() }.getOrNull() ?: continue
                for (socket in ProcNetParser.parse(content)) {
                    grouped.getOrPut(socket.localPort) { ArrayList() }.add(socket)
                }
            }
            socketsByPort = grouped
            lastScanMs = now
        }
    }

    private fun identityForUid(uid: Int, now: Long): AppIdentity {
        identityCache[uid]?.let { cached ->
            if (cached.expiresAtMs > now) return cached.value ?: AppIdentity(uid, null, null)
        }
        val pm = packageManager
        val pkg = pm?.let { runCatching { it.getPackagesForUid(uid) }.getOrNull()?.firstOrNull() }
        val label = if (pm != null && pkg != null) {
            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
        } else {
            null
        }
        val identity = AppIdentity(uid, pkg, label)
        identityCache[uid] = CachedIdentity(identity, now + identityTtlMs)
        return identity
    }

    private companion object {
        /// UIDs de aplicativos instalados começam em 10000 no Android.
        const val FIRST_APP_UID = 10_000
    }
}
