package me.leaver.rexpocket.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.net.Socket
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * The host dialog's Test connection, step by step, against a scripted Rex and things that are not
 * Rex. The SSH answers are classified from the exceptions the tunnel throws; the tunnel itself
 * needs a real SSH server, which these tests do not run.
 */
class ConnectionCheckTest {
    private val closers = mutableListOf<AutoCloseable>()

    @After
    fun close() {
        closers.reversed().forEach { runCatching { it.close() } }
    }

    private fun <T : AutoCloseable> T.closed(): T = also { closers += it }

    private fun steps(r: CheckReport) = r.steps.map { it.first }

    private fun run(target: CheckTarget, timeouts: CheckTimeouts = CheckTimeouts(), route: suspend () -> CheckRoute = { CheckRoute() }) =
        runBlocking { withTimeout(60_000) { ConnectionCheck(target, route = route, timeouts = timeouts).run() } }

    /** A Rex that answers the hello with a welcome of API revision [revision]. */
    private fun rex(revision: Int = 17): MockWebServer = MockWebServer().closed().also { server ->
        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (JSONObject(text).optString("type") != "hello") return
                    webSocket.send(
                        JSONObject()
                            .put("type", "welcome")
                            .put("api_revision", revision)
                            .put("client", JSONObject().put("id", "check"))
                            .toString(),
                    )
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, reason)
                }
            }),
        )
        server.start()
    }

    @Test
    fun aRexPortPassesEveryStepAndSaysItsApiRevision() {
        val server = rex(revision = 17)
        val seen = mutableListOf<CheckReport>()
        val report = runBlocking {
            ConnectionCheck(CheckTarget(server.hostName, server.port, plaintext = true)).run { seen += it }
        }
        assertEquals(listOf(CheckStep.Resolve, CheckStep.Connect, CheckStep.Rex, CheckStep.Api), steps(report))
        assertTrue(report.toString(), report.passed)
        assertEquals(17, report.apiRevision)
        assertEquals(StepResult.Passed("17"), report.of(CheckStep.Api))
        assertNull(report.seenHostKey)
        // Each step was shown running before it passed.
        assertTrue(seen.any { it.of(CheckStep.Connect) == StepResult.Running })
    }

    @Test
    fun anOlderRexStillPassesAndSaysItsRevision() {
        val server = rex(revision = 9)
        val report = run(CheckTarget(server.hostName, server.port, plaintext = true))
        assertTrue(report.toString(), report.passed)
        assertEquals(StepResult.Passed("9"), report.of(CheckStep.Api))
    }

    @Test
    fun aClosedPortIsRefusedAndTheRestIsNotTried() {
        val port = ServerSocket(0).use { it.localPort }
        val report = run(CheckTarget("127.0.0.1", port, plaintext = true))
        assertEquals(CheckFailure.Refused, (report.of(CheckStep.Connect) as StepResult.Failed).failure)
        assertEquals(StepResult.NotReached, report.of(CheckStep.Rex))
        assertEquals(StepResult.NotReached, report.of(CheckStep.Api))
        assertTrue(report.finished)
        assertFalse(report.passed)
    }

    @Test
    fun aNameThatDoesNotResolveStopsAtTheName() {
        val report = runBlocking {
            ConnectionCheck(CheckTarget("nowhere.invalid", 7297, plaintext = true), resolve = { throw UnknownHostException(it) }).run()
        }
        assertEquals(CheckFailure.UnknownHost, (report.of(CheckStep.Resolve) as StepResult.Failed).failure)
        assertEquals(StepResult.NotReached, report.of(CheckStep.Connect))
    }

    @Test
    fun aWebServerThatIsNotRexIsSaidToBeNotRex() {
        val web = MockWebServer().closed()
        web.enqueue(MockResponse().setResponseCode(404))
        web.start()
        val report = run(CheckTarget(web.hostName, web.port, plaintext = true))
        assertEquals(StepResult.Passed("${web.hostName}:${web.port}"), report.of(CheckStep.Connect))
        assertEquals(CheckFailure.NotRex, (report.of(CheckStep.Rex) as StepResult.Failed).failure)
    }

    @Test
    fun aRexThatRefusesThisPhoneIsSaidSo() {
        val web = MockWebServer().closed()
        web.enqueue(MockResponse().setResponseCode(401))
        web.start()
        val report = run(CheckTarget(web.hostName, web.port, plaintext = true))
        assertEquals(CheckFailure.RexRefused, (report.of(CheckStep.Rex) as StepResult.Failed).failure)
    }

    @Test
    fun aPortThatNeverAnswersTimesOutAtRex() {
        val silent = SilentServer().closed()
        val report = run(CheckTarget("127.0.0.1", silent.port, plaintext = true), CheckTimeouts(rexMs = 800))
        assertEquals(CheckFailure.RexNoAnswer, (report.of(CheckStep.Rex) as StepResult.Failed).failure)
    }

    @Test
    fun cancellingEndsTheCheckAtOnceWithTheRunningStepCanceled() = runBlocking {
        val silent = SilentServer().closed()
        val running = CompletableDeferred<Unit>()
        var last: CheckReport? = null
        val job = async {
            ConnectionCheck(CheckTarget("127.0.0.1", silent.port, plaintext = true)).run { r ->
                last = r
                if (r.of(CheckStep.Rex) == StepResult.Running) running.complete(Unit)
            }
        }
        withTimeout(10_000) { running.await() }
        val started = System.nanoTime()
        job.cancelAndJoin()
        assertTrue("took ${(System.nanoTime() - started) / 1_000_000} ms", System.nanoTime() - started < 3_000_000_000L)
        val report = last!!
        assertTrue(report.finished)
        assertEquals(StepResult.Failed(CheckFailure.Canceled), report.of(CheckStep.Rex))
        assertEquals(StepResult.NotReached, report.of(CheckStep.Api))
    }

    @Test
    fun aTailnetHostUsesTheRouteItIsGivenAndSaysWhyThereIsNone() {
        val server = rex()
        val target = CheckTarget(server.hostName, server.port, plaintext = true, viaTailnet = true)
        val ok = run(target)
        assertEquals(listOf(CheckStep.Tailnet, CheckStep.Connect, CheckStep.Rex, CheckStep.Api), steps(ok))
        assertTrue(ok.toString(), ok.passed)

        val none = run(target) { throw CheckRouteException(CheckFailure.TailnetNotJoined, null) }
        assertEquals(CheckFailure.TailnetNotJoined, (none.of(CheckStep.Tailnet) as StepResult.Failed).failure)
        assertEquals(StepResult.NotReached, none.of(CheckStep.Connect))
    }

    @Test
    fun aNodeWithNoProxyIsDialedByName() {
        val server = rex()
        val dialed = CopyOnWriteArrayList<Pair<String, Int>>()
        val dialer = StreamDialer { host, port, _ ->
            dialed += host to port
            LoopbackStream(Socket(server.hostName, server.port))
        }
        val target = CheckTarget("mac.netbird.cloud", 7297, plaintext = true, viaTailnet = true)
        val report = run(target) { CheckRoute(dialer = dialer) }
        assertEquals(listOf(CheckStep.Tailnet, CheckStep.Connect, CheckStep.Rex, CheckStep.Api), steps(report))
        assertTrue(report.toString(), report.passed)
        // The port step, then the Rex connection: both are dials for the unresolved name.
        assertTrue(dialed.toString(), dialed.size >= 2 && dialed.all { it == "mac.netbird.cloud" to 7297 })
    }

    @Test
    fun aTailnetNodeThatFailsOrIsTooSlowIsDown() {
        val target = CheckTarget("host.tail1234.ts.net", 7297, plaintext = true, viaTailnet = true)
        val broken = run(target) { throw IllegalStateException("node would not start") }
        assertEquals(StepResult.Failed(CheckFailure.TailnetDown, "node would not start"), broken.of(CheckStep.Tailnet))

        val slow = run(target, CheckTimeouts(tailnetMs = 200)) {
            delay(10_000)
            CheckRoute()
        }
        assertEquals(CheckFailure.TailnetDown, (slow.of(CheckStep.Tailnet) as StepResult.Failed).failure)
        assertEquals(StepResult.NotReached, slow.of(CheckStep.Connect))
    }

    // SSH. The tunnel needs a real server for a host key or a sign-in, so these are the steps around it.

    @Test
    fun anSshHostHasTheHostKeyAndSignInStepsBetweenThePortAndRex() {
        val silent = SilentServer().closed()
        val target = CheckTarget("127.0.0.1", silent.port, plaintext = true, sshUser = "me", credentials = SshCredentials(password = "pw"))
        val report = run(target, CheckTimeouts(sshMs = 500))
        assertEquals(
            listOf(CheckStep.Resolve, CheckStep.Connect, CheckStep.HostKey, CheckStep.SignIn, CheckStep.Rex, CheckStep.Api),
            steps(report),
        )
        assertTrue(report.of(CheckStep.Connect) is StepResult.Passed)
        // The server never says SSH: no key was seen, and nothing after it was tried.
        assertEquals(StepResult.Failed(CheckFailure.TimedOut), report.of(CheckStep.HostKey))
        assertNull(report.seenHostKey)
        assertEquals(StepResult.NotReached, report.of(CheckStep.SignIn))
        assertEquals(StepResult.NotReached, report.of(CheckStep.Rex))
    }

    @Test
    fun aPortThatDoesNotSpeakSshFailsTheHandshake() {
        val server = BannerServer("not ssh").closed()
        val target = CheckTarget("127.0.0.1", server.port, plaintext = true, sshUser = "me", credentials = SshCredentials(password = "pw"))
        val report = run(target, CheckTimeouts(sshMs = 10_000))
        assertEquals(CheckFailure.Handshake, (report.of(CheckStep.HostKey) as StepResult.Failed).failure)
        assertEquals(StepResult.NotReached, report.of(CheckStep.SignIn))
    }

    @Test
    fun aHostKeyNotTrustedYetOrNotTheTrustedOneIsTold() {
        val creds = SshCredentials(password = "pw")
        assertEquals(
            StepResult.Failed(CheckFailure.HostKeyUnknown, "SHA256:abc"),
            sshFailure(SshHostKeyException("SHA256:abc", changed = false), creds),
        )
        assertEquals(
            StepResult.Failed(CheckFailure.HostKeyChanged, "SHA256:def"),
            sshFailure(SshHostKeyException("SHA256:def", changed = true), creds),
        )
    }

    @Test
    fun aRefusedSignInIsToldApartFromAnUnusableKeyAndFromNothingToSignInWith() {
        val password = SshCredentials(password = "pw")
        val refused = SshAuthException("The password or key was refused")
        assertEquals(CheckFailure.SignInRefused, sshFailure(refused, password).failure)
        assertEquals(CheckFailure.NoCredentials, sshFailure(refused, SshCredentials()).failure)
        assertEquals(CheckFailure.KeyUnreadable, sshFailure(SshAuthException("The private key could not be read: x"), password).failure)
        assertEquals(CheckFailure.KeyUnreadable, sshFailure(SshAuthException("The key's passphrase was refused"), password).failure)
    }

    @Test
    fun otherSshFailuresAreTheHandshakeOrATimeout() {
        val creds = SshCredentials(password = "pw")
        assertEquals(CheckFailure.Handshake, sshFailure(SshException("Algorithm negotiation fail"), creds).failure)
        assertEquals(CheckFailure.TimedOut, sshFailure(SshException("timeout: socket is not established"), creds).failure)
    }

    @Test
    fun aTargetNeverPrintsItsCredentials() {
        val target = CheckTarget("host", 22, plaintext = true, sshUser = "me", credentials = SshCredentials(password = "hunter2", passphrase = "swordfish"))
        assertFalse(target.toString().contains("hunter2"))
        assertFalse(target.toString().contains("swordfish"))
    }

    /** Says one line to whoever connects, then hangs up. */
    private class BannerServer(private val line: String) : AutoCloseable {
        private val server = ServerSocket(0)
        val port = server.localPort

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    runCatching {
                        server.accept().use { it.getOutputStream().apply { write("$line\r\n".toByteArray()); flush() } }
                    }
                }
            }
        }

        override fun close() = server.close()
    }

    /** Accepts connections and never says a word. */
    private class SilentServer : AutoCloseable {
        private val server = ServerSocket(0)
        private val held = mutableListOf<Socket>()
        val port = server.localPort

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) runCatching { synchronized(held) { held += server.accept() } }
            }
        }

        override fun close() {
            server.close()
            synchronized(held) { held.forEach { runCatching { it.close() } } }
        }
    }

    /** A [DialedStream] on an ordinary socket. */
    private class LoopbackStream(private val socket: Socket) : DialedStream {
        override val input = socket.getInputStream()
        override val output = socket.getOutputStream()
        override fun setReadTimeout(millis: Int) {
            socket.soTimeout = millis
        }
        override fun shutdownInput() = socket.shutdownInput()
        override fun shutdownOutput() = socket.shutdownOutput()
        override fun close() = socket.close()
    }
}
