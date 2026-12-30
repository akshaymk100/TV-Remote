package com.akshaymk100.tvremote.protocol

data class TVVolume(val level: Int, val maximum: Int, val isMuted: Boolean)

/** The remote control conversation on port 6466. Feed it the bytes the TV sends and act on the events. */
class RemoteSession {
    sealed interface Event {
        class Send(val data: ByteArray) : Event {
            override fun equals(other: Any?) = other is Send && data.contentEquals(other.data)
            override fun hashCode() = data.contentHashCode()
        }

        /** The TV accepts commands from now on. Also sent whenever it turns on or off. */
        data class Power(val isOn: Boolean) : Event
        data class Volume(val volume: TVVolume) : Event
        data class CurrentApp(val packageName: String) : Event

        /** The TV is ready for microphone audio. */
        data class VoiceStarted(val session: Int) : Event
        data object VoiceEnded : Event

        /** The TV couldn't do what it was told, such as open a link. It usually hangs up next. */
        data object Rejected : Event

        /** The stream is corrupt; close the connection. */
        data object Failed : Event
    }

    private val decoder = FrameDecoder()
    private var features = ALL_FEATURES
    private var imeCounter = 0
    private var fieldCounter = 0
    private var hasIMECounter = false
    private var hasFieldCounter = false

    val supportsVoice get() = features and FEATURE_VOICE != 0

    // Commands

    fun key(code: KeyCode, direction: KeyDirection = KeyDirection.SHORT): ByteArray = message(KEY_INJECT) {
        varint(1, code.value)
        varint(2, direction.value)
    }

    /** Opens a link, which is how apps are launched. See [AppLinks]. */
    fun open(link: String): ByteArray = message(APP_LINK) { string(1, link) }

    /** Inserts text at the cursor of the text field that has the focus on the TV. */
    fun insert(text: String): ByteArray = message(IME_BATCH_EDIT) {
        varint(1, imeCounter)
        varint(2, fieldCounter)
        message(3) {
            varint(1, 1)
            message(2) {
                varint(1, text.length)
                varint(2, text.length)
                string(3, text)
            }
        }
    }

    fun voiceBegin(session: Int): ByteArray = message(VOICE_BEGIN) { varint(1, session) }

    /** Sends one chunk of audio, padded with silence to the size the TV needs. */
    fun voice(samples: ByteArray, session: Int): ByteArray = message(VOICE_PAYLOAD) {
        varint(1, session)
        bytes(2, samples.copyOf(maxOf(samples.size, VOICE_CHUNK_SIZE)))
    }

    fun voiceEnd(session: Int): ByteArray = message(VOICE_END) { varint(1, session) }

    // Messages from the TV

    fun receive(data: ByteArray): List<Event> = buildList {
        decoder.append(data)
        while (true) {
            val frame = try {
                decoder.next() ?: break
            } catch (_: ProtoException) {
                add(Event.Failed)
                break
            }
            try {
                handle(ProtoMessage(frame))?.let(::add)
            } catch (_: ProtoException) {
                // A single message that cannot be read is skipped, since the framing is still intact.
            }
        }
    }

    private fun handle(incoming: ProtoMessage): Event? {
        incoming.message(CONFIGURE)?.let { configure ->
            features = features and configure.int(1)
            return Event.Send(message(CONFIGURE) {
                varint(1, features)
                message(2) {
                    varint(3, 1)
                    string(4, "1")
                    string(5, "atvremote")
                    string(6, "1.0.0")
                }
            })
        }
        if (incoming.has(SET_ACTIVE)) return Event.Send(message(SET_ACTIVE) { varint(1, features) })
        incoming.message(PING_REQUEST)?.let { ping ->
            return Event.Send(message(PING_RESPONSE) { varint(1, ping.int(1)) })
        }
        incoming.message(START)?.let { return Event.Power(it.bool(1)) }
        incoming.message(VOLUME_LEVEL)?.let { return Event.Volume(TVVolume(it.int(7), it.int(6), it.bool(8))) }
        incoming.message(IME_KEY_INJECT)?.let { inject ->
            val app = inject.message(1)
            imeCounter = app?.int(1) ?: 0
            fieldCounter = inject.message(2)?.int(1) ?: 0
            hasIMECounter = imeCounter != 0
            hasFieldCounter = fieldCounter != 0
            return Event.CurrentApp(app?.string(12) ?: "")
        }
        incoming.message(IME_SHOW_REQUEST)?.let { show ->
            show.message(2)?.let {
                fieldCounter = it.int(1)
                hasFieldCounter = true
            }
            return null
        }
        incoming.message(IME_BATCH_EDIT)?.let { edit ->
            if (!hasIMECounter) imeCounter = edit.int(1)
            if (!hasFieldCounter) fieldCounter = edit.int(2)
            return null
        }
        incoming.message(VOICE_BEGIN)?.let { return Event.VoiceStarted(it.int(1)) }
        if (incoming.has(ERROR)) return Event.Rejected
        if (incoming.has(VOICE_END)) return Event.VoiceEnded
        return null
    }

    private fun message(field: Int, body: ProtoWriter.() -> Unit): ByteArray =
        FrameDecoder.frame(ProtoWriter().apply { message(field, body) }.data)

    companion object {
        /** Audio the TV expects: 16-bit little-endian mono PCM at this rate. */
        const val VOICE_SAMPLE_RATE = 8000

        /** Some TVs ignore smaller chunks, and close the connection on ones over 20 KB. */
        const val VOICE_CHUNK_SIZE = 8 * 1024

        private const val FEATURE_VOICE = 1 shl 3

        /** Ping, keys, text input, voice, power, volume and app links. */
        private const val ALL_FEATURES = 0b10_0110_1111

        private const val CONFIGURE = 1
        private const val SET_ACTIVE = 2
        private const val ERROR = 3
        private const val PING_REQUEST = 8
        private const val PING_RESPONSE = 9
        private const val KEY_INJECT = 10
        private const val IME_KEY_INJECT = 20
        private const val IME_BATCH_EDIT = 21
        private const val IME_SHOW_REQUEST = 22
        private const val VOICE_BEGIN = 30
        private const val VOICE_PAYLOAD = 31
        private const val VOICE_END = 32
        private const val START = 40
        private const val VOLUME_LEVEL = 50
        private const val APP_LINK = 90
    }
}
