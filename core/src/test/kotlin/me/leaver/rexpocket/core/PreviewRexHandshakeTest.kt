package me.leaver.rexpocket.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The phone against Rex's preview channel, a Rex whose API goes past the revision the phone asks
 * for. Runs only where REX_CHANNEL is `preview` and a Rex listens: rex-preview.yml runs rex-real.yml
 * with `rex_channel: preview`, which installs the preview from Superlogical's release manifest.
 *
 * The phone's session is wired as the app wires it, with [ClientOpen], so it asks for revision
 * [ClientOpen.API_REVISION]. Rex must hold the connection to that revision (its welcome says so, and
 * the action only that revision offers is registered), and the session must go live and list the
 * sessions the desk made.
 */
class PreviewRexHandshakeTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun thePhoneConnectsAtItsOwnRevisionAndListsTheSessions(): Unit = runBlocking {
        assumeTrue("REX_CHANNEL=preview (rex-preview.yml)", System.getenv("REX_CHANNEL") == "preview")
        val rex = RealRex()
        assumeTrue("rex plaintext listener on ${rex.endpoint.label()} (REX_TEST_HOST/REX_TEST_PORT)", rex.reachable)
        Desk(rex.endpoint).use { desk ->
            desk.connect()
            val (sid, _) = desk.newSession(1)
            val label = "preview-handshake-${System.nanoTime()}"
            desk.rename(sid, label)
            val peer = RexClient(apiRevision = ClientOpen.API_REVISION)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            // The phone's own connections, made exactly as PocketSession makes them with a ClientOpen.
            val made = CopyOnWriteArrayList<RexClient>()
            val opener = ClientOpen({ rex.endpoint }, { RexClient.defaultHttp() }, temporary.newFolder(), {}, {})
            val phone = PocketSession(
                rex.endpoint,
                clientOpen = opener,
                clientFactory = { RexClient(RexClient.defaultHttp(), apiRevision = ClientOpen.API_REVISION).also { made += it } },
            )
            try {
                peer.connect(rex.endpoint)
                val server = peer.call("server.status").getInt("api_revision")
                assertTrue(
                    "this Rex offers revision $server; the preview leg needs one past the phone's ${ClientOpen.API_REVISION}",
                    server > ClientOpen.API_REVISION,
                )

                phone.start(scope, preferredSessionId = null)
                withTimeout(15_000) { phone.awaitReady() }
                assertEquals(Phase.Live, phone.state.value.phase)
                val welcome = made.last().welcome!!
                assertEquals("the revision Rex settled on with the phone (Rex offers $server)", ClientOpen.API_REVISION, welcome.apiRevision)

                val listed = withTimeout(15_000) { phone.state.first { st -> st.sessions.any { it.id == sid } } }.sessions
                assertEquals(label, listed.first { it.id == sid }.label)

                // client.url.open is offered only at revision 19: Rex keeping it means it holds the phone there.
                val clientId = phone.state.value.clientId!!
                withTimeout(10_000) {
                    while (true) {
                        val actions = peer.call("client.inspect", JSONObject().put("client_id", clientId)).optJSONArray("actions")
                        if (actions != null && (0 until actions.length()).any { actions.getJSONObject(it).optString("name") == "client.url.open" }) break
                        delay(50)
                    }
                }
            } finally {
                phone.stop()
                scope.cancel()
                peer.close()
            }
        }
    }
}
