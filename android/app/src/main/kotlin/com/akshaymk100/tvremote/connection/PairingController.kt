package com.akshaymk100.tvremote.connection

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.akshaymk100.tvremote.protocol.PairingCode
import com.akshaymk100.tvremote.protocol.PairingSession
import com.akshaymk100.tvremote.protocol.phoneName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Runs one pairing attempt with a TV. */
class PairingController(
    private val context: Context,
    private val network: LocalNetwork,
    private val scope: CoroutineScope,
    private val onPaired: () -> Unit,
) {
    sealed interface Phase {
        data object Connecting : Phase
        data object EnteringCode : Phase
        data object Checking : Phase
        data object Paired : Phase
        data class Failed(val message: String) : Phase
    }

    var phase by mutableStateOf<Phase>(Phase.Connecting)
        private set

    /** Set when the code was mistyped and can be entered again. */
    var codeWasWrong by mutableStateOf(false)
        private set

    private var channel: TLSChannel? = null
    private var identity: ClientIdentity? = null
    private var session = PairingSession()
    private var timeout: Job? = null

    fun start(host: String) {
        cancel()
        phase = Phase.Connecting
        codeWasWrong = false
        session = PairingSession()
        channel = TLSChannel(host, 6467, ::loadIdentity, network, ::handle)
        failAfterTimeout()
    }

    fun submit(code: String) {
        val server = channel?.serverKey
        val client = identity?.publicKey
        if (phase != Phase.EnteringCode || server == null || client == null) return
        val secret = PairingCode.parse(code)?.secret(client, server)
        codeWasWrong = secret == null
        if (secret == null) return
        phase = Phase.Checking
        channel?.send(session.submit(secret))
        failAfterTimeout()
    }

    fun cancel() {
        timeout?.cancel()
        channel?.close()
        channel = null
    }

    private suspend fun loadIdentity(): ClientIdentity =
        withContext(Dispatchers.IO) { ClientIdentity.get(context) }.also { identity = it }

    private fun handle(event: TLSChannel.Event) {
        when (event) {
            is TLSChannel.Event.Ready -> identity?.let { channel?.send(session.start(it.publicKey.phoneName)) }
            is TLSChannel.Event.Received -> session.receive(event.data).forEach(::handle)
            is TLSChannel.Event.Closed -> fail(
                if (phase == Phase.Connecting) {
                    "Couldn't reach the TV. Check that it's on and on the same Wi-Fi as this phone."
                } else {
                    "The TV ended pairing. Try again to get a new code."
                },
            )
        }
    }

    private fun handle(event: PairingSession.Event) {
        when (event) {
            is PairingSession.Event.Send -> channel?.send(event.data)
            is PairingSession.Event.CodeRequested -> {
                timeout?.cancel()
                phase = Phase.EnteringCode
            }
            is PairingSession.Event.Paired -> {
                cancel()
                phase = Phase.Paired
                onPaired()
            }
            is PairingSession.Event.Failed -> fail("The TV didn't accept the pairing. Try again to get a new code.")
        }
    }

    private fun fail(message: String) {
        if (phase == Phase.Paired) return
        cancel()
        phase = Phase.Failed(message)
    }

    private fun failAfterTimeout() {
        timeout?.cancel()
        timeout = scope.launch {
            delay(10_000)
            fail("The TV didn't answer. Check that it's on and on the same Wi-Fi as this phone.")
        }
    }
}
