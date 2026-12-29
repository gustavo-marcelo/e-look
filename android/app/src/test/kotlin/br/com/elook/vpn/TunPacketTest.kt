package br.com.elook.vpn

import br.com.elook.dns.DnsMessageTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TunPacketTest {
    private val deviceIp = byteArrayOf(192.toByte(), 168.toByte(), 1.toByte(), 42.toByte())
    private val dnsIp = byteArrayOf(10.toByte(), 0.toByte(), 0.toByte(), 53.toByte())

    @Test
    fun `faz parse de pacote IPv4 UDP`() {
        val dns = DnsMessageTest.queryFor("doubleclick.net")
        val packet = buildUdpRequest(dns, srcPort = 45123)
        val parsed = TunPacket.parse(packet, packet.size)

        assertNotNull(parsed)
        assertEquals(TunPacket.PROTOCOL_UDP, parsed!!.protocol)
        assertArrayEquals(deviceIp, parsed.srcIp)
        assertArrayEquals(dnsIp, parsed.dstIp)
        assertEquals(45123, parsed.srcPort)
        assertEquals(53, parsed.dstPort)
        assertArrayEquals(dns, parsed.payload)
    }

    @Test
    fun `resposta UDP troca enderecos e portas e tem checksums validos`() {
        val dns = DnsMessageTest.queryFor("doubleclick.net")
        val request = TunPacket.parse(buildUdpRequest(dns, 51555), 20 + 8 + dns.size)!!
        val response = TunPacket.buildUdpResponse(request, dns)!!

        assertEquals(((response[0].toInt() ushr 4)), 4)
        assertEquals(20 + 8 + dns.size, TunPacket.readUShort(response, 2))
        assertEquals(0, TunPacket.ipv4Checksum(response.copyOfRange(0, 20)))
        assertArrayEquals(dnsIp, response.copyOfRange(12, 16))
        assertArrayEquals(deviceIp, response.copyOfRange(16, 20))
        assertEquals(53, TunPacket.readUShort(response, 20))
        assertEquals(51555, TunPacket.readUShort(response, 22))
        assertEquals(8 + dns.size, TunPacket.readUShort(response, 24))
        assertArrayEquals(
            dns,
            response.copyOfRange(28, response.size),
        )
        assertNotNull(TunPacket.verifyTransportChecksum(
            dnsIp,
            deviceIp,
            TunPacket.PROTOCOL_UDP,
            response.copyOfRange(20, response.size),
        ))
        assertEquals(
            true,
            TunPacket.verifyTransportChecksum(
                dnsIp,
                deviceIp,
                TunPacket.PROTOCOL_UDP,
                response.copyOfRange(20, response.size),
            ),
        )
    }

    @Test
    fun `resposta TCP inclui prefixo de tamanho e checksum valido`() {
        val dns = DnsMessageTest.queryFor("example.com", qtype = 28)
        val tcpRequest = buildTcpRequest(byteArrayOf(0, dns.size.toByte()) + dns, seq = 100L, ack = 200L)
        val request = TunPacket.parse(tcpRequest, tcpRequest.size)!!
        val response = TunPacket.buildTcpResponse(request, dns)!!

        assertEquals(TunPacket.PROTOCOL_TCP, response[9].toInt() and 0xFF)
        assertEquals(0, TunPacket.ipv4Checksum(response.copyOfRange(0, 20)))
        assertEquals(53, TunPacket.readUShort(response, 20))
        assertEquals(200L, uint32(response, 24)) // seq = ack da requisição
        assertEquals(100L + request.payload.size, uint32(response, 28)) // ack = seq + len
        assertEquals(dns.size, TunPacket.readUShort(response, 40))
        assertArrayEquals(dns, response.copyOfRange(42, response.size))
        assertEquals(
            0,
            TunPacket.transportChecksum(
                dnsIp,
                deviceIp,
                TunPacket.PROTOCOL_TCP,
                response.copyOfRange(20, response.size),
            ),
        )
    }

    @Test
    fun `ignora pacotes malformados e nao IPv4`() {
        assertNull(TunPacket.parse(byteArrayOf(0x60) + ByteArray(40), 41))
        assertNull(TunPacket.parse(ByteArray(10), 10))
        assertNull(TunPacket.parse(ByteArray(20), 20)) // protocolo 0
    }

    private fun buildUdpRequest(dns: ByteArray, srcPort: Int): ByteArray {
        val udp = ByteArray(8 + dns.size)
        writeUShort(udp, 0, srcPort)
        writeUShort(udp, 2, 53)
        writeUShort(udp, 4, udp.size)
        System.arraycopy(dns, 0, udp, 8, dns.size)
        writeUShort(udp, 6, TunPacket.transportChecksum(deviceIp, dnsIp, TunPacket.PROTOCOL_UDP, udp))

        return ipHeader(20 + udp.size, TunPacket.PROTOCOL_UDP) + udp
    }

    private fun buildTcpRequest(payload: ByteArray, seq: Long, ack: Long): ByteArray {
        val tcp = ByteArray(20 + payload.size)
        writeUShort(tcp, 0, 49111)
        writeUShort(tcp, 2, 53)
        writeUInt(tcp, 4, seq)
        writeUInt(tcp, 8, ack)
        tcp[12] = 0x50
        tcp[13] = 0x18
        writeUShort(tcp, 14, 8192)
        System.arraycopy(payload, 0, tcp, 20, payload.size)
        writeUShort(tcp, 16, TunPacket.transportChecksum(deviceIp, dnsIp, TunPacket.PROTOCOL_TCP, tcp))

        return ipHeader(20 + tcp.size, TunPacket.PROTOCOL_TCP) + tcp
    }

    private fun ipHeader(totalLength: Int, protocol: Int): ByteArray {
        val header = ByteArray(20)
        header[0] = 0x45
        writeUShort(header, 2, totalLength)
        header[8] = 64
        header[9] = protocol.toByte()
        System.arraycopy(deviceIp, 0, header, 12, 4)
        System.arraycopy(dnsIp, 0, header, 16, 4)
        writeUShort(header, 10, TunPacket.ipv4Checksum(header))
        return header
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
