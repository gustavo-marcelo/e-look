package ai.espalha.elook.dns

import java.io.ByteArrayOutputStream

/// Constrói respostas DNS sintéticas (NXDOMAIN, SERVFAIL) preservando ID e pergunta.
object DnsResponseBuilder {
    private const val FLAG_QR = 0x8000
    private const val FLAG_AA = 0x0400
    private const val FLAG_RA = 0x0080
    private const val FLAG_RD = 0x0100
    private const val RCODE_MASK = 0x000F

    /// TTL 0 na autoridade (SOA) evita cache negativo e garante efeito imediato
    /// ao adicionar/remover uma regra, sem reiniciar o VPN.
    private const val NEGATIVE_TTL_SECONDS = 0L

    fun build(request: DnsMessage, rcode: Int): ByteArray {
        val question = request.question ?: return ByteArray(0)
        val out = ByteArrayOutputStream(128)

        val flags = (request.flags and FLAG_RD) or FLAG_QR or FLAG_AA or FLAG_RA or (rcode and RCODE_MASK)
        writeUShort(out, request.id)
        writeUShort(out, flags)
        writeUShort(out, 1) // QDCOUNT
        writeUShort(out, 0) // ANCOUNT
        writeUShort(out, 1) // NSCOUNT (SOA)
        writeUShort(out, 0) // ARCOUNT
        out.write(question.raw)

        // Nome do titular comprimido por ponteiro para o QNAME na posição 12.
        writeUShort(out, 0xC00C)
        writeUShort(out, 6) // TYPE SOA
        writeUShort(out, DnsCodec.CLASS_IN)
        writeInt(out, NEGATIVE_TTL_SECONDS)

        val soaRdata = buildSoaRdata()
        writeUShort(out, soaRdata.size)
        out.write(soaRdata)

        return out.toByteArray()
    }

    private fun buildSoaRdata(): ByteArray {
        val out = ByteArrayOutputStream(96)
        writeLabeledName(out, "elook.invalid")
        writeLabeledName(out, "hostmaster.elook.invalid")
        writeInt(out, 1L) // SERIAL
        writeInt(out, 0L) // REFRESH
        writeInt(out, 0L) // RETRY
        writeInt(out, 0L) // EXPIRE
        writeInt(out, NEGATIVE_TTL_SECONDS) // MINIMUM
        return out.toByteArray()
    }

    private fun writeLabeledName(out: ByteArrayOutputStream, domain: String) {
        for (label in domain.split('.')) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0)
    }

    private fun writeUShort(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun writeInt(out: ByteArrayOutputStream, value: Long) {
        out.write(((value ushr 24) and 0xFF).toInt())
        out.write(((value ushr 16) and 0xFF).toInt())
        out.write(((value ushr 8) and 0xFF).toInt())
        out.write((value and 0xFF).toInt())
    }
}
