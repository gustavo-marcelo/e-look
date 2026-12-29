package ai.espalha.elook.dns

/// Resposta "domínio não existe" (RCODE 3) usada para domínios bloqueados.
object NxDomainBuilder {
    fun build(request: DnsMessage): ByteArray =
        DnsResponseBuilder.build(request, DnsCodec.RCODE_NXDOMAIN)

    fun servfail(request: DnsMessage): ByteArray =
        DnsResponseBuilder.build(request, DnsCodec.RCODE_SERVFAIL)
}
