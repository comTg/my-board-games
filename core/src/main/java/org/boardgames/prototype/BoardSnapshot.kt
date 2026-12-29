package org.boardgames.prototype

import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/** The wire snapshot only carries actions; the rules reconstruct the actual position. */
internal object BoardSnapshot {
    // Only legacy Gomoku frames may omit the game type.
    fun readGame(body: JSONObject): BoardGame? = if (!body.has("game")) BoardGame.GOMOKU
        else (body.opt("game") as? String)?.let(BoardGame::fromWire)

    /** A guest that asks reads its side from the snapshot. Older ones never ask and always play second. */
    fun askSide(body: JSONObject): JSONObject = body.put("side", "random")

    fun dealGuest(request: JSONObject, random: Random = Random.Default): Int =
        if (request.opt("side") == "random") random.nextInt(1, 3) else 2

    /** Older hosts do not name the guest's side; they always move first. */
    fun readGuest(body: JSONObject): Int? = if (!body.has("guest")) 2
        else (body.opt("guest") as? Int)?.takeIf { it in 1..2 }

    fun write(body: JSONObject, position: BoardPosition, guest: Int = 2): JSONObject = body
        .put("moves", JSONArray(position.moves)).put("resigned", position.resigned ?: 0).put("guest", guest)

    fun read(body: JSONObject, id: String, game: BoardGame, confirmed: BoardPosition? = null): BoardPosition? {
        if (body.optString("kind") !in setOf("position", "snapshot") || body.opt("id") != id || readGame(body) != game) return null
        val array = body.optJSONArray("moves")?.takeIf { it.length() <= game.maxMoves } ?: return null
        val resigned = (body.opt("resigned") as? Int)?.takeIf { it in 0..2 } ?: return null
        val moves = List(array.length()) { array.opt(it) as? Int ?: return null }
        // Polling a long game must not solve all earlier reveals on the UI thread again.
        if (confirmed != null && confirmed.game == game && confirmed.winner == null &&
            moves.size >= confirmed.moves.size && moves.subList(0, confirmed.moves.size) == confirmed.moves) {
            var next: BoardPosition = confirmed
            for (i in confirmed.moves.size until moves.size) next = next.play(next.turn, moves[i]) ?: return null
            return if (resigned == 0) next else next.resign(resigned)
        }
        return BoardPosition.restore(game, moves, resigned.takeIf { it != 0 })
    }

    /** Sync can replay the same prefix or extend it, but cannot replace a confirmed move. */
    fun follows(current: BoardPosition, incoming: BoardPosition): Boolean =
        current.game == incoming.game && incoming.revision >= current.revision &&
            incoming.moves.size >= current.moves.size &&
            (current.winner == null || incoming.revision == current.revision && incoming.resigned == current.resigned) &&
            incoming.moves.subList(0, current.moves.size) == current.moves
}
