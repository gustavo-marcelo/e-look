package ai.espalha.elook.vpn

/// Pacote IP extraído da interface TUN, já com transporte (UDP/TCP) decodificado.
data class IpPacket(
    val protocol: Int,
    val srcIp: ByteArray,
    val dstIp: ByteArray,
    val srcPort: Int,
    val dstPort: Int,
    /// Para UDP: payload DNS puro. Para TCP: prefixo de 2 bytes + payload DNS.
    val payload: ByteArray,
    val tcpSeq: Long = 0L,
    val tcpAck: Long = 0L,
    val tcpFlags: Int = 0,
)

/// Leitura e construção de pacotes IPv4/UDP/TCP para a interface TUN.
object TunPacket {
    const val PROTOCOL_UDP = 17
    const val PROTOCOL_TCP = 6

    fun parse(raw: ByteArray, length: Int): IpPacket? {
        if (length < 20 || (raw[0].toInt() ushr 4) != 4) return null // apenas IPv4

        val ihl = (raw[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl) return null

        val totalLength = readUShort(raw, 2)
        if (totalLength < ihl || totalLength > length) return null

        val protocol = raw[9].toInt() and 0xFF
        val srcIp = raw.copyOfRange(12, 16)
        val dstIp = raw.copyOfRange(16, 20)

        return when (protocol) {
            PROTOCOL_UDP -> parseUdp(raw, ihl, totalLength, srcIp, dstIp)
            PROTOCOL_TCP -> parseTcp(raw, ihl, totalLength, srcIp, dstIp)
            else -> null
        }
    }

    private fun parseUdp(
        raw: ByteArray,
        ihl: Int,
        totalLength: Int,
        srcIp: ByteArray,
        dstIp: ByteArray,
    ): IpPacket? {
        if (totalLength < ihl + 8) return null
        val udpLength = readUShort(raw, ihl + 4)
        if (udpLength < 8 || ihl + udpLength > totalLength) return null

        return IpPacket(
            protocol = PROTOCOL_UDP,
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = readUShort(raw, ihl),
            dstPort = readUShort(raw, ihl + 2),
            payload = raw.copyOfRange(ihl + 8, ihl + udpLength),
        )
    }

    private fun parseTcp(
        raw: ByteArray,
        ihl: Int,
        totalLength: Int,
        srcIp: ByteArray,
        dstIp: ByteArray,
    ): IpPacket? {
        if (totalLength < ihl + 20) return null
        val dataOffset = ((raw[ihl + 12].toInt() and 0xFF) ushr 4) * 4
        if (dataOffset < 20 || ihl + dataOffset > totalLength) return null

        return IpPacket(
            protocol = PROTOCOL_TCP,
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = readUShort(raw, ihl),
            dstPort = readUShort(raw, ihl + 2),
            tcpSeq = readUInt(raw, ihl + 4),
            tcpAck = readUInt(raw, ihl + 8),
            tcpFlags = raw[ihl + 13].toInt() and 0xFF,
            payload = raw.copyOfRange(ihl + dataOffset, totalLength),
        )
    }

    fun buildUdpResponse(request: IpPacket, dnsResponse: ByteArray): ByteArray? {
        val maxDns = VpnConfig.MTU - 20 - 8
        if (dnsResponse.size > maxDns) return null

        val srcIp = request.dstIp // 10.0.0.53
        val dstIp = request.srcIp // IP original do dispositivo

        val ipHeader = ByteArray(20)
        ipHeader[0] = 0x45
        writeUShort(ipHeader, 2, 20 + 8 + dnsResponse.size)
        writeUShort(ipHeader, 4, 0x0001)
        writeUShort(ipHeader, 6, 0x0000)
        ipHeader[8] = 64
        ipHeader[9] = PROTOCOL_UDP.toByte()
        System.arraycopy(srcIp, 0, ipHeader, 12, 4)
        System.arraycopy(dstIp, 0, ipHeader, 16, 4)
        writeUShort(ipHeader, 10, ipv4Checksum(ipHeader))

        val udp = ByteArray(8)
        writeUShort(udp, 0, 53)
        writeUShort(udp, 2, request.srcPort)
        writeUShort(udp, 4, 8 + dnsResponse.size)
        val segment = ByteArray(udp.size + dnsResponse.size)
        System.arraycopy(udp, 0, segment, 0, udp.size)
        System.arraycopy(dnsResponse, 0, segment, udp.size, dnsResponse.size)
        writeUShort(segment, 6, transportChecksum(srcIp, dstIp, PROTOCOL_UDP, segment))

        return ipHeader + segment
    }

    /// Resposta TCP/53 de consulta única (PSH|ACK, sem estado de conexão).
    fun buildTcpResponse(request: IpPacket, dnsResponse: ByteArray): ByteArray? {
        val maxDns = VpnConfig.MTU - 20 - 20 - 2
        if (dnsResponse.size > maxDns) return null
        val framed = ByteArray(2 + dnsResponse.size)
        writeUShort(framed, 0, dnsResponse.size)
        System.arraycopy(dnsResponse, 0, framed, 2, dnsResponse.size)
        return buildTcpPacket(
            request = request,
            payload = framed,
            seq = request.tcpAck,
            ack = (request.tcpSeq + request.payload.size) and 0xFFFF_FFFFL,
            flags = 0x18, // PSH | ACK
        )
    }

    /// Constrói um segmento TCP/53 genérico (SYN-ACK, dados, FIN-ACK) com checksums válidos.
    fun buildTcpPacket(
        request: IpPacket,
        payload: ByteArray,
        seq: Long,
        ack: Long,
        flags: Int,
    ): ByteArray? {
        if (payload.size > VpnConfig.MTU - 20 - 20) return null

        val srcIp = request.dstIp
        val dstIp = request.srcIp

        val ipHeader = ByteArray(20)
        ipHeader[0] = 0x45
        writeUShort(ipHeader, 2, 20 + 20 + payload.size)
        writeUShort(ipHeader, 4, 0x0001)
        writeUShort(ipHeader, 6, 0x0000)
        ipHeader[8] = 64
        ipHeader[9] = PROTOCOL_TCP.toByte()
        System.arraycopy(srcIp, 0, ipHeader, 12, 4)
        System.arraycopy(dstIp, 0, ipHeader, 16, 4)
        writeUShort(ipHeader, 10, ipv4Checksum(ipHeader))

        val segment = ByteArray(20 + payload.size)
        writeUShort(segment, 0, 53)
        writeUShort(segment, 2, request.srcPort)
        writeUInt(segment, 4, seq and 0xFFFF_FFFFL)
        writeUInt(segment, 8, ack and 0xFFFF_FFFFL)
        segment[12] = 0x50 // data offset = 5 palavras (20 bytes)
        segment[13] = flags.toByte()
        writeUShort(segment, 14, 8192)
        writeUShort(segment, 16, 0)
        System.arraycopy(payload, 0, segment, 20, payload.size)
        writeUShort(segment, 16, transportChecksum(srcIp, dstIp, PROTOCOL_TCP, segment))

        return ipHeader + segment
    }

    /// Verifica o checksum de transporte (soma de 16 bits em complemento de 1).
    fun verifyTransportChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        protocol: Int,
        segment: ByteArray,
    ): Boolean {
        if (segment.size < 8) return false
        val pseudo = ByteArray(12)
        System.arraycopy(srcIp, 0, pseudo, 0, 4)
        System.arraycopy(dstIp, 0, pseudo, 4, 4)
        pseudo[9] = protocol.toByte()
        writeUShort(pseudo, 10, segment.size)

        var sum = onesComplementSum(pseudo, 0, pseudo.size)
        sum = onesComplementSum(segment, 0, segment.size, sum)
        return (sum and 0xFFFF) == 0xFFFF
    }

