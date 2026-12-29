package ai.espalha.elook.dns

import android.net.VpnService
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.SocketFactory
import java.util.concurrent.TimeUnit
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

enum class UpstreamProtocol { DOH, DOT, UDP }

/// Encaminha consultas permitidas ao resolvedor configurado.
///
/// Todos os sockets são marcados com `VpnService.protect()` para que o tráfego
/// de saída não reentre na interface TUN (evitando loop de DNS).
class UpstreamResolver(
    private val vpn: VpnService,
    private var protocol: UpstreamProtocol = UpstreamProtocol.DOH,
    private var endpoint: String = DEFAULT_DOH,
    private val timeoutMs: Int = 3000,
) {
    @Volatile
    private var httpClient: OkHttpClient? = null

    fun configure(protocol: UpstreamProtocol, endpoint: String) {
        this.protocol = protocol
        this.endpoint = endpoint
        resetConnections()
    }

    fun resolve(query: ByteArray): ByteArray = when (protocol) {
        UpstreamProtocol.DOH -> resolveDoh(query)
        UpstreamProtocol.DOT -> resolveDot(query)
        UpstreamProtocol.UDP -> resolveUdp(query)
    }

    /// Descarta conexões ociosas/em cache (ex.: ao trocar de rede).
    fun resetConnections() {
        val previous = synchronized(this) {
            val current = httpClient
            httpClient = null
            current
        }
        runCatching { previous?.dispatcher?.executorService?.shutdownNow() }
        runCatching { previous?.connectionPool?.evictAll() }
    }

    fun close() {
        resetConnections()
    }

    private fun resolveDoh(query: ByteArray): ByteArray {
        val client = synchronized(this) {
            httpClient ?: buildHttpClient().also { httpClient = it }
        }
        val body = query.toRequestBody("application/dns-message".toMediaType())
        val request = Request.Builder()
            .url(endpoint)
            .post(body)
            .header("Accept", "application/dns-message")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("DoH retornou HTTP ${response.code}")
            }
            return response.body?.bytes() ?: throw IOException("Corpo DoH vazio")
        }
    }

    private fun buildHttpClient(): OkHttpClient {
        val trustManager = defaultTrustManager()
        val plainFactory = ProtectedSocketFactory(vpn)
        val sslFactory = ProtectedSslSocketFactory(
            delegate = SSLSocketFactory.getDefault() as SSLSocketFactory,
            vpn = vpn,
        )
        return OkHttpClient.Builder()
            .dns(ProtectedDns(vpn, timeoutMs))
            .socketFactory(plainFactory)
            .sslSocketFactory(sslFactory, trustManager)
            .connectionPool(ConnectionPool(4, 30, TimeUnit.SECONDS))
            .callTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .connectTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private fun defaultTrustManager(): X509TrustManager {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as java.security.KeyStore?)
        return factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    private fun resolveDot(query: ByteArray): ByteArray {
        val (host, port) = parseHostPort(endpoint, 853)
        val address = resolveAddress(host)
        val plain = Socket()
        plain.bind(InetSocketAddress(0))
        if (!vpn.protect(plain)) {
            plain.close()
            throw IOException("Falha ao proteger socket DoT")
        }
        val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val socket = sslFactory.createSocket(plain, host, port, true) as SSLSocket

        socket.soTimeout = timeoutMs
        val params = SSLParameters()
        if (!isIpLiteral(host)) params.serverNames = listOf(SNIHostName(host))
        socket.sslParameters = params

        socket.use {
            it.connect(InetSocketAddress(address, port), timeoutMs)
            it.startHandshake()
            val out = it.getOutputStream()
            val input = it.getInputStream()
            writeUShortToStream(out, query.size)
            out.write(query)
            out.flush()
            val length = readUShort(input)
            if (length <= 0 || length > 65535) throw IOException("Resposta DoT inválida: $length")
            return input.readFully(length)
        }
    }

    private fun resolveUdp(query: ByteArray): ByteArray {
        val (host, port) = parseHostPort(endpoint, 53)
        val address = resolveAddress(host)
        val socket = DatagramSocket()
        if (!vpn.protect(socket)) {
            socket.close()
            throw IOException("Falha ao proteger socket UDP")
        }
        socket.use {
            it.soTimeout = timeoutMs
            it.connect(address, port)
            it.send(DatagramPacket(query, query.size))
            val buffer = ByteArray(4096)
            val packet = DatagramPacket(buffer, buffer.size)
            it.receive(packet)
            return buffer.copyOfRange(0, packet.length)
        }
    }

    /// Resolve o hostname do upstream por UDP protegido (1.1.1.1:53), sem passar
    /// pelo DNS do sistema/VPN. IPs literais não fazem consulta alguma.
    internal fun resolveAddress(host: String): InetAddress {
        if (isIpLiteral(host)) return InetAddress.getByName(host)
        val query = buildAQuery(host)
        val socket = DatagramSocket()
        if (!vpn.protect(socket)) {
            socket.close()
            throw IOException("Falha ao proteger socket de resolução do upstream")
        }
        socket.use {
            it.soTimeout = timeoutMs
            it.connect(InetAddress.getByName("1.1.1.1"), 53)
            it.send(DatagramPacket(query, query.size))
            val buffer = ByteArray(1500)
            val packet = DatagramPacket(buffer, buffer.size)
            it.receive(packet)
            return extractFirstA(buffer, packet.length)
                ?: throw IOException("Sem registro A para o upstream: $host")
        }
    }

    private fun buildAQuery(host: String): ByteArray {
        val out = java.io.ByteArrayOutputStream(64)
        val id = (System.nanoTime() and 0xFFFF).toInt()
        writeUShortToStream(out, id)
        writeUShortToStream(out, 0x0100) // RD
        writeUShortToStream(out, 1) // QDCOUNT
        writeUShortToStream(out, 0)
        writeUShortToStream(out, 0)
        writeUShortToStream(out, 0)
        for (label in host.trimEnd('.').split('.')) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0)
        writeUShortToStream(out, DnsCodec.TYPE_A)
        writeUShortToStream(out, DnsCodec.CLASS_IN)
        return out.toByteArray()
    }

    private fun extractFirstA(data: ByteArray, length: Int): InetAddress? {
        if (length < 12) return null
        val answerCount = readUShort(data, 6)
        var offset = 12
        // Pula a seção de perguntas.
        offset = skipName(data, offset, length) ?: return null
        offset += 4
        for (i in 0 until answerCount) {
            offset = skipName(data, offset, length) ?: return null
            if (offset + 10 > length) return null
            val type = readUShort(data, offset)
            val rdLength = readUShort(data, offset + 8)
            offset += 10
            if (offset + rdLength > length) return null
            if (type == DnsCodec.TYPE_A && rdLength == 4) {
                return InetAddress.getByAddress(data.copyOfRange(offset, offset + 4))
            }
            offset += rdLength
        }
        return null
    }

    private fun skipName(data: ByteArray, offset: Int, length: Int): Int? {
        var pos = offset
        var jumps = 0
        while (pos < length) {
            val size = data[pos].toInt() and 0xFF
            if (size == 0) return pos + 1
            if ((size and 0xC0) == 0xC0) {
                if (pos + 1 >= length || ++jumps > 32) return null
                return pos + 2
            }
            if ((size and 0xC0) != 0) return null
            pos += 1 + size
        }
        return null
    }

    private fun parseHostPort(rawEndpoint: String, defaultPort: Int): Pair<String, Int> {
        val stripped = rawEndpoint.replaceFirst(Regex("^[a-zA-Z]+://"), "").trimEnd('/')
        val host: String
        val port: Int
        if (stripped.startsWith("[")) {
            val close = stripped.indexOf(']')
            if (close < 0) throw IOException("Endpoint inválido: $rawEndpoint")
            host = stripped.substring(1, close)
            val rest = stripped.substring(close + 1)
            port = if (rest.startsWith(":")) rest.substring(1).toIntOrNull() ?: defaultPort else defaultPort
        } else {
            val colon = stripped.lastIndexOf(':')
            if (colon >= 0 && stripped.indexOf(':') == colon) {
                host = stripped.substring(0, colon)
                port = stripped.substring(colon + 1).toIntOrNull() ?: defaultPort
            } else {
                host = stripped
                port = defaultPort
            }
        }
        return host to port
    }

    private fun writeUShortToStream(out: java.io.OutputStream, value: Int) {
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun readUShort(input: InputStream): Int {
        val high = input.read()
        val low = input.read()
        if (high < 0 || low < 0) throw IOException("Stream DNS encerrado")
        return (high shl 8) or low
    }

    private fun InputStream.readFully(length: Int): ByteArray {
        val result = ByteArray(length)
        var read = 0
        while (read < length) {
            val count = read(result, read, length - read)
            if (count < 0) throw IOException("Stream DNS encerrado antes de $length bytes")
            read += count
        }
        return result
    }

    private fun readUShort(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

    /// SocketFactory que protege sockets planos criados pelo OkHttp.
    ///
    /// `VpnService.protect(Socket)` exige um descritor já alocado; por isso o
    /// socket é associado a um endereço local (porta efêmera) antes de ser
    /// protegido e só então conectado.
    private class ProtectedSocketFactory(private val vpn: VpnService) : SocketFactory() {
        private val delegate = SocketFactory.getDefault()

        private fun newProtectedSocket(localAddress: InetAddress? = null, localPort: Int = 0): Socket {
            val socket = delegate.createSocket()
            try {
                socket.bind(InetSocketAddress(localAddress ?: InetAddress.getByAddress(ByteArray(4)), localPort))
                if (!vpn.protect(socket)) {
                    throw IOException("Falha ao proteger socket do upstream")
                }
            } catch (error: IOException) {
                runCatching { socket.close() }
                throw error
            }
            return socket
        }

        override fun createSocket(): Socket = newProtectedSocket()

        override fun createSocket(host: String, port: Int): Socket =
            newProtectedSocket().apply { connect(InetSocketAddress(host, port)) }

        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            newProtectedSocket(localHost, localPort).apply { connect(InetSocketAddress(host, port)) }

        override fun createSocket(address: InetAddress, port: Int): Socket =
            newProtectedSocket().apply { connect(InetSocketAddress(address, port)) }

        override fun createSocket(
            address: InetAddress,
            port: Int,
            localAddress: InetAddress,
            localPort: Int,
        ): Socket = newProtectedSocket(localAddress, localPort).apply {
            connect(InetSocketAddress(address, port))
        }
    }

    /// SSLSocketFactory que protege sockets TLS criados pelo OkHttp.
    ///
    /// O OkHttp sempre camada o TLS sobre o socket plano já criado pelo
    /// [ProtectedSocketFactory]; nesse caso o socket base já está protegido.
    private class ProtectedSslSocketFactory(
        private val delegate: SSLSocketFactory,
        private val vpn: VpnService,
    ) : SSLSocketFactory() {
        private fun newProtectedSocket(localAddress: InetAddress? = null, localPort: Int = 0): Socket {
            val socket = delegate.createSocket()
            try {
                socket.bind(InetSocketAddress(localAddress ?: InetAddress.getByAddress(ByteArray(4)), localPort))
                if (!vpn.protect(socket)) {
                    throw IOException("Falha ao proteger socket TLS do upstream")
                }
            } catch (error: IOException) {
                runCatching { socket.close() }
                throw error
            }
            return socket
        }

        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

        override fun createSocket(): Socket = newProtectedSocket()

        override fun createSocket(host: String, port: Int): Socket =
            newProtectedSocket().apply { connect(InetSocketAddress(host, port)) }

        override fun createSocket(
            host: String,
            port: Int,
            localHost: InetAddress,
            localPort: Int,
        ): Socket = newProtectedSocket(localHost, localPort).apply {
            connect(InetSocketAddress(host, port))
        }

        override fun createSocket(address: InetAddress, port: Int): Socket =
            newProtectedSocket().apply { connect(InetSocketAddress(address, port)) }

        override fun createSocket(
            address: InetAddress,
            port: Int,
            localAddress: InetAddress,
            localPort: Int,
        ): Socket = newProtectedSocket(localAddress, localPort).apply {
            connect(InetSocketAddress(address, port))
        }

        override fun createSocket(socket: Socket, host: String, port: Int, autoClose: Boolean): Socket =
            delegate.createSocket(socket, host, port, autoClose)
    }

    /// Dns do OkHttp que nunca usa o resolvedor do sistema (evita loop TUN).
    private class ProtectedDns(
        private val vpn: VpnService,
        private val timeoutMs: Int,
    ) : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (isIpLiteral(hostname)) return listOf(InetAddress.getByName(hostname))
            val resolver = UpstreamResolver(vpn, UpstreamProtocol.UDP, "1.1.1.1", timeoutMs)
            return listOf(resolver.resolveAddress(hostname))
        }
    }

    companion object {
        const val DEFAULT_DOH = "https://1.1.1.1/dns-query"
        private const val IPV4_PATTERN = "^\\d{1,3}(\\.\\d{1,3}){3}$"

        /// Identifica literais IPv4/IPv6 **sem** acionar o resolvedor do sistema
        /// (que causaria loop pela própria interface TUN).
        internal fun isIpLiteral(host: String): Boolean {
            val bare = host.removePrefix("[").removeSuffix("]")
            if (IPV4_PATTERN.toRegex().matches(bare)) {
                return bare.split('.').all { it.toIntOrNull() in 0..255 }
            }
            return bare.contains(':') && bare.none { it.isLetter() && it !in 'a'..'f' && it !in 'A'..'F' }
        }
    }
}
