package com.akshaymk100.tvremote.connection

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.akshaymk100.tvremote.model.AppSettings
import com.akshaymk100.tvremote.model.AppShortcut
import com.akshaymk100.tvremote.model.SavedTV
import com.akshaymk100.tvremote.protocol.AppLauncher
import com.akshaymk100.tvremote.protocol.KeyCode
import com.akshaymk100.tvremote.protocol.KeyDirection
import com.akshaymk100.tvremote.protocol.LaunchTarget
import com.akshaymk100.tvremote.protocol.RemoteSession
import com.akshaymk100.tvremote.protocol.TVVolume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Keeps the selected TV connected while the app is open, and sends it commands. Use it from the main thread. */
class TVController(
    private val context: Context,
    private val settings: AppSettings,
    private val network: LocalNetwork,
    private val discovery: TVDiscovery,
) : LaunchTarget {
    enum class Status {
        NO_TV,
        CONNECTING,
        CONNECTED,

        /** Not found on the network. Attempts to connect go on in the background. */
        UNREACHABLE,

        /** The TV doesn't know this phone (any more). */
        NOT_PAIRED,
    }

    enum class Voice { IDLE, STARTING, LISTENING }

    data class LaunchProblem(val title: String, val message: String)

    var status by mutableStateOf(Status.NO_TV)
        private set
    var isOn by mutableStateOf(false)
        private set
    var volume by mutableStateOf<TVVolume?>(null)
        private set
    override var currentApp by mutableStateOf("")
        private set
    var voice by mutableStateOf(Voice.IDLE)
        private set
    var launchProblem by mutableStateOf<LaunchProblem?>(null)

    override val isConnected get() = status == Status.CONNECTED

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var isActive = false
    private var channel: TLSChannel? = null
    private var session = RemoteSession()
    private var failedAttempts = 0

    /** Whether the TV completed the TLS handshake but has not said anything yet. */
    private var isAwaitingFirstMessage = false
    private var silentRefusals = 0
    private var connecting: Job? = null
    private var watchdog: Job? = null

    private val launcher = AppLauncher()

    /** Outlives a lost connection, because the TV hangs up when it can't open a link. */
    private var launching: Job? = null

    private var recorder: VoiceRecorder? = null
    private var voiceSession: Int? = null
    private var voiceTimeout: Job? = null

    // Connecting

    /** Call when the app comes to the front. */
    fun activate() {
        if (isActive) return
        isActive = true
        connectAfresh()
    }

    fun deactivate() {
        isActive = false
        launching?.cancel()
        disconnect()
    }

    fun select(tv: SavedTV) {
        settings.selectedID = tv.id
        connectAfresh()
    }

    fun remove(tv: SavedTV) {
        val wasSelected = settings.selectedTV?.id == tv.id
        settings.tvs = settings.tvs.filter { it.id != tv.id }
        if (wasSelected) {
            settings.selectedID = settings.tvs.firstOrNull()?.id
            connectAfresh()
        }
    }

    fun connectAfresh() {
        failedAttempts = 0
        silentRefusals = 0
        launching?.cancel()
        volume = null
        currentApp = ""
        isOn = false
        connect()
    }

    private fun connect() {
        disconnect()
        isAwaitingFirstMessage = false
        if (!isActive) return
        val tv = settings.selectedTV
        if (tv == null) {
            status = Status.NO_TV
            return
        }
        if (failedAttempts == 0) status = Status.CONNECTING

        connecting = scope.launch {
            // Alternates between the last address and the announced name, in case the address has changed.
            val current = if (failedAttempts % 2 == 1) tv.serviceName?.let { discovery.resolve(it) } else null
            val host = current ?: tv.host
            session = RemoteSession()
            channel = TLSChannel(host, 6466, ::loadIdentity, network) { handle(it, tv.id, host) }
            expectData(6_000)
        }
    }

    private suspend fun loadIdentity() = withContext(Dispatchers.IO) { ClientIdentity.get(context) }

    private fun disconnect() {
        connecting?.cancel()
        watchdog?.cancel()
        stopVoice(notifyTV = isConnected)
        channel?.close()
        channel = null
    }

    private fun connectionFailed() {
        // A connection that worked gets a quick, silent first retry.
        val wasConnected = isConnected
        launcher.linkRejected()
        disconnect()
        failedAttempts += 1
        // Some TVs just hang up on a phone they don't know, instead of refusing its certificate.
        if (isAwaitingFirstMessage) silentRefusals += 1
        isAwaitingFirstMessage = false
        if (silentRefusals >= 3) {
            status = Status.NOT_PAIRED
            return
        }
        status = if (wasConnected) Status.CONNECTING else Status.UNREACHABLE
        val wait = if (wasConnected) 300L else minOf(1000L shl minOf(failedAttempts - 1, 3), 8000L)
        connecting = scope.launch {
            delay(wait)
            connect()
        }
    }

    /** The TV pings every 5 seconds, so a longer silence means that the connection is dead. */
    private fun expectData(within: Long) {
        watchdog?.cancel()
        watchdog = scope.launch {
            delay(within)
            connectionFailed()
        }
    }

    private fun handle(event: TLSChannel.Event, tvID: String, host: String) {
        when (event) {
            is TLSChannel.Event.Ready -> {
                isAwaitingFirstMessage = true
                settings.tvs.find { it.id == tvID && it.host != host }?.let { settings.update(it.copy(host = host)) }
            }
            is TLSChannel.Event.Received -> {
                isAwaitingFirstMessage = false
                silentRefusals = 0
                expectData(16_000)
                session.receive(event.data).forEach(::handle)
            }
            is TLSChannel.Event.Closed -> if (event.reason == TLSChannel.Reason.REJECTED) {
                disconnect()
                status = Status.NOT_PAIRED
            } else {
                connectionFailed()
            }
        }
    }

    private fun handle(event: RemoteSession.Event) {
        when (event) {
            is RemoteSession.Event.Send -> channel?.send(event.data)
            is RemoteSession.Event.Power -> {
                isOn = event.isOn
                failedAttempts = 0
                status = Status.CONNECTED
            }
            is RemoteSession.Event.Volume -> volume = event.volume
            is RemoteSession.Event.CurrentApp -> currentApp = event.packageName
            is RemoteSession.Event.VoiceStarted -> voiceStarted(event.session)
            is RemoteSession.Event.VoiceEnded -> stopVoice(notifyTV = false)
            is RemoteSession.Event.Rejected -> launcher.linkRejected()
            is RemoteSession.Event.Failed -> connectionFailed()
        }
    }

    // Commands

    fun press(key: KeyCode, direction: KeyDirection = KeyDirection.SHORT) {
        // Whoever is already navigating doesn't want another attempt to open an app to interrupt.
        launching?.cancel()
        send(session.key(key, direction))
    }

    fun launch(shortcut: AppShortcut) {
        launching?.cancel()
        if (!isConnected) return reconnectIfUnreachable()
        launching = scope.launch {
            launchProblem = when (launcher.launch(shortcut.target, this@TVController)) {
                AppLauncher.Outcome.OPENED, AppLauncher.Outcome.UNCONFIRMED -> null
                AppLauncher.Outcome.STORE_PAGE -> LaunchProblem(
                    title = "${shortcut.name} can't be opened directly",
                    message = "Its Play Store page is on the TV instead. Select Open there.",
                )
                AppLauncher.Outcome.FAILED -> LaunchProblem(
                    title = "${shortcut.name} didn't open",
                    message = "Check that it's installed on the TV. You can change how it's opened under App shortcuts in Settings.",
                )
            }
        }
    }

    override fun open(link: String) = send(session.open(link))

    fun type(text: String) {
        if (text.isNotEmpty()) send(session.insert(text))
    }

    private fun send(command: ByteArray) {
        if (isConnected) channel?.send(command) else reconnectIfUnreachable()
    }

    /** The person is trying to use the remote, so don't wait for the next scheduled attempt. */
    private fun reconnectIfUnreachable() {
        // Leaves an attempt that is already under way alone.
        if (status == Status.UNREACHABLE && channel == null) connect()
    }

    // Voice

    /** [askForMicrophone] is called if Android has to ask first. Its answer goes to [microphoneAnswered]. */
    fun toggleVoice(askForMicrophone: () -> Unit) {
        if (voice != Voice.IDLE) return stopVoice(notifyTV = true)
        // Without voice support, this opens the TV's own search or assistant.
        if (!isConnected || !session.supportsVoice) return press(KeyCode.SEARCH)
        voice = Voice.STARTING
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            microphoneAnswered(isAllowed = true)
        } else {
            askForMicrophone()
        }
    }

    fun microphoneAnswered(isAllowed: Boolean) {
        if (!isAllowed) {
            voice = Voice.IDLE
            return press(KeyCode.SEARCH)
        }
        if (voice != Voice.STARTING || !isConnected) {
            voice = Voice.IDLE
            return
        }
        press(KeyCode.SEARCH)
        endVoice(after = 2_000)
    }

    private fun voiceStarted(id: Int) {
        if (voice != Voice.STARTING) return
        val recorder = VoiceRecorder { chunk ->
            scope.launch(Dispatchers.Main) {
                if (voiceSession == id) channel?.send(session.voice(chunk, id))
            }
        }
        channel?.send(session.voiceBegin(id))
        this.recorder = recorder
        voiceSession = id
        if (recorder.start()) {
            voice = Voice.LISTENING
            endVoice(after = 10_000)
        } else {
            stopVoice(notifyTV = true)
        }
    }

    private fun stopVoice(notifyTV: Boolean) {
        voiceTimeout?.cancel()
        val rest = recorder?.stop() ?: ByteArray(0)
        val id = voiceSession
        if (notifyTV && id != null) {
            if (rest.isNotEmpty()) channel?.send(session.voice(rest, id))
            channel?.send(session.voiceEnd(id))
        }
        recorder = null
        voiceSession = null
        voice = Voice.IDLE
    }

    private fun endVoice(after: Long) {
        voiceTimeout?.cancel()
        voiceTimeout = scope.launch {
            delay(after)
            stopVoice(notifyTV = true)
        }
    }
}
