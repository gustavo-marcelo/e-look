package br.com.elook.attribution

import android.content.pm.PackageManager
import java.io.File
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
/// Consulta as tabelas de sockets do kernel (porta local de origem → UID) e
/// traduz o UID para pacote/rótulo via `PackageManager`. Nenhuma permissão
/// especial é necessária; quando a porta não pode ser atribuída com segurança,
/// retorna null e a UI exibe "App não identificado".
class UidResolver(
    private val packageManager: PackageManager?,
    private val procRoot: File = File("/proc"),
    private val cacheTtlMs: Long = 2000L,
) {
    data class AppIdentity(
        val uid: Int,
        val packageName: String?,
        val appLabel: String?,
    )

    private val scanLock = Any()
    private var lastScanMs = 0L
    private var socketsByPort: Map<Int, List<ProcSocket>> = emptyMap()
    private val identityCache = ConcurrentHashMap<Int, CachedIdentity>()

    private data class CachedIdentity(val value: AppIdentity?, val expiresAtMs: Long)

    fun resolve(localPort: Int): AppIdentity? {
        val now = System.currentTimeMillis()
        val cached = identityCache[localPort]
        if (cached != null && cached.expiresAtMs > now) return cached.value

        refreshTablesIfNeeded(now)
        val candidates = socketsByPort[localPort].orEmpty().map { it.uid }.distinct()
        val identity = when (candidates.size) {
            1 -> candidates.first().takeIf { it >= FIRST_APP_UID }?.let { resolveUid(it) }
            else -> null // porta compartilhada entre UIDs ou ausente: não atribuir
        }
        identityCache[localPort] = CachedIdentity(identity, now + cacheTtlMs)
        return identity
    }

    fun clearCache() {
        synchronized(scanLock) {
            lastScanMs = 0L
            socketsByPort = emptyMap()
        }
        identityCache.clear()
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

    private fun resolveUid(uid: Int): AppIdentity {
        val pm = packageManager ?: return AppIdentity(uid, null, null)
        val packages = runCatching { pm.getPackagesForUid(uid) }.getOrNull()
        val pkg = packages?.firstOrNull()
        val label = pkg?.let {
            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString() }.getOrNull()
        }
        return AppIdentity(uid, pkg, label)
    }

    private companion object {
        /// UIDs de aplicativos instalados começam em 10000 no Android.
        const val FIRST_APP_UID = 10_000
    }
}
