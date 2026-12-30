package ai.espalha.elook.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/// Baixa e valida a lista pública StevenBlack/hosts para atualização manual
/// da base de domínios bloqueados (Ajustes → Atualizar lista).
object BlocklistUpdater {
    const val SOURCE_URL = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
    const val MAX_BYTES = 10 * 1024 * 1024
    const val MIN_DOMAINS = 1_000

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    /// Busca o conteúdo texto do arquivo hosts oficial (HTTPS, certificado validado).
    fun fetchHosts(url: String = SOURCE_URL): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "text/plain")
            .header("User-Agent", "e-look-android")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Servidor retornou HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException("Resposta vazia do servidor")
            if (body.contentLength() > MAX_BYTES) {
                throw IOException("Lista maior que o limite permitido")
            }
            return readLimited(body.byteStream()).toString(Charsets.UTF_8)
        }
    }

    /// Valida e extrai os domínios do conteúdo baixado. Rejeita páginas de erro
    /// ou listas truncadas para nunca substituir a base válida por lixo.
    fun validateAndParse(content: String): List<String> {
        val parsed = BlocklistImporter.parse(content, fromHostsFile = true)
        if (parsed.domains.size < MIN_DOMAINS) {
            throw IOException("Lista recebida inválida (${parsed.domains.size} domínios)")
        }
        return parsed.domains
    }

    internal fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            out.write(buffer, 0, read)
            if (out.size() > MAX_BYTES) {
                throw IOException("Lista maior que o limite permitido")
            }
        }
        return out.toByteArray()
    }
}
