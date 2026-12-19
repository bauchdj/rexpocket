package me.leaver.rexpocket.core

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ScriptedRexTest {
    /** Rex's own_block and disown_block without block_ids reach every pane of the session. */
    @Test
    fun ownAndDisownWithoutBlockIdsReachEveryPaneOfTheSession() = runBlocking {
        ScriptedRex().use { rex ->
            Desk(rex.endpoint).use { desk ->
                desk.connect()
                val (sid, tabs) = desk.newSession(tabs = 2)
                val panes = tabs.map { it.second }
                val client = RexClient()
                try {
                    val me = client.connect(rex.endpoint).clientId
                    client.call("session.attach", JSONObject().put("session_id", sid))

                    client.call("session.own_block", JSONObject().put("session_id", sid).put("mode", "take"))
                    assertEquals(panes.map { me }, panes.map { desk.ownerOf(sid, it) })

                    // The first pane came with session.create, which claims nothing; the second the
                    // desk made with new_window, so its claim brings it back to the desk.
                    client.call("session.disown_block", JSONObject().put("session_id", sid).put("block_ids", JSONArray()))
                    assertEquals(listOf(null, desk.id), panes.map { desk.ownerOf(sid, it) })
                } finally {
                    client.close()
                }
            }
        }
    }
}
