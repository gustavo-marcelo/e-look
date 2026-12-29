package ai.espalha.elook.attribution

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UidResolverTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val udpTable = """
          sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode ref pointer drops
          12: 0100007F:A1B2 00000000:0000 07 00000000:00000000 00:00000000 00000000 10123        0 123456 2 0 0
          13: 0100007F:A1B3 00000000:0000 07 00000000:00000000 00:00000000 00000000 10124        0 123457 2 0 0
          14: 0100007F:A1B3 00000000:0000 07 00000000:00000000 00:00000000 00000000 10125        0 123458 2 0 0
          15: 0100007F:0035 00000000:0000 0A 00000000:00000000 00:00000000 00000000     0        0 123459 2 0 0
    """.trimIndent()

    private fun prepareProc(): File {
        val proc = temp.newFolder("proc")
        File(proc, "net").mkdirs()
        File(proc, "net/udp").writeText(udpTable)
        File(proc, "net/tcp").writeText(
            """
                  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode
                   0: 0100007F:C350 00000000:0000 0A 00000000:00000000 00:00000000 00000000 10400        0 200001 1 0 0
            """.trimIndent(),
        )
        return proc
    }

    @Test
    fun `parser extrai porta uid e inode das tabelas proc`() {
        val sockets = ProcNetParser.parse(udpTable)
        assertEquals(4, sockets.size)
        val first = sockets.first()
        assertEquals(0xA1B2, first.localPort)
        assertEquals(10123, first.uid)
        assertEquals(123456L, first.inode)
        assertEquals("07", first.state)
    }

    @Test
    fun `resolve atribui uid unico e ignora portas ambiguas ou ausentes`() {
        val resolver = UidResolver(packageManager = null, procRoot = prepareProc())

        val app = resolver.resolve(0xA1B2)
        assertEquals(UidResolver.AppIdentity(10123, null, null), app)

        assertNull(resolver.resolve(0xA1B3)) // dois UIDs na mesma porta
        assertNull(resolver.resolve(0x35)) // 0035 = 53 (uid 0 do sistema)
        assertNull(resolver.resolve(0xFFFF))
    }

    @Test
    fun `resolve inclui tabela tcp e limpa cache`() {
        val resolver = UidResolver(packageManager = null, procRoot = prepareProc())
        val app = resolver.resolve(0xC350)
        assertEquals(10400, app?.uid)
        resolver.clearCache()
        assertNull(resolver.resolve(0xA1B3))
    }
}
