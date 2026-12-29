package ai.espalha.elook.dns

/// Pergunta DNS extraída da seção de perguntas.
data class DnsQuestion(
    /// Bytes crus da pergunta (QNAME + QTYPE + QCLASS), prontos para ecoar na resposta.
    val raw: ByteArray,
    /// Nome legível sem o ponto final (ex.: "ads.exemplo.com").
    val name: String,
    val qtype: Int,
    val qclass: Int,
)

/// Mensagem DNS (apenas o cabeçalho e a primeira pergunta são necessários ao filtro).
data class DnsMessage(
    val id: Int,
    val flags: Int,
    val question: DnsQuestion?,
)

/// Parser e constantes de mensagens DNS (RFC 1035).
object DnsCodec {
    const val CLASS_IN = 1
    const val TYPE_A = 1
    const val TYPE_AAAA = 28
    const val RCODE_NOERROR = 0
    const val RCODE_SERVFAIL = 2
    const val RCODE_NXDOMAIN = 3

    private const val MAX_POINTER_JUMPS = 32

    /// Faz o parse de uma mensagem DNS; retorna null se estiver truncada ou malformada.
    fun parse(data: ByteArray): DnsMessage? {
        if (data.size < 12) return null

        val id = readUShort(data, 0)
        val flags = readUShort(data, 2)
        val qdCount = readUShort(data, 4)

        if (qdCount == 0) return DnsMessage(id, flags, null)

        val nameResult = readName(data, 12) ?: return null
        val (name, afterName, rawNameLength) = nameResult
        if (afterName + 4 > data.size) return null

        val qtype = readUShort(data, afterName)
        val qclass = readUShort(data, afterName + 2)

        // O QNAME é ecoado byte a byte (incluindo ponteiros de compressão, que
        // apontam para o offset 12 e continuam válidos na resposta construída).
        val rawQuestion = ByteArray(rawNameLength + 4)
        System.arraycopy(data, 12, rawQuestion, 0, rawNameLength)
        writeUShort(rawQuestion, rawNameLength, qtype)
        writeUShort(rawQuestion, rawNameLength + 2, qclass)

        return DnsMessage(
            id = id,
            flags = flags,
            question = DnsQuestion(
                raw = rawQuestion,
                name = name,
                qtype = qtype,
                qclass = qclass,
            ),
        )
    }

    fun qtypeName(qtype: Int): String = when (qtype) {
        TYPE_A -> "A"
        TYPE_AAAA -> "AAAA"
        2 -> "NS"
        5 -> "CNAME"
        15 -> "MX"
        16 -> "TXT"
        33 -> "SRV"
        41 -> "OPT"
        65 -> "HTTPS"
        else -> "TYPE$qtype"
    }

    private data class NameRead(val name: String, val nextOffset: Int, val rawLength: Int)

    /// Decodifica um nome DNS, seguindo ponteiros de compressão RFC 1035 com limite de saltos.
    private fun readName(data: ByteArray, startOffset: Int): NameRead? {
        val labels = mutableListOf<String>()
        var offset = startOffset
        var nextOffset: Int? = null
        var jumps = 0
        var totalLength = 0

        while (offset < data.size) {
            val length = data[offset].toInt() and 0xFF
            if (length == 0) {
                if (nextOffset == null) nextOffset = offset + 1
                break
            }
            if ((length and 0xC0) == 0xC0) {
                if (offset + 1 >= data.size) return null
                val pointer = ((length and 0x3F) shl 8) or (data[offset + 1].toInt() and 0xFF)
                if (pointer < 12 || pointer >= data.size || ++jumps > MAX_POINTER_JUMPS) return null
                if (nextOffset == null) nextOffset = offset + 2
                offset = pointer
                continue
            }
            if ((length and 0xC0) != 0) return null // tipo de rótulo reservado
            val end = offset + 1 + length
            if (end > data.size) return null
            totalLength += length
            if (totalLength > 255) return null
            labels.add(String(data, offset + 1, length, Charsets.UTF_8))
            offset = end
        }

        val endOffset = nextOffset ?: return null
        return NameRead(labels.joinToString("."), endOffset, endOffset - startOffset)
    }

    fun readUShort(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
    }

    private fun writeUShort(data: ByteArray, offset: Int, value: Int) {
        data[offset] = ((value ushr 8) and 0xFF).toByte()
        data[offset + 1] = (value and 0xFF).toByte()
    }
}
