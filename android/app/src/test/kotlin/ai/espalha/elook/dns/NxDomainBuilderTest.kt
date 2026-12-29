package ai.espalha.elook.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import ai.espalha.elook.vpn.TunPacket

class NxDomainBuilderTest {
    @Test
    fun `resposta NXDOMAIN preserva ID, RD e pergunta`() {
        val query = DnsMessageTest.queryFor("ads.doubleclick.net", id = 0xBEEF)
        val request = DnsCodec.parse(query)!!
        val response = NxDomainBuilder.build(request)
        val parsed = DnsCodec.parse(response)

        assertNotNull(parsed)
        assertEquals(0xBEEF, parsed!!.id)
        assertEquals("ads.doubleclick.net", parsed.question?.name)
        // QR=1, AA=1, RD=1, RA=1, RCODE=3
        assertEquals(0x8583, parsed.flags)
        // QDCOUNT=1, ANCOUNT=0, NSCOUNT=1 (SOA), ARCOUNT=0
        assertEquals(1, TunPacket.readUShort(response, 4))
        assertEquals(0, TunPacket.readUShort(response, 6))
        assertEquals(1, TunPacket.readUShort(response, 8))
        assertEquals(0, TunPacket.readUShort(response, 10))
    }

    @Test
    fun `resposta SERVFAIL usa RCODE 2`() {
        val request = DnsCodec.parse(DnsMessageTest.queryFor("example.com"))!!
        val parsed = DnsCodec.parse(NxDomainBuilder.servfail(request))
        assertNotNull(parsed)
        assertEquals(0x8582, parsed!!.flags)
    }

    @Test
    fun `SOA de autoridade usa TTL zero para efeito imediato`() {
        val request = DnsCodec.parse(DnsMessageTest.queryFor("ads.exemplo.com"))!!
        val response = NxDomainBuilder.build(request)
        // Pergunta: 1("ads")+1+3+1+7+1+3+1+2("net"=3) ...usa tamanho dinâmico:
        val questionEnd = 12 + request.question!!.raw.size
        // SOA: ponteiro(2) + TYPE(2) + CLASS(2) + TTL(4)
        val ttlOffset = questionEnd + 6
        assertEquals(
            0,
            (response[ttlOffset].toInt() shl 24) or
                ((response[ttlOffset + 1].toInt() and 0xFF) shl 16) or
                ((response[ttlOffset + 2].toInt() and 0xFF) shl 8) or
                (response[ttlOffset + 3].toInt() and 0xFF),
        )
    }
}
