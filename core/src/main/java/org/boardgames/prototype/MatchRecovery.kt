package org.boardgames.prototype

import org.json.JSONObject

/** One liveness policy for turn-based, hidden and simultaneous games. The transport has
 * independent requests in flight: an old timeout must not undo a newer successful contact. */
internal abstract class OnlineMatch(
    val id: String, val peer: String, val host: Boolean, val type: QijianInviteType, val game: BoardGame,
) {
    abstract val over: Boolean
    var pending = false
    var checking = false
    var lastCheck = 0L
    var contact = 0L
        private set
    private var disconnectedAt: Long? = null
    val connected get() = disconnectedAt == null

    fun seen() {
        contact++
        disconnectedAt = null
    }

    fun pause(now: Long) {
        contact++
        pending = false
        checking = false
        lastCheck = 0L
        if (disconnectedAt == null) disconnectedAt = now
    }

    /** Only an explicit reply to a current request can release a match automatically. */
    fun failed(ticket: Long, reply: JSONObject?, now: Long): Boolean {
        if (ticket != contact || over) return false
        if (disconnectedAt == null) disconnectedAt = now
        return reply?.opt("status") == "gone" && !reply.has("kind")
    }

    fun connection(ready: Boolean, now: Long): QijianConnection {
        val since = disconnectedAt
        return when {
            over || (ready && since == null) -> QijianConnection.ONLINE
            since != null && now - since >= 20_000 -> QijianConnection.LOST
            else -> QijianConnection.RECONNECTING
        }
    }
}

/** Keep only the public final reply, never a table, hidden layout or AI. A new room or an
 * offline game may start before the other device has returned from the background. */
internal class MatchHistory {
    private data class Key(val id: String, val peer: String, val game: BoardGame)
    private data class Finish(val time: Long, val host: Boolean, val json: String)
    private val recent = linkedMapOf<Key, Finish>()

    fun remember(match: OnlineMatch, snapshot: JSONObject, now: Long) {
        require(match.over && (match.host || match.game == BoardGame.FOOTBALL))
        recent[Key(match.id, match.peer, match.game)] = Finish(now, match.host, snapshot.toString())
        if (recent.size > 16) recent.remove(recent.keys.first())
    }

    fun reply(id: String, peer: String, game: BoardGame, kind: String, opening: Boolean, now: Long): JSONObject {
        recent.values.removeAll { now - it.time >= 30 * 60_000L }
        val finish = recent[Key(id, peer, game)]
        if (finish != null) {
            val allowed = when (game) {
                BoardGame.FOOTBALL -> kind == (if (finish.host) "fball_sync" else "fball_ping")
                else -> kind == "sync" || kind == "move" || kind == "resign"
            }
            if (allowed) return JSONObject(finish.json)
        }
        // An initial snapshot can race the join/accept response that creates the guest's table.
        return JSONObject().put("status", if (opening) "wait" else "gone")
    }
}
