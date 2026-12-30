package com.akshaymk100.tvremote.protocol

import com.akshaymk100.tvremote.protocol.AppLauncher.Outcome
import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigInteger
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bytes that tools/generate_test_vectors.py wrote for the iPhone app's tests. */
private object Vectors {
    private val source = File(System.getProperty("vectors")).readText()

    val code = Regex("""static let code = "(\w+)"""").find(source)!!.groupValues[1]

    operator fun get(name: String): ByteArray =
        Base64.getDecoder().decode(Regex("""static let $name = Data\(base64Encoded: "([^"]*)"\)""").find(source)!!.groupValues[1])

    /** Reads the PKCS#1 form, in which both numbers of a 2048-bit key have a known place. */
    fun key(name: String): RSAPublicKey {
        val der = get(name)
        val exponentStart = der.size - 3
        return object : RSAPublicKey {
            override fun getModulus() = BigInteger(1, der.copyOfRange(8, 8 + 257))
            override fun getPublicExponent() = BigInteger(1, der.copyOfRange(exponentStart, der.size))
            override fun getAlgorithm() = "RSA"
            override fun getFormat() = null
            override fun getEncoded() = null
        }
    }
}

class PairingTest {
    @Test
    fun wholeConversation() {
        val session = PairingSession()
        assertArrayEquals(Vectors["pairingRequest"], session.start("My iPhone"))
        assertEquals(listOf(PairingSession.Event.Send(Vectors["pairingOptions"])), session.receive(Vectors["tvPairingAck"]))
        assertEquals(listOf(PairingSession.Event.Send(Vectors["pairingConfiguration"])), session.receive(Vectors["tvOptions"]))
        assertEquals(listOf(PairingSession.Event.CodeRequested), session.receive(Vectors["tvConfigurationAck"]))
        assertArrayEquals(Vectors["pairingSecret"], session.submit(ByteArray(32) { it.toByte() }))
        assertEquals(listOf(PairingSession.Event.Paired), session.receive(Vectors["tvSecretAck"]))
    }

    @Test
    fun rejectedCode() {
        assertEquals(listOf(PairingSession.Event.Failed(402)), PairingSession().receive(Vectors["tvBadSecret"]))
    }

    @Test
    fun secret() {
        val code = PairingCode.parse(Vectors.code.lowercase())!!
        var hashed = ByteArray(0)
        code.secret(Vectors.key("clientKey"), Vectors.key("serverKey")) { hashed = it; Vectors["secret"] }
        assertArrayEquals(Vectors["secretInput"], hashed)
        assertArrayEquals(Vectors["secret"], code.secret(Vectors.key("clientKey"), Vectors.key("serverKey")))
    }

    @Test
    fun mistypedCodeIsCaughtLocally() {
        val wrong = (if (Vectors.code.startsWith("0")) "1" else "0") + Vectors.code.drop(1)
        assertNull(PairingCode.parse(wrong)!!.secret(Vectors.key("clientKey"), Vectors.key("serverKey")))
    }

    @Test
    fun codeFormat() {
        assertNotNull(PairingCode.parse("a1B2c3"))
        for (bad in listOf("", "12345", "1234567", "12345G", "１２３４５６")) assertNull(bad, PairingCode.parse(bad))
    }
}

class CertificateTest {
    @Test
    fun matchesReferenceByteForByte() {
        val certificate = SelfSignedCertificate.make("TV Remote", Vectors.key("clientKey")) { body ->
            assertArrayEquals(Vectors["certificateBody"], body)
            Vectors["certificateSignature"]
        }
        assertArrayEquals(Vectors["certificate"], certificate)

        val parsed = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(certificate))
        parsed.verify(parsed.publicKey)
        assertEquals("CN=TV Remote", (parsed as X509Certificate).subjectX500Principal.name)
    }
}

class PhoneNameTest {
    @Test
    fun everyPhoneHasItsOwnName() {
        val names = listOf("clientKey", "serverKey").map { Vectors.key(it).phoneName }
        for (name in names) assertTrue(name, Regex("TV Remote [0-9A-F]{8}").matches(name))
        assertEquals(2, names.toSet().size)
    }
}

class RemoteTest {
    private val volume = RemoteSession.Event.Volume(TVVolume(level = 13, maximum = 100, isMuted = true))
    private val netflix = RemoteSession.Event.CurrentApp("com.netflix.ninja")

