package ai.espalha.elook

import ai.espalha.elook.data.BlocklistImporter
import ai.espalha.elook.dns.DnsCodec
import ai.espalha.elook.dns.NxDomainBuilder
import ai.espalha.elook.vpn.TunPacket
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/// Testes de robustez: entradas malformadas/aleatórias não podem lançar exceção.
class RobustnessTest {
    @Test
    fun `parser DNS nao lanca excecao com pacotes aleatorios`() {
        val random = Random(42)
        repeat(3000) {
            val data = ByteArray(random.nextInt(0, 180))
            random.nextBytes(data)
            val parsed = runCatching { DnsCodec.parse(data) }.getOrElse { error ->
                throw AssertionError("DnsCodec.parse lançou exceção: $error", error)
            }
            if (parsed != null && parsed.question != null) {
                val response = runCatching { NxDomainBuilder.build(parsed) }.getOrElse { error ->
                    throw AssertionError("NxDomainBuilder lançou exceção: $error", error)
                }
                assertTrue(response.isNotEmpty())
                // A resposta gerada também deve ser parseável.
                assertNotNull(DnsCodec.parse(response))
            }
        }
    }

    @Test
    fun `parser DNS rejeita cabecalhos e contagens invalidas sem quebrar`() {
        val headerOnly = ByteArray(12)
        headerOnly[5] = 1 // QDCOUNT=1 sem pergunta
        assertTrue(DnsCodec.parse(headerOnly) == null)

        val hugeCount = ByteArray(12)
        hugeCount[4] = 0xFF.toByte()
        hugeCount[5] = 0xFF.toByte()
        assertTrue(DnsCodec.parse(hugeCount) == null)
    }

    @Test
    fun `parser de pacotes IP nao lanca excecao com dados aleatorios`() {
        val random = Random(7)
        repeat(3000) {
            val length = random.nextInt(1, 120)
            val raw = ByteArray(length + 4)
            random.nextBytes(raw)
            // Metade das amostras força a versão IPv4 para exercitar os parsers de transporte.
            if (it % 2 == 0 && length > 0) raw[0] = 0x45
            val declaredLength = random.nextInt(0, length + 1)
            runCatching { TunPacket.parse(raw, length) }.getOrElse { error ->
                throw AssertionError("TunPacket.parse lançou exceção: $error", error)
            }
            runCatching { TunPacket.parse(raw.copyOf(declaredLength), declaredLength) }
                .getOrElse { error ->
                    throw AssertionError("TunPacket.parse lançou exceção: $error", error)
                }
        }
    }

    @Test
    fun `importador hosts ignora linhas absurdas sem quebrar`() {
        val content = buildString {
            appendLine("# comentário")
            appendLine("0.0.0.0 " + "a".repeat(5000))
            appendLine("0.0.0.0")
            appendLine("0.0.0.0 " + "b".repeat(63) + "." + "c".repeat(63) + ".com")
            appendLine("0.0.0.0 valido.example.com")
            appendLine("0.0.0.0 -invalido.example.com")
            appendLine("0.0.0.0 invalido-.example.com")
            appendLine("0.0.0.0 1.2.3.4")
        }
        val result = BlocklistImporter.parse(content, fromHostsFile = true)
        assertTrue(result.domains.contains("valido.example.com"))
        assertTrue(result.domains.none { it.length > 253 })
        assertTrue(result.skipped > 0)
    }
}
