package ai.espalha.elook.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BlocklistImporterTest {
    @Test
    fun `normaliza dominios validos e rejeita invalidos`() {
        assertEquals("ads.exemplo.com.br", BlocklistImporter.normalize("  ADS.Exemplo.COM.BR.  "))
        assertEquals("xn--caf-dma.com", BlocklistImporter.normalize("café.com"))
        assertNull(BlocklistImporter.normalize("localhost"))
        assertNull(BlocklistImporter.normalize("0.0.0.0"))
        assertNull(BlocklistImporter.normalize("::1"))
        assertNull(BlocklistImporter.normalize("exemplo"))
        assertNull(BlocklistImporter.normalize("*.exemplo.com"))
        assertNull(BlocklistImporter.normalize("bad-.exemplo.com"))
        assertNull(BlocklistImporter.normalize("a..exemplo.com"))
        assertNull(BlocklistImporter.normalize("a_b.exemplo.com"))
    }

    @Test
    fun `interpreta formato hosts com comentarios e multiplos dominios`() {
        val content = """
            # comentário
            127.0.0.1 localhost
            127.0.0.1 localhost.localdomain
            255.255.255.255 broadcasthost
            ::1 ip6-localhost
            0.0.0.0 0.0.0.0
            0.0.0.0 ads.exemplo.com rastreio.exemplo.com # inline
            0.0.0.0 ads.exemplo.com
            ::1 localhost
        """.trimIndent()

        val result = BlocklistImporter.parse(content, fromHostsFile = true)
        assertEquals(listOf("ads.exemplo.com", "rastreio.exemplo.com"), result.domains)
        assertEquals(7, result.skipped)
    }

    @Test
    fun `interpreta lista de dominios por linha e deduplica`() {
        val result = BlocklistImporter.parse(
            "Ads.Exemplo.com\n\nexemplo.com\nads.exemplo.com\n127.0.0.1\n# comentário\n",
            fromHostsFile = false,
        )
        assertEquals(listOf("ads.exemplo.com", "exemplo.com"), result.domains)
        assertEquals(2, result.skipped)
    }
}