    @Test
    fun handshakeAgreesOnSharedFeatures() {
        val session = RemoteSession()
        assertEquals(listOf(RemoteSession.Event.Send(Vectors["configureReply"])), session.receive(Vectors["tvConfigure"]))
        assertEquals(listOf(RemoteSession.Event.Send(Vectors["setActiveReply"])), session.receive(Vectors["tvSetActive"]))
        assertEquals(listOf(RemoteSession.Event.Power(true)), session.receive(Vectors["tvOn"]))
        assertEquals(listOf(RemoteSession.Event.Power(false)), session.receive(Vectors["tvOff"]))
        assertTrue(session.supportsVoice)
    }

    @Test
    fun tvWithoutVoice() {
        val session = RemoteSession()
        session.receive(Vectors["tvConfigureNoVoice"])
        assertFalse(session.supportsVoice)
    }

    @Test
    fun statusUpdates() {
        val session = RemoteSession()
        assertEquals(listOf(RemoteSession.Event.Send(Vectors["pingReply"])), session.receive(Vectors["tvPing"]))
        assertEquals(listOf(volume), session.receive(Vectors["tvVolume"]))
        assertEquals(listOf(netflix), session.receive(Vectors["tvApp"]))
        assertEquals(listOf(RemoteSession.Event.VoiceStarted(42)), session.receive(Vectors["tvVoiceBegin"]))
        assertEquals(listOf(RemoteSession.Event.Rejected), session.receive(Vectors["tvError"]))
    }

    @Test
    fun commands() {
        val session = RemoteSession()
        assertArrayEquals(Vectors["keyHome"], session.key(KeyCode.HOME))
        assertArrayEquals(Vectors["keyCenterLong"], session.key(KeyCode.DPAD_CENTER, KeyDirection.START_LONG))
        assertArrayEquals(Vectors["launchLink"], session.open("https://www.youtube.com"))
        assertArrayEquals(Vectors["voiceBegin"], session.voiceBegin(42))
        assertArrayEquals(Vectors["voicePayload"], session.voice(byteArrayOf(1, 2), 42))
        assertArrayEquals(Vectors["voiceEnd"], session.voiceEnd(42))
        session.receive(Vectors["tvApp"]) // carries the counters that text has to echo
        assertArrayEquals(Vectors["insertText"], session.insert("नमस्ते tv"))
    }

    @Test
    fun messagesSplitAndJoinedAcrossPackets() {
        val session = RemoteSession()
        val stream = Vectors["tvVolume"] + Vectors["tvApp"] + Vectors["tvOn"]
        val expected = listOf(volume, netflix, RemoteSession.Event.Power(true))
        assertEquals(expected, session.receive(stream))
        assertEquals(expected, stream.flatMap { session.receive(byteArrayOf(it)) })
    }

    @Test
    fun badInput() {
        assertEquals(
            listOf(RemoteSession.Event.Power(true)),
            RemoteSession().receive(byteArrayOf(0x02, 0x0A, 0x7F) + Vectors["tvOn"]),
        )
        val tooLarge = byteArrayOf(-1, -1, -1, -1, 0x7F)
        assertEquals(listOf(RemoteSession.Event.Failed), RemoteSession().receive(tooLarge))
        assertEquals(listOf(RemoteSession.Event.Failed), RemoteSession().receive(ByteArray(12) { -1 }))
    }

    @Test
    fun survivesRandomBytes() {
        repeat(5000) {
            val session = RemoteSession()
            val body = Random.nextBytes(Random.nextInt(60))
            session.receive(FrameDecoder.frame(body))
            session.receive(body)
        }
    }

    @Test
    fun digits() {
        assertEquals(KeyCode.DIGIT_0, KeyCode.digit(0))
        assertEquals(16, KeyCode.digit(9).value)
    }
}

class AppLinksTest {
    @Test
    fun knownAppsUseTheirOwnLinksFirst() {
        assertEquals(listOf("netflix://", "https://www.netflix.com/title"), AppLinks.of("com.netflix.ninja").links)
        for (name in listOf("com.google.android.youtube.tv", "com.amazon.amazonvideo.livingroom", "in.startv.hotstar")) {
            assertFalse(name, AppLinks.of(name).links[0].startsWith("market:"))
        }
    }

    @Test
    fun otherTargets() {
        assertEquals(listOf("market://launch?id=com.example.app"), AppLinks.of("com.example.app").links)
        assertEquals(listOf("https://example.com"), AppLinks.of("https://example.com").links)
    }

