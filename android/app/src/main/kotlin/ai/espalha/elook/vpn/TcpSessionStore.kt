package ai.espalha.elook.vpn

/// Evento gerado ao processar um pacote TCP/53 da interface TUN.
sealed class TcpEvent {
    data object Ignore : TcpEvent()
    data class Reply(val packets: List<ByteArray>) : TcpEvent()
    data class DnsQuery(val dns: ByteArray) : TcpEvent()
}

/// Máquina de estados TCP mínima para DNS sobre TCP (RFC 1035 §4.2.2), sem pilha IP completa.
///
/// Gerencia handshake SYN/SYN-ACK/ACK, uma consulta DNS por conexão (com prefixo de 2 bytes),
/// segmentação de respostas maiores que o MTU e encerramento FIN/RST.
class TcpSessionStore(
    private val maxSegmentPayload: Int = VpnConfig.MTU - 20 - 20,
    private val maxSessions: Int = 256,
) {
    private class Session(
        var clientNextSeq: Long,
        var serverSeq: Long,
        var pending: ByteArray = ByteArray(0),
    )

    private val sessions = LinkedHashMap<Long, Session>()

    fun handle(request: IpPacket): TcpEvent {
        if (request.protocol != TunPacket.PROTOCOL_TCP || request.dstPort != 53) {
            return TcpEvent.Ignore
        }

        val key = sessionKey(request)
        val flags = request.tcpFlags
        if (flags and FLAG_RST != 0) {
            sessions.remove(key)
            return TcpEvent.Ignore
        }

        val isSyn = flags and FLAG_SYN != 0
        val isAck = flags and FLAG_ACK != 0
        val isFin = flags and FLAG_FIN != 0

        if (isSyn && !isAck) {
            // ISN do servidor = 0; SYN-ACK consome 1 byte de sequência.
            evictOldestIfFull()
            sessions[key] = Session(
                clientNextSeq = (request.tcpSeq + 1) and 0xFFFF_FFFFL,
                serverSeq = 1L,
            )
            val synAck = TunPacket.buildTcpPacket(
                request = request,
                payload = ByteArray(0),
                seq = 0L,
                ack = (request.tcpSeq + 1) and 0xFFFF_FFFFL,
                flags = FLAG_SYN or FLAG_ACK,
            )
            return TcpEvent.Reply(listOfNotNull(synAck))
        }

        val session = sessions[key] ?: return TcpEvent.Ignore

        if (isAck) {
            val confirmed = (request.tcpAck - session.serverSeq) and 0xFFFF_FFFFL
            if (confirmed in 1L..session.pending.size.toLong()) {
                val consumed = confirmed.toInt()
                session.pending = session.pending.copyOfRange(consumed, session.pending.size)
                session.serverSeq = (session.serverSeq + consumed) and 0xFFFF_FFFFL
            }
        }

        if (request.payload.isNotEmpty()) {
            session.clientNextSeq = (request.tcpSeq + request.payload.size) and 0xFFFF_FFFFL
            if (request.payload.size < 2) return TcpEvent.Ignore
            val dnsLength = TunPacket.readUShort(request.payload, 0)
            if (dnsLength < 12 || dnsLength > request.payload.size - 2) return TcpEvent.Ignore
            return TcpEvent.DnsQuery(request.payload.copyOfRange(2, 2 + dnsLength))
        }

        if (isFin) {
            sessions.remove(key)
            val finAck = TunPacket.buildTcpPacket(
                request = request,
                payload = ByteArray(0),
                seq = session.serverSeq,
                ack = (session.clientNextSeq + 1) and 0xFFFF_FFFFL,
                flags = FLAG_FIN or FLAG_ACK,
            )
            return TcpEvent.Reply(listOfNotNull(finAck))
        }

        return drain(request, session)
    }

    /// Enfileira a resposta DNS (com prefixo de 2 bytes) e devolve os segmentos iniciais.
    fun submitResponse(request: IpPacket, dnsResponse: ByteArray): List<ByteArray> {
        val session = sessions[sessionKey(request)] ?: return emptyList()
        val framed = ByteArray(2 + dnsResponse.size)
        framed[0] = ((dnsResponse.size ushr 8) and 0xFF).toByte()
        framed[1] = (dnsResponse.size and 0xFF).toByte()
        System.arraycopy(dnsResponse, 0, framed, 2, dnsResponse.size)
        session.pending = framed
        return drainSegments(request, session)
    }

    fun clear() {
        sessions.clear()
    }

    fun activeSessions(): Int = sessions.size

    private fun drain(request: IpPacket, session: Session): TcpEvent {
        val packets = drainSegments(request, session)
        return if (packets.isEmpty()) TcpEvent.Ignore else TcpEvent.Reply(packets)
    }

    /// Envia no máximo um segmento por chamada; o ACK do cliente libera o próximo.
    private fun drainSegments(request: IpPacket, session: Session): List<ByteArray> {
        if (session.pending.isEmpty()) return emptyList()
        val chunkSize = session.pending.size.coerceAtMost(maxSegmentPayload)
        val chunk = session.pending.copyOfRange(0, chunkSize)
        val packet = TunPacket.buildTcpPacket(
            request = request,
            payload = chunk,
            seq = session.serverSeq,
            ack = session.clientNextSeq,
            flags = FLAG_PSH or FLAG_ACK,
        ) ?: return emptyList()
        session.pending = session.pending.copyOfRange(chunkSize, session.pending.size)
        session.serverSeq = (session.serverSeq + chunkSize) and 0xFFFF_FFFFL
        return listOf(packet)
    }

    private fun evictOldestIfFull() {
        if (sessions.size >= maxSessions) {
            sessions.keys.firstOrNull()?.let { sessions.remove(it) }
        }
    }

    private fun sessionKey(packet: IpPacket): Long {
        var hash = 14695981039346656037UL // FNV-1a 64-bit offset basis
        for (byte in packet.srcIp + packet.dstIp) {
            hash = (hash xor byte.toUByte().toULong()) * 1099511628211UL
        }
        for (port in intArrayOf(packet.srcPort, packet.dstPort)) {
            hash = (hash xor port.toULong()) * 1099511628211UL
        }
        return hash.toLong()
    }

    companion object {
        private const val FLAG_FIN = 0x01
        private const val FLAG_SYN = 0x02
        private const val FLAG_RST = 0x04
        private const val FLAG_PSH = 0x08
        private const val FLAG_ACK = 0x10
    }
}
