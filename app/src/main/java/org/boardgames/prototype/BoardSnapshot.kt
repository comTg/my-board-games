package org.boardgames.prototype

import org.json.JSONArray
import org.json.JSONObject

/** The wire snapshot only carries actions; the rules reconstruct the actual position. */
internal object BoardSnapshot {
    // Only legacy Gomoku frames may omit the game type.
    fun readGame(body: JSONObject): BoardGame? = if (!body.has("game")) BoardGame.GOMOKU
        else (body.opt("game") as? String)?.let(BoardGame::fromWire)

    fun write(body: JSONObject, position: BoardPosition): JSONObject = body
        .put("moves", JSONArray(position.moves)).put("resigned", position.resigned ?: 0)

    fun read(body: JSONObject, id: String, game: BoardGame): BoardPosition? {
        if (body.optString("kind") !in setOf("position", "snapshot") || body.opt("id") != id || readGame(body) != game) return null
        val array = body.optJSONArray("moves")?.takeIf { it.length() <= game.maxMoves } ?: return null
        val resigned = (body.opt("resigned") as? Int)?.takeIf { it in 0..2 } ?: return null
        val moves = List(array.length()) { array.opt(it) as? Int ?: return null }
        return BoardPosition.restore(game, moves, resigned.takeIf { it != 0 })
    }

    /** Sync can replay the same prefix or extend it, but cannot replace a confirmed move. */
    fun follows(current: BoardPosition, incoming: BoardPosition): Boolean =
        current.game == incoming.game && incoming.revision >= current.revision &&
            incoming.moves.size >= current.moves.size &&
            (current.winner == null || incoming.revision == current.revision && incoming.resigned == current.resigned) &&
            incoming.moves.subList(0, current.moves.size) == current.moves
}