    @Test
    fun recognisesThatTheAppOpened() {
        val hotstar = AppLinks.of("in.startv.hotstar")
        assertFalse(hotstar.isOpen("launcher", "launcher"))
        assertFalse(hotstar.isOpen("launcher", "com.android.vending"))
        assertTrue(hotstar.isOpen("launcher", "in.startv.hotstar.dplus.tv"))
        assertTrue(hotstar.isOpen("launcher", "a.renamed.app"))
        assertTrue(hotstar.isOpen("in.startv.hotstar", "in.startv.hotstar"))
    }
}

/** A TV that opens some links, and rejects others the way real ones do: an error, then hanging up. */
private class FakeTV(
    private val scope: CoroutineScope,
    private val apps: Map<String, String> = emptyMap(),
    private val ignores: Set<String> = emptySet(),
    private val hangsUpAfterOpening: Boolean = false,
    showing: String = "launcher",
) : LaunchTarget {
    override var isConnected = true
    override var currentApp = showing
    val links = mutableListOf<String>()
    val launcher = AppLauncher()

    override fun open(link: String) {
        assertTrue("$link was sent without a connection", isConnected)
        links += link
        if (link in ignores) return
        val app = apps[link]
        scope.launch {
            delay(100)
            if (app != null && !hangsUpAfterOpening) {
                if (currentApp.isNotEmpty()) currentApp = app
                return@launch
            }
            isConnected = false
            launcher.linkRejected()
            delay(1000)
            isConnected = true
            if (app != null) currentApp = app
        }
    }
}

class AppLauncherTest {
    private val hotstar = "in.startv.hotstar"

    @Test
    fun firstLinkWorks() = runTest {
        val tv = FakeTV(this, mapOf("https://www.youtube.com" to "com.google.android.youtube.tv"))
        assertEquals(Outcome.OPENED, tv.launcher.launch("com.google.android.youtube.tv", tv))
        assertEquals(listOf("https://www.youtube.com"), tv.links)
    }

    @Test
    fun goesOnAfterTheTVHangsUp() = runTest {
        val tv = FakeTV(this, mapOf("https://www.hotstar.com" to hotstar))
        assertEquals(Outcome.OPENED, tv.launcher.launch(hotstar, tv))
        assertEquals(listOf("hotstar://", "https://www.hotstar.com"), tv.links)
    }

    @Test
    fun hangingUpAfterOpeningIsNotAFailure() = runTest {
        val tv = FakeTV(this, mapOf("hotstar://" to hotstar), hangsUpAfterOpening = true)
        assertEquals(Outcome.OPENED, tv.launcher.launch(hotstar, tv))
        assertEquals(listOf("hotstar://"), tv.links)
    }

    @Test
    fun fallsBackToTheStorePage() = runTest {
        val store = "https://play.google.com/store/apps/details?id=$hotstar"
        val tv = FakeTV(this, mapOf(store to "com.android.vending"), ignores = setOf("https://www.hotstar.com"))
        assertEquals(Outcome.STORE_PAGE, tv.launcher.launch(hotstar, tv))
        assertEquals(listOf("hotstar://", "https://www.hotstar.com", store), tv.links)
    }

    @Test
    fun reportsFailure() = runTest {
        val tv = FakeTV(this)
        assertEquals(Outcome.FAILED, tv.launcher.launch("https://example.com", tv))
    }

    @Test
    fun tvThatDoesNotReportApps() = runTest {
        val working = FakeTV(this, mapOf("netflix://" to "com.netflix.ninja"), showing = "")
        assertEquals(Outcome.UNCONFIRMED, working.launcher.launch("com.netflix.ninja", working))
        assertEquals(listOf("netflix://"), working.links)

        val rejecting = FakeTV(this, mapOf("https://www.netflix.com/title" to "com.netflix.ninja"), showing = "")
        assertEquals(Outcome.UNCONFIRMED, rejecting.launcher.launch("com.netflix.ninja", rejecting))
        assertEquals(listOf("netflix://", "https://www.netflix.com/title"), rejecting.links)
    }

    @Test
    fun cancelling() = runTest {
        val tv = FakeTV(this, ignores = setOf("hotstar://"))
        val launch = launch { tv.launcher.launch(hotstar, tv) }
        delay(500)
        launch.cancel()
        launch.join()
        assertEquals(listOf("hotstar://"), tv.links)
    }
}
