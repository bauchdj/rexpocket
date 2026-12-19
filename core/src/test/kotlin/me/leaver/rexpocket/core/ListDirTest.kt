package me.leaver.rexpocket.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.Closeable
import java.util.concurrent.CopyOnWriteArrayList

/** Insert path's folder listing: `block.method` `list_dir` on the shown pane, and Rex's answer read. */
class ListDirTest {
    @Test
    fun aFolderIsAskedOfTheShownPaneAndListedFoldersFirst(): Unit = runBlocking {
        FakeListDirRex().use { rex ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val session = PocketSession(rex.endpoint)
            try {
                session.start(scope)
                withTimeout(5_000) { session.state.first { it.phase == Phase.Live && it.view != null } }

                val listing = session.listDir("/w", limit = 50)

                val call = rex.listCalls.single()
                assertEquals("session:1", call.getString("session_id"))
                assertEquals("block:1", call.getString("block_id"))
                assertEquals("list_dir", call.getString("method"))
                val args = call.getJSONObject("args")
                assertEquals("/w", args.getString("path"))
                assertTrue(args.getBoolean("files"))
                assertEquals(50, args.getInt("limit"))

                assertEquals(DirStatus.Ok, listing.status)
                assertEquals("/w", listing.path)
                assertEquals("/root", listing.home)
                assertFalse(listing.truncated)
                assertEquals(listOf("A dir", "b", "lnk", ".hid", "f.txt"), listing.entries.map { it.name })
                assertEquals(listOf("f.txt"), listing.entries.filter { it.file }.map { it.name })
                assertEquals(listOf("lnk"), listing.entries.filter { it.symlink }.map { it.name })
                assertEquals(listOf("A dir", "b", "lnk", "f.txt"), listing.shown(hidden = false).map { it.name })
            } finally {
                session.stop()
                scope.cancel()
            }
        }
    }

    @Test
    fun emptyIsTheWorkingDirectoryAndAMissingFolderSaysSo(): Unit = runBlocking {
        FakeListDirRex().use { rex ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val session = PocketSession(rex.endpoint)
            try {
                session.start(scope)
                withTimeout(5_000) { session.state.first { it.phase == Phase.Live && it.view != null } }

                // The default limit is Insert path's own, and files are asked for.
                val here = session.listDir("")
                assertEquals("", rex.listCalls[0].getJSONObject("args").getString("path"))
                assertEquals(LIST_DIR_LIMIT, rex.listCalls[0].getJSONObject("args").getInt("limit"))
                assertEquals("/w", here.path)

                val missing = session.listDir("/nope")
                assertEquals(DirStatus.Missing, missing.status)
                assertEquals("/nope", missing.path)
                assertTrue(missing.entries.isEmpty())
            } finally {
                session.stop()
                scope.cancel()
            }
        }
    }

    @Test
    fun aRexWithoutListDirRefusesAndTheCallFails(): Unit = runBlocking {
        FakeListDirRex(knowsListDir = false).use { rex ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val session = PocketSession(rex.endpoint)
            try {
                session.start(scope)
                withTimeout(5_000) { session.state.first { it.phase == Phase.Live && it.view != null } }
                try {
                    session.listDir("")
                    fail("list_dir should have been refused")
                } catch (e: RexCallException) {
                    assertEquals("method_not_found", e.code)
                }
                assertEquals(Phase.Live, session.state.value.phase)
            } finally {
                session.stop()
                scope.cancel()
            }
        }
    }
}

/** One session, one tab, one pane; `block.method` `list_dir` answers as preview.22's Rex does. */
private class FakeListDirRex(private val knowsListDir: Boolean = true) : Closeable {
    private val server = MockWebServer()

    /** The payload of each `block.method` call, in order. */
    val listCalls = CopyOnWriteArrayList<JSONObject>()

