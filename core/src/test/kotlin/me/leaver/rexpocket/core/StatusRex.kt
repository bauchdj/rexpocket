package me.leaver.rexpocket.core

import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/**
 * A Rex for the tests of what programs report: sessions of tabs of panes, each pane with the
 * status records its program set, and a title. [report], [dropRecords] and [setTitle] do what a
 * program or Rex does and tell every client that may hear it with the block events Rex sends
 * (`program_status_changed`, `program_status_removed`, `title_changed`); [focus] and [take] are
 * what a desk does to a session (`active_window_changed`, `block_owner_changed`), done here
 * without a second connection. A client Rex knows by its id says what it is (`client.inspect`):
 * [DESK] is Rex.app on a Mac, [SCRIPT] a client that is no desk app.
 *
 * Events go to the clients attached to the session and to those that bootstrapped with
 * `event_scope` `all`, block events too; with [blockEventsOnlyWhenAttached], block events only to
 * the attached ones, which is what the phone met on a person's Mac.
 */
internal class StatusRex(
    private val clock: () -> Long = System::currentTimeMillis,
    private val blockEventsOnlyWhenAttached: Boolean = false,
) : Closeable {
    private class Tab(val id: String, val blocks: MutableList<String>)

    private class Session(val id: String, val tabs: MutableList<Tab>) {
        /** The newest tab is the active one, as when a person adds tabs one after another. */
        var active: String? = tabs.lastOrNull()?.id
        var revision = 1L
    }

    private class Conn(val socket: WebSocket, val id: String) {
        val attached: MutableSet<String> = ConcurrentHashMap.newKeySet()
        @Volatile var all = false
    }

    private class Refusal(val code: String, val status: Int, message: String) : Exception(message)

    private val ids = AtomicLong()
    private val sessions = LinkedHashMap<String, Session>()
    private val conns = CopyOnWriteArrayList<Conn>()
    private val owners = HashMap<String, String>()
    private val statuses = HashMap<String, LinkedHashMap<String, JSONObject>>()
    private val titles = HashMap<String, Pair<String, String>>()
    private val refused: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Every request that reached this Rex, as `method block-or-session`, in order. */
    val calls = CopyOnWriteArrayList<String>()

    /** What clients typed into panes, in order: `block key` for each `client.key`, `block paste` for a paste. */
    val typed = CopyOnWriteArrayList<String>()

    private val server = MockWebServer()
    val endpoint: Endpoint

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/control" -> MockResponse().withWebSocketUpgrade(control())
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        endpoint = Endpoint(server.hostName, server.port, plaintext = true)
    }

    /** A new session of [tabs] tabs of one pane each; its id, and each tab's id with its pane's. */
    fun newSession(tabs: Int = 2): Pair<String, List<Pair<String, String>>> = synchronized(this) {
        val made = List(tabs) { Tab(next("window"), mutableListOf(next("block"))) }
        val session = Session(next("session"), made.toMutableList())
        sessions[session.id] = session
        session.id to made.map { it.id to it.blocks.first() }
    }

    /** A pane beside [anchor], in its tab; the view changes. */
    fun split(sid: String, anchor: String): String = synchronized(this) {
        val session = sessions.getValue(sid)
        val block = next("block")
        session.tabs.first { anchor in it.blocks }.blocks += block
        viewChanged(session)
        block
    }

    /** A desk shows [window]: Rex's active tab moves there, for every client. */
    fun focus(sid: String, window: String): Unit = synchronized(this) {
        val session = sessions.getValue(sid)
        if (session.active == window) return
        session.active = window
        session.revision++
        sessionEvent(sid, "active_window_changed", JSONObject().put("window_id", window))
        sessionEvent(sid, "session_view_changed", JSONObject().put("revision", session.revision))
    }

    /** [by], a desk by default, takes the pane. */
    fun take(sid: String, block: String, by: String = DESK): Unit = synchronized(this) {
        val session = sessions.getValue(sid)
        val previous = owners.put(block, by)
        val change = JSONObject().put("block_id", block).put("owner", by).put("reason", "take")
        previous?.let { change.put("previous", it) }
        sessionEvent(sid, "block_owner_changed", change)
        viewChanged(session)
    }

    /**
     * The program in [block] reports [state] for record [id] ("" is the root record). Null [state]
     * is the program clearing the record and those under it, told with `program_status_removed`.
     * [quiet] changes what `program_status` answers without telling anyone.
     */
    fun report(
        block: String,
        state: String?,
        kind: String? = null,
        msg: String? = null,
        app: String? = null,
        title: String? = null,
        id: String = ROOT,
        quiet: Boolean = false,
    ): Unit = synchronized(this) {
        val sid = sessionOf(block) ?: return
        val records = statuses.getOrPut(block) { LinkedHashMap() }
        if (state == null) {
            val gone = records.keys.filter { id == ROOT || it == id || it.startsWith("$id/") }
            if (gone.isEmpty()) return
            gone.forEach { records.remove(it) }
            if (!quiet) blockEvent(sid, block, "program_status_removed", JSONObject().put("ids", JSONArray(gone)).put("reason", "clear"))
            return
        }
        val record = JSONObject()
        if (id != ROOT) record.put("id", id)
        record.put("state", state)
        kind?.let { record.put("kind", it) }
        app?.let { record.put("app", it) }
        (app ?: inheritedApp(records, id))?.let { record.put("effective_app", it) }
        title?.let { record.put("title", it) }
        msg?.let { record.put("msg", it) }
        record.put("updated_at", Instant.ofEpochMilli(clock()).toString())
        record.put("owner", JSONObject().put("pid", 4242).put("name", "bash"))
        records[id] = record
        if (!quiet) blockEvent(sid, block, "program_status_changed", JSONObject().put("id", id).put("record", record).put("reason", "report"))
    }

    /**
     * Rex drops exactly the records [ids] of [block] on its own ("" is the root record), as it does
     * with a program's working and blocked records when the shell prompts again.
     */
    fun dropRecords(block: String, ids: List<String>, reason: String = "prompt"): Unit = synchronized(this) {
        val sid = sessionOf(block) ?: return
        val records = statuses[block] ?: return
        val gone = ids.filter { it in records }
        if (gone.isEmpty()) return
        gone.forEach { records.remove(it) }
        blockEvent(sid, block, "program_status_removed", JSONObject().put("ids", JSONArray(gone)).put("reason", reason))
    }

    /** The program [owner] in [block] sets the title [title]: `title_changed` with the title and its owner. */
    fun setTitle(block: String, title: String, owner: String = "omp"): Unit = synchronized(this) {
        val sid = sessionOf(block) ?: return
        titles[block] = title to owner
        blockEvent(sid, block, "title_changed", JSONObject().put("title", title).put("owner", JSONObject().put("pid", 4343).put("name", owner)))
    }

    /** The records [block]'s program reported, as Rex lists them. */
    fun programStatus(block: String): JSONArray = synchronized(this) {
        JSONArray().apply { statuses[block]?.values?.forEach { put(JSONObject(it.toString())) } }
    }

    /** From now on [method] fails, until [allow] says otherwise. */
    fun refuse(method: String) {
        refused += method
    }

    fun allow(method: String) {
        refused -= method
    }

    private fun next(kind: String) = "$kind:${ids.incrementAndGet()}"

    private fun sessionOf(block: String) = sessions.values.firstOrNull { s -> s.tabs.any { block in it.blocks } }?.id

    private fun inheritedApp(records: Map<String, JSONObject>, id: String): String? {
        var at = id
        while (at.isNotEmpty()) {
            at = at.substringBeforeLast('/', "")
            records[at]?.optNullableString("app")?.let { return it }
        }
        return null
    }

    private fun viewChanged(session: Session) {
        session.revision++
        sessionEvent(session.id, "session_view_changed", JSONObject().put("revision", session.revision))
    }

    private fun sessionEvent(sid: String, type: String, payload: JSONObject, block: Boolean = false) {
        val text = JSONObject().put("type", "event").put(
            "payload",
            JSONObject().put("type", "session_event").put(
                "payload",
                JSONObject().put("session_id", sid).put("event", JSONObject().put("type", type).put("payload", payload)),
            ),
        ).toString()
        for (conn in conns) {
            val attached = sid in conn.attached
            val hears = if (block && blockEventsOnlyWhenAttached) attached else attached || conn.all
            if (hears) conn.socket.send(text)
        }
    }

    private fun blockEvent(sid: String, block: String, name: String, payload: JSONObject) =
        sessionEvent(sid, "block_event", JSONObject().put("block_id", block).put("name", name).put("payload", payload), block = true)

    private fun control() = object : WebSocketListener() {
        private var conn: Conn? = null

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, reason)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            conn?.let { conns -= it }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: okhttp3.Response?) {
            conn?.let { conns -= it }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val message = JSONObject(text)
            when (message.optString("type")) {
                "hello" -> {
                    val made = Conn(webSocket, "client:phone-" + ids.incrementAndGet())
                    conn = made
                    conns += made
                    webSocket.send(
                        JSONObject()
                            .put("type", "welcome")
                            .put("api_revision", 11)
                            .put("limits", JSONObject().put("max_message_bytes", 1_048_576))
                            .put("client", JSONObject().put("id", made.id).put("reconnect_token", "tok:" + made.id))
                            .toString(),
                    )
                }
                "request" -> handle(conn ?: return, message)
            }
        }
    }

    private fun handle(conn: Conn, message: JSONObject) {
        val id = message.getString("id")
        val method = message.getString("method")
        val payload = message.optJSONObject("payload") ?: JSONObject()
        calls += "$method ${payload.optString("block_id").ifEmpty { payload.optString("session_id") }}"
        val reply = JSONObject().put("type", "response").put("id", id).put("seq", 0)
        synchronized(this) {
            try {
                if (method in refused) throw Refusal("internal", 500, "$method refused")
                reply.put("payload", answer(conn, method, payload))
            } catch (e: Refusal) {
                reply.put("error", JSONObject().put("code", e.code).put("status", e.status).put("message", e.message))
            }
            conn.socket.send(reply.toString())
        }
    }

    private fun session(payload: JSONObject): Session {
        val sid = payload.optString("session_id")
        return sessions[sid] ?: throw Refusal("session_not_found", 404, "session $sid not found")
    }

    private fun answer(conn: Conn, method: String, payload: JSONObject): JSONObject = when (method) {
        "action.list" -> JSONObject().put("actions", JSONArray())
        "session.bootstrap" -> {
            conn.all = payload.optString("event_scope") == "all"
            val selected = payload.optNullableString("preferred_session_id")?.takeIf { it in sessions } ?: sessions.keys.first()
            conn.attached += selected
            JSONObject()
                .put("attach_all", JSONObject().put("sessions", listed()))
                .put("selected_session", JSONObject().put("view", view(sessions.getValue(selected))))
        }
        "session.attach_all", "session.list" -> JSONObject().put("sessions", listed())
        "session.attach" -> {
            val session = session(payload)
            conn.attached += session.id
            JSONObject().put("view", view(session))
        }
        "session.view" -> view(session(payload))
        "com.superlogical.terminal.program_status" ->
            JSONObject().put("records", programStatus(payload.optString("block_id")))
        "com.superlogical.terminal.pwd" -> JSONObject()
        "com.superlogical.terminal.process" -> {
            val bash = JSONObject().put("pid", 4242).put("name", "bash").put("argv0", "bash").put("cwd", "/root")
            JSONObject().put("child", bash).put("foreground", bash).put("home", "/root")
        }
        "com.superlogical.terminal.title" -> {
            val set = titles[payload.optString("block_id")]
            JSONObject().put("title", set?.first ?: "root@rex: ~").put("owner", JSONObject().put("pid", 4242).put("name", set?.second ?: "bash"))
        }
        // As Rex: what a client said about itself, never what it shows.
        "client.inspect" -> {
            val client = payload.optString("client_id")
            val info = when (client) {
                DESK -> JSONObject().put("kind", "app").put("platform", "macos")
                SCRIPT -> JSONObject().put("kind", "app").put("platform", "other")
                else -> throw Refusal("not_found", 404, "client $client not found")
            }
            JSONObject().put("client", JSONObject().put("client_id", client).put("info", info))
        }
        // Typing is only noted, not run: what a pane's terminal does with a key is not this Rex's business.
        "client.key" -> {
            typed += payload.optString("block_id") + " " + payload.getJSONObject("key").optString("key")
            JSONObject()
        }
        "block.event" -> {
            typed += payload.optString("block_id") + " " + payload.getJSONObject("event").optString("type")
            JSONObject()
        }
        else -> throw Refusal("method_not_found", 404, "unknown method $method")
    }

    private fun listed() = JSONArray().apply {
        sessions.values.forEach { put(JSONObject().put("session_id", it.id).put("label", it.id)) }
    }

    private fun view(session: Session): JSONObject {
        val windows = JSONArray()
        for (tab in session.tabs) {
            val blocks = JSONArray()
            for (block in tab.blocks) {
                val json = JSONObject().put("block_id", block).put("label", block).put("creator_name", "com.superlogical.terminal")
                owners[block]?.let { json.put("owner", it) }
                blocks.put(json)
            }
            windows.put(
                JSONObject()
                    .put("window_id", tab.id)
                    .put("label", tab.id)
                    .put("focused_block_id", tab.blocks.first())
                    .put("layers", JSONArray().put(JSONObject().put("blocks", blocks))),
            )
        }
        return JSONObject()
            .put("revision", session.revision)
            .put("session_id", session.id)
            .put("label", session.id)
            .put("active_window_id", session.active)
            .put("windows", windows)
    }

    override fun close() {
        conns.forEach { runCatching { it.socket.close(1001, "bye") } }
        server.shutdown()
    }

    companion object {
        /** Rex.app on a Mac, as a client that took a pane. */
        const val DESK = "client:desk"

        /** A client that is an app but no desk's: a script. */
        const val SCRIPT = "client:script"

        /** The root record's id, as Rex writes it in events and `program_status_removed`. */
        private const val ROOT = ""
    }
}
