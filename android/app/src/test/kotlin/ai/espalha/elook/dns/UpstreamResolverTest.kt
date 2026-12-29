package ai.espalha.elook.dns

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpstreamResolverTest {
    @Test
    fun `identifica literais IPv4 e IPv6 sem consultar o DNS do sistema`() {
        assertTrue(UpstreamResolver.isIpLiteral("1.1.1.1"))
        assertTrue(UpstreamResolver.isIpLiteral("9.9.9.9"))
        assertTrue(UpstreamResolver.isIpLiteral("2606:4700:4700::1111"))
        assertTrue(UpstreamResolver.isIpLiteral("[2606:4700:4700::1111]"))
    }

    @Test
    fun `hostnames nao sao tratados como literais`() {
        assertFalse(UpstreamResolver.isIpLiteral("dns.google"))
        assertFalse(UpstreamResolver.isIpLiteral("cloudflare-dns.com"))
        assertFalse(UpstreamResolver.isIpLiteral("999.999.999.999"))
    }
}
