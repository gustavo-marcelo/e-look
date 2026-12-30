package ai.espalha.elook.data

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BlocklistUpdaterTest {
    @Test
    fun `rejeita pagina de erro ou lista truncada`() {
        assertThrows(IOException::class.java) {
            BlocklistUpdater.validateAndParse("<html><body>404 Not Found</body></html>")
        }
        val shortList = buildString {
            appendLine("# hosts")
            appendLine("0.0.0.0 ads.example.com")
            appendLine("0.0.0.0 tracker.example.com")
        }
        assertThrows(IOException::class.java) {
            BlocklistUpdater.validateAndParse(shortList)
        }
    }

    @Test
    fun `aceita hosts valido com pelo menos o minimo de dominios`() {
        val content = buildString {
            appendLine("# Title: StevenBlack/hosts")
            appendLine("127.0.0.1 localhost")
            repeat(BlocklistUpdater.MIN_DOMAINS) { i ->
                appendLine("0.0.0.0 ads$i.example.com")
            }
        }
        val domains = BlocklistUpdater.validateAndParse(content)
        assertEquals(BlocklistUpdater.MIN_DOMAINS, domains.size)
        assertTrue(domains.contains("ads0.example.com"))
        assertTrue(domains.contains("ads999.example.com"))
    }

    @Test
    fun `le stream respeitando o limite de tamanho`() {
        val small = BlocklistUpdater.readLimited("0.0.0.0 ads.example.com\n".byteInputStream())
        assertEquals("0.0.0.0 ads.example.com\n", small.toString(Charsets.UTF_8))

        val oversized = object : java.io.InputStream() {
            private var count = 0
            override fun read(): Int {
                if (count++ > BlocklistUpdater.MAX_BYTES) return -1
                return '\n'.code
            }
        }
        assertThrows(IOException::class.java) {
            BlocklistUpdater.readLimited(oversized)
        }
    }
}