    fun ipv4Checksum(header: ByteArray): Int =
        (onesComplementSum(header, 0, 20).inv()) and 0xFFFF

    fun transportChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        protocol: Int,
        segment: ByteArray,
    ): Int {
        val pseudo = ByteArray(12)
        System.arraycopy(srcIp, 0, pseudo, 0, 4)
        System.arraycopy(dstIp, 0, pseudo, 4, 4)
        pseudo[9] = protocol.toByte()
        writeUShort(pseudo, 10, segment.size)

        var sum = onesComplementSum(pseudo, 0, pseudo.size)
        sum = onesComplementSum(segment, 0, segment.size, sum)
        val result = (sum.inv()) and 0xFFFF
        return if (result == 0) 0xFFFF else result
    }

    private fun onesComplementSum(data: ByteArray, offset: Int, length: Int, initial: Int = 0): Int {
        var sum = initial
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) sum += (data[i].toInt() and 0xFF) shl 8
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum and 0xFFFF
    }

    fun readUShort(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

    private fun readUInt(data: ByteArray, offset: Int): Long {
        return ((data[offset].toInt() and 0xFF).toLong() shl 24) or
            ((data[offset + 1].toInt() and 0xFF).toLong() shl 16) or
            ((data[offset + 2].toInt() and 0xFF).toLong() shl 8) or
            (data[offset + 3].toInt() and 0xFF).toLong()
    }

    private fun writeUShort(data: ByteArray, offset: Int, value: Int) {
        data[offset] = ((value ushr 8) and 0xFF).toByte()
        data[offset + 1] = (value and 0xFF).toByte()
    }

    private fun writeUInt(data: ByteArray, offset: Int, value: Long) {
        data[offset] = ((value ushr 24) and 0xFF).toByte()
        data[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        data[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        data[offset + 3] = (value and 0xFF).toByte()
    }
}