    val endpoint: Endpoint

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                when (request.path) {
                    "/api/control" -> MockResponse().withWebSocketUpgrade(control())
                    else -> MockResponse().setResponseCode(404)
                }
        }
        server.start()
        endpoint = Endpoint(server.hostName, server.port, plaintext = true)
    }

    private fun control() = object : WebSocketListener() {
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, reason)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val message = JSONObject(text)
            when (message.optString("type")) {
                "hello" -> webSocket.send(
                    JSONObject()
                        .put("type", "welcome")
                        .put("api_revision", 11)
                        .put("limits", JSONObject().put("max_message_bytes", 1_048_576))
                        .put("client", JSONObject().put("id", "client:test").put("reconnect_token", "tok:test"))
                        .toString(),
                )
                "request" -> handle(
                    webSocket,
                    message.getString("id"),
                    message.getString("method"),
                    message.optJSONObject("payload") ?: JSONObject(),
                )
            }
        }
    }

    private fun handle(webSocket: WebSocket, id: String, method: String, payload: JSONObject) {
        when (method) {
            "action.list" -> webSocket.send(response(id, JSONObject().put("actions", JSONArray())))
            "session.bootstrap" -> webSocket.send(
                response(
                    id,
                    JSONObject()
                        .put("attach_all", JSONObject().put("sessions", sessions()))
                        .put("selected_session", JSONObject().put("view", viewJson())),
                ),
            )
            "session.attach_all", "session.list" -> webSocket.send(response(id, JSONObject().put("sessions", sessions()), seq = 10))
            "session.attach" -> webSocket.send(response(id, JSONObject().put("view", viewJson()), seq = 10))
            "session.view" -> webSocket.send(response(id, viewJson()))
            "block.method" -> {
                if (payload.getString("method") != "list_dir" || !knowsListDir) {
                    webSocket.send(error(id, "method_not_found", 404, "unknown method ${payload.optString("method")}"))
                    return
                }
                listCalls += payload
                webSocket.send(response(id, listing(payload.getJSONObject("args").getString("path"))))
            }
            "com.superlogical.terminal.program_status" ->
                webSocket.send(response(id, JSONObject().put("records", JSONArray())))
            "com.superlogical.terminal.pwd", "com.superlogical.terminal.process", "com.superlogical.terminal.title" ->
                webSocket.send(response(id, JSONObject()))
            else -> webSocket.send(error(id, "method_not_found", 404, "unknown method $method"))
        }
    }

    private fun listing(path: String): JSONObject {
        val missing = path == "/nope"
        val entries = if (missing) JSONArray() else JSONArray()
            .put(JSONObject().put("name", "b"))
            .put(JSONObject().put("name", "f.txt").put("file", true))
            .put(JSONObject().put("name", ".hid"))
            .put(JSONObject().put("name", "lnk").put("symlink", true))
            .put(JSONObject().put("name", "A dir"))
        return JSONObject()
            .put("path", path.ifEmpty { "/w" })
            .put("home", "/root")
            .put("status", if (missing) "missing" else "ok")
            .put("entries", entries)
            .put("truncated", false)
    }

    private fun sessions() = JSONArray().put(JSONObject().put("session_id", "session:1").put("label", "session:1"))

    private fun viewJson(): JSONObject {
        val block = JSONObject()
            .put("block_id", "block:1")
            .put("label", "block:1")
            .put("creator_name", "com.superlogical.terminal")
        val window = JSONObject()
            .put("window_id", "win:1")
            .put("label", "tab")
            .put("focused_block_id", "block:1")
            .put("layers", JSONArray().put(JSONObject().put("blocks", JSONArray().put(block))))
        return JSONObject()
            .put("revision", 1)
            .put("session_id", "session:1")
            .put("label", "session:1")
            .put("active_window_id", "win:1")
            .put("windows", JSONArray().put(window))
    }

    private fun response(id: String, payload: JSONObject, seq: Long = 0) = JSONObject()
        .put("type", "response")
        .put("id", id)
        .put("seq", seq)
        .put("payload", payload)
        .toString()

    private fun error(id: String, code: String, status: Int, message: String) = JSONObject()
        .put("type", "response")
        .put("id", id)
        .put("error", JSONObject().put("code", code).put("status", status).put("message", message))
        .toString()

    override fun close() {
        server.shutdown()
    }
}
