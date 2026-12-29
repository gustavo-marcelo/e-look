package ai.espalha.elook.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class DnsMessageTest {
    @Test
    fun `faz parse de consulta A`() {
        val query = queryFor("ads.exemplo.com", DnsCodec.TYPE_A, id = 0x1234)
        val message = DnsCodec.parse(query)

        assertNotNull(message)
        assertEquals(0x1234, message!!.id)
        assertEquals(0x0100, message.flags)
        assertEquals("ads.exemplo.com", message.question?.name)
        assertEquals(DnsCodec.TYPE_A, message.question?.qtype)
        assertEquals(DnsCodec.CLASS_IN, message.question?.qclass)
    }

    @Test
    fun `rejeita mensagem truncada ou sem perguntas`() {
        assertNull(DnsCodec.parse(byteArrayOf(1, 2, 3)))
        val headerOnly = byteArrayOf(0, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        val message = DnsCodec.parse(headerOnly)
        assertNotNull(message)
        assertNull(message!!.question)
    }

    @Test
    fun `detecta ponteiro circular sem travar`() {
        val out = ByteArrayOutputStream()
        writeUShort(out, 0xABCD)
        writeUShort(out, 0x0100)
        writeUShort(out, 1)
        writeUShort(out, 0)
        writeUShort(out, 0)
        writeUShort(out, 0)
        // Ponteiro para o próprio offset 12 (loop).
        writeUShort(out, 0xC00C)
        writeUShort(out, DnsCodec.TYPE_A)
        writeUShort(out, DnsCodec.CLASS_IN)

        assertNull(DnsCodec.parse(out.toByteArray()))
    }

    @Test
    fun `rejeita ponteiro apontando para o cabecalho`() {
        val out = ByteArrayOutputStream()
        writeUShort(out, 0xABCD)
        writeUShort(out, 0x0100)
        writeUShort(out, 1)
        writeUShort(out, 0)
        writeUShort(out, 0)
        writeUShort(out, 0)
        // Ponteiro para dentro do cabeçalho (offset 4 < 12): inválido.
        writeUShort(out, 0xC004)
        writeUShort(out, DnsCodec.TYPE_A)
        writeUShort(out, DnsCodec.CLASS_IN)

        assertNull(DnsCodec.parse(out.toByteArray()))
    }

    @Test
    fun `ecoar pergunta preserva bytes exatos do QNAME e QTYPE`() {
        val query = queryFor("a.exemplo.com", DnsCodec.TYPE_AAAA, id = 0xABCD)
        val request = DnsCodec.parse(query)!!
        val response = NxDomainBuilder.build(request)
        val parsed = DnsCodec.parse(response)!!

        assertEquals(0xABCD, parsed.id)
        assertEquals("a.exemplo.com", parsed.question?.name)
        assertEquals(DnsCodec.TYPE_AAAA, parsed.question?.qtype)
        assertEquals(request.question?.raw?.toList(), parsed.question?.raw?.toList())
    }

    @Test
    fun `nomeia tipos de registro comuns`() {
        assertEquals("A", DnsCodec.qtypeName(1))
        assertEquals("AAAA", DnsCodec.qtypeName(28))
        assertEquals("HTTPS", DnsCodec.qtypeName(65))
        assertEquals("TYPE999", DnsCodec.qtypeName(999))
    }

    companion object {
        fun queryFor(domain: String, qtype: Int = DnsCodec.TYPE_A, id: Int = 0x4242): ByteArray {
            val out = ByteArrayOutputStream()
            writeUShort(out, id)
            writeUShort(out, 0x0100)
            writeUShort(out, 1)
            writeUShort(out, 0)
            writeUShort(out, 0)
            writeUShort(out, 0)
            for (label in domain.split('.')) {
                val bytes = label.toByteArray(Charsets.US_ASCII)
                out.write(bytes.size)
                out.write(bytes)
            }
            out.write(0)
            writeUShort(out, qtype)
            writeUShort(out, DnsCodec.CLASS_IN)
            return out.toByteArray()
        }

        fun writeUShort(out: ByteArrayOutputStream, value: Int) {
            out.write((value ushr 8) and 0xFF)
            out.write(value and 0xFF)
        }
    }
}
