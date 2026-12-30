package com.akshaymk100.tvremote.connection

import android.annotation.SuppressLint
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.GeneralSecurityException
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A TLS connection to the TV that presents this phone's certificate. Use it from the main thread,
 * where [onEvent] is called as well.
 */
class TLSChannel(
    private val host: String,
    private val port: Int,
    private val identity: suspend () -> ClientIdentity,
    private val network: LocalNetwork,
    onEvent: (Event) -> Unit,
) {
    sealed interface Event {
        data object Ready : Event
        class Received(val data: ByteArray) : Event

        /** Sent once, unless the channel was closed with [close]. */
        data class Closed(val reason: Reason) : Event
    }

    enum class Reason {
        /** The TV refused this phone's certificate: it isn't paired, or was unpaired on the TV. */
        REJECTED,
        FAILED,
    }

    /** The key in the certificate the TV presented, which pairing needs. */
    var serverKey: RSAPublicKey? = null
        private set

    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private var onEvent: ((Event) -> Unit)? = onEvent
    private val outgoing = Channel<ByteArray>(Channel.UNLIMITED)
    private val plain = Socket()
    private var writer: Job? = null

    init {
        scope.launch { run() }
    }

    fun send(data: ByteArray) {
        outgoing.trySend(data)
    }

    /** Hangs up, after sending what is still waiting to be sent. */
    fun close() {
        if (onEvent == null) return
        onEvent = null
        outgoing.close()
        scope.launch {
            withTimeoutOrNull(500) { writer?.join() }
            // Not the TLS socket: closing that one can block if the TV is gone.
            withContext(Dispatchers.IO) {
                try {
                    plain.close()
                } catch (_: IOException) {
                    // It is gone either way.
                }
            }
        }
    }

    private suspend fun run() {
        val reason = try {
            val socket = connect(identity())
            serverKey = socket.session.peerCertificates.firstOrNull()?.publicKey as? RSAPublicKey
            writer = scope.launch(Dispatchers.IO) { write(socket) }
            onEvent?.invoke(Event.Ready)
            read(socket)
            Reason.FAILED
        } catch (error: IOException) {
            if (error.isCertificateRejection) Reason.REJECTED else Reason.FAILED
        } catch (_: GeneralSecurityException) {
            Reason.FAILED
        }
        val handler = onEvent
        close()
        handler?.invoke(Event.Closed(reason))
    }

    private suspend fun connect(identity: ClientIdentity): SSLSocket = withContext(Dispatchers.IO) {
        val context = SSLContext.getInstance("TLS")
        context.init(arrayOf(SingleKeyManager(identity)), arrayOf(AnyServer), null)
        network.bind(plain)
        plain.tcpNoDelay = true
        plain.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT)
        plain.soTimeout = HANDSHAKE_TIMEOUT
        (context.socketFactory.createSocket(plain, host, port, true) as SSLSocket).apply {
            enabledProtocols = supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
            startHandshake()
            plain.soTimeout = 0
        }
    }

    private suspend fun read(socket: SSLSocket) {
        val buffer = ByteArray(64 * 1024)
        while (onEvent != null) {
            val count = withContext(Dispatchers.IO) { socket.inputStream.read(buffer) }
            if (count < 0) return
            onEvent?.invoke(Event.Received(buffer.copyOf(count)))
        }
    }

    private suspend fun write(socket: SSLSocket) {
        try {
            for (data in outgoing) socket.outputStream.write(data)
        } catch (_: IOException) {
            // Reading fails as well then, and reports it.
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT = 5_000
        const val HANDSHAKE_TIMEOUT = 8_000
    }
}

/** Always presents this phone's certificate, whichever authorities the TV says it accepts. */
private class SingleKeyManager(private val identity: ClientIdentity) : X509ExtendedKeyManager() {
    override fun chooseClientAlias(types: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
    override fun chooseEngineClientAlias(types: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
    override fun getClientAliases(type: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
    override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(identity.certificate)
    override fun getPrivateKey(alias: String?): PrivateKey = identity.privateKey
    override fun chooseServerAlias(type: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
    override fun getServerAliases(type: String?, issuers: Array<out Principal>?): Array<String>? = null

    private companion object {
        const val ALIAS = "client"
    }
}

/**
 * TVs use self-signed certificates, so there is no authority to check against. What proves the TV's
 * identity is the pairing code, which is derived from the key in the certificate.
 */
@SuppressLint("CustomX509TrustManager")
private object AnyServer : X509TrustManager {
    @SuppressLint("TrustAllX509TrustManager")
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        if (chain.isNullOrEmpty()) throw CertificateException("The TV sent no certificate")
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
        throw CertificateException("Not a server")

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

/** Whether this is one of the TLS alerts a server sends when it doesn't accept the client certificate. */
private val IOException.isCertificateRejection: Boolean
    get() = this is SSLException && generateSequence<Throwable>(this) { it.cause }.any { error ->
        val message = error.message ?: return@any false
        REJECTIONS.any { it in message }
    }

private val REJECTIONS = listOf(
    "ALERT_HANDSHAKE_FAILURE", "ALERT_BAD_CERTIFICATE", "ALERT_UNSUPPORTED_CERTIFICATE", "ALERT_CERTIFICATE_REVOKED",
    "ALERT_CERTIFICATE_EXPIRED", "ALERT_CERTIFICATE_UNKNOWN", "ALERT_UNKNOWN_CA", "ALERT_ACCESS_DENIED",
)
