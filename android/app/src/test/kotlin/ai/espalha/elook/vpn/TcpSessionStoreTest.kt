package ai.espalha.elook.vpn

import ai.espalha.elook.dns.DnsCodec
import ai.espalha.elook.dns.DnsMessageTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TcpSessionStoreTest {
    private val deviceIp = byteArrayOf(192.toByte(), 168.toByte(), 1.toByte(), 42.toByte())
    private val dnsIp = byteArrayOf(10.toByte(), 0.toByte(), 0.toByte(), 53.toByte())

    @Test
    fun `handshake SYN recebe SYN-ACK com numeros sequenciais corretos`() {
        val store = TcpSessionStore()
        val syn = tcpPacket(srcPort = 49111, seq = 1000L, ack = 0L, flags = 0x02)

        val event = store.handle(syn)
        assertTrue(event is TcpEvent.Reply)
        val reply = (event as TcpEvent.Reply).packets.single()
        assertEquals(0x12, reply[33].toInt() and 0xFF) // SYN | ACK
        assertEquals(53, TunPacket.readUShort(reply, 20))
        assertEquals(49111, TunPacket.readUShort(reply, 22))
        assertEquals(0L, uint32(reply, 24)) // seq = ISN do servidor
        assertEquals(1001L, uint32(reply, 28)) // ack = seq do cliente + 1
        assertEquals(
            true,
            TunPacket.verifyTransportChecksum(
                dnsIp,
                deviceIp,
                TunPacket.PROTOCOL_TCP,
                reply.copyOfRange(20, reply.size),
            ),
        )
        assertEquals(1, store.activeSessions())
    }

    @Test
    fun `consulta DNS sobre TCP usa prefixo de dois bytes e devolve resposta enquadrada`() {
        val store = TcpSessionStore()
        val syn = tcpPacket(srcPort = 49111, seq = 1000L, ack = 0L, flags = 0x02)
        store.handle(syn)
        store.handle(tcpPacket(srcPort = 49111, seq = 1001L, ack = 1L, flags = 0x10))

        val dns = DnsMessageTest.queryFor("doubleclick.net")
        val framed = byteArrayOf((dns.size ushr 8).toByte(), dns.size.toByte()) + dns
        val data = tcpPacket(
            srcPort = 49111,
            seq = 1001L,
            ack = 1L,
            flags = 0x18, // PSH | ACK
            payload = framed,
        )
        val event = store.handle(data)
        assertTrue(event is TcpEvent.DnsQuery)
        assertEquals("doubleclick.net", DnsCodec.parse((event as TcpEvent.DnsQuery).dns)?.question?.name)

        val response = DnsMessageTest.queryFor("doubleclick.net", id = 0x4242)
        val packets = store.submitResponse(data, response)
        assertEquals(1, packets.size)
        val packet = packets.single()
        assertEquals(0x18, packet[33].toInt() and 0xFF)
        assertEquals(1L, uint32(packet, 24)) // seq = 1 (após SYN-ACK)
        assertEquals(1001L + framed.size, uint32(packet, 28)) // ack = próximo seq do cliente
        assertEquals(response.size, TunPacket.readUShort(packet, 40))
        assertEquals(
            true,
            TunPacket.verifyTransportChecksum(
                dnsIp,
                deviceIp,
                TunPacket.PROTOCOL_TCP,
                packet.copyOfRange(20, packet.size),
            ),
        )
    }

    @Test
    fun `resposta maior que MTU eh segmentada e confirmada por ACK`() {
        val store = TcpSessionStore(maxSegmentPayload = 64)
        val syn = tcpPacket(srcPort = 50000, seq = 200L, ack = 0L, flags = 0x02)
        store.handle(syn)
        val data = tcpPacket(
            srcPort = 50000,
            seq = 201L,
            ack = 1L,
            flags = 0x18,
            payload = byteArrayOf(0, 12) + ByteArray(12),
        )
        store.handle(data)

        val first = store.submitResponse(data, ByteArray(150) { it.toByte() })
        assertEquals(1, first.size)
        assertEquals(64, first.single().size - 40)
        assertEquals(1L, uint32(first.single(), 24))

        val ack = tcpPacket(srcPort = 50000, seq = 213L, ack = 65L, flags = 0x10)
        val second = store.handle(ack)
        assertTrue(second is TcpEvent.Reply)
        assertEquals(64, (second as TcpEvent.Reply).packets.single().size - 40)
        assertEquals(65L, uint32(second.packets.single(), 24))

        val ack2 = tcpPacket(srcPort = 50000, seq = 213L, ack = 129L, flags = 0x10)
        val third = store.handle(ack2)
        assertTrue(third is TcpEvent.Reply)
        // 2 bytes de prefixo + 150 de DNS = 152; restante = 152 - 128 = 24
        assertEquals(24, (third as TcpEvent.Reply).packets.single().size - 40)
    }

    @Test
    fun `FIN encerra sessao e RST remove sessao`() {
        val store = TcpSessionStore()
        store.handle(tcpPacket(srcPort = 51000, seq = 5L, ack = 0L, flags = 0x02))
        val finAck = store.handle(tcpPacket(srcPort = 51000, seq = 6L, ack = 1L, flags = 0x11))
        assertTrue(finAck is TcpEvent.Reply)
        assertEquals(0x11, (finAck as TcpEvent.Reply).packets.single()[33].toInt() and 0xFF)
        assertEquals(0, store.activeSessions())

        store.handle(tcpPacket(srcPort = 51000, seq = 5L, ack = 0L, flags = 0x02))
        store.handle(tcpPacket(srcPort = 51000, seq = 6L, ack = 1L, flags = 0x04))
        assertEquals(0, store.activeSessions())
    }

    @Test
    fun `ignora dados malformados e pacotes de outras portas`() {
        val store = TcpSessionStore()
        assertFalse(store.handle(tcpPacket(srcPort = 51000, seq = 5L, ack = 0L, flags = 0x02, dstPort = 443)) is TcpEvent.DnsQuery)

        val dns = DnsMessageTest.queryFor("example.com")
        val badFrame = byteArrayOf(0xFF.toByte(), 0xFF.toByte()) + dns
        val event = store.handle(
            tcpPacket(srcPort = 51000, seq = 6L, ack = 1L, flags = 0x18, payload = badFrame),
        )
        assertEquals(TcpEvent.Ignore, event)
    }

    private fun tcpPacket(
        srcPort: Int,
        seq: Long,
        ack: Long,
        flags: Int,
        payload: ByteArray = ByteArray(0),
        dstPort: Int = 53,
    ): IpPacket {
        val tcp = ByteArray(20 + payload.size)
        writeUShort(tcp, 0, srcPort)
        writeUShort(tcp, 2, dstPort)
        writeUInt(tcp, 4, seq)
        writeUInt(tcp, 8, ack)
        tcp[12] = 0x50
        tcp[13] = flags.toByte()
        System.arraycopy(payload, 0, tcp, 20, payload.size)
        return IpPacket(
            protocol = TunPacket.PROTOCOL_TCP,
            srcIp = deviceIp,
            dstIp = dnsIp,
            srcPort = srcPort,
            dstPort = dstPort,
            payload = payload,
            tcpSeq = seq,
            tcpAck = ack,
            tcpFlags = flags,
        )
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

    private fun uint32(data: ByteArray, offset: Int): Long {
        return ((data[offset].toInt() and 0xFF).toLong() shl 24) or
            ((data[offset + 1].toInt() and 0xFF).toLong() shl 16) or
            ((data[offset + 2].toInt() and 0xFF).toLong() shl 8) or
            (data[offset + 3].toInt() and 0xFF).toLong()
    }
}
