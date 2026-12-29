package org.boardgames.prototype

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BoxesReplayTest {
    private val game = BoardGame.BOXES
    private val id = "b".repeat(32)
    private val opening = listOf(1, 5, 21, 2, 6, 23, 22)

    private fun packet() = JSONObject().put("kind", "snapshot").put("id", id).put("game", game.wireId)

    private fun roundTrip(host: BoardPosition): BoardPosition {
        val wire = BoardSnapshot.write(packet(), host).put("winner", 1).put("turn", 2)
        return requireNotNull(BoardSnapshot.read(JSONObject(wire.toString()), id, game))
    }

    @Test fun reconnectAfterDoubleCaptureKeepsTheSamePlayerOnTurn() {
        val host = requireNotNull(BoardPosition.restore(game, opening, null))
        val guest = roundTrip(host)
        assertEquals(opening, guest.moves)
        assertEquals(1, guest.turn) // Seven moves, but red just captured and goes again.
        assertEquals(1, guest.board[22])
        assertEquals(setOf(1, 2), guest.boxes!!.cells.indices.filter { guest.boxes!!.cells[it] == 1 }.toSet())
        assertEquals(host.boxes, guest.boxes)
        assertEquals(host.legalMoves, guest.legalMoves)
        assertNull(guest.play(2, 0))
        assertEquals(2, guest.play(1, 0)?.turn)
        assertNull(guest.winner)
    }

    @Test fun replayEveryRevisionOfACompleteGameIncludingLongStreakAndFinalDraw() {
        val moves = listOf(36, 21, 5, 20, 2, 10, 12, 19, 31, 1, 22, 15, 38, 39, 37, 16, 3, 18, 4, 32,
            28, 23, 29, 0, 35, 24, 27, 25, 7, 14, 26, 30, 9, 13, 6, 34, 17, 33, 8, 11)
        var host = requireNotNull(BoardPosition.restore(game, emptyList(), null))
        assertEquals(1, host.turn)
        assertEquals((0..39).toSet(), host.legalMoves)
        var prior = roundTrip(host)
        for ((index, edge) in moves.withIndex()) {
            host = requireNotNull(host.play(host.turn, edge))
            val incoming = roundTrip(host)
            assertTrue(BoardSnapshot.follows(prior, incoming))
            assertEquals(index + 1, incoming.revision)
            assertEquals(moves.take(index + 1), incoming.moves)
            assertEquals(host.board, incoming.board)
            assertEquals(host.boxes, incoming.boxes)
            assertEquals(host.turn, incoming.turn)
            assertEquals(host.winner, incoming.winner)
            assertEquals(host.legalMoves, incoming.legalMoves)
            if (index == 37 || index == 38) {
                assertEquals(2, incoming.turn)
                assertNull(incoming.winner)
            }
            prior = incoming
        }
        assertEquals(0, prior.winner)
        assertTrue(prior.legalMoves.isEmpty())
        assertEquals(8, prior.boxes!!.cells.count { it == 1 })
        assertEquals(8, prior.boxes!!.cells.count { it == 2 })
        assertNull(BoardPosition.restore(game, moves, 1))
        assertNull(BoardPosition.restore(game, moves + 0, null))
    }

    @Test fun rejectsInvalidWireHistoryAndConflictingReconnects() {
        for (moves in listOf(listOf(22, 22), listOf(40), listOf(-1), List(41) { 0 }, listOf("22"))) {
            val malformed = packet().put("moves", JSONArray(moves)).put("resigned", 0)
            assertNull(BoardSnapshot.read(malformed, id, game))
        }
        val before = requireNotNull(BoardPosition.restore(game, opening.take(6), null))
        val after = requireNotNull(BoardPosition.restore(game, opening, null))
        val fork = requireNotNull(BoardPosition.restore(game, opening.take(6) + 0, null))
        assertTrue(BoardSnapshot.follows(before, after))
        assertFalse(BoardSnapshot.follows(after, before))
        assertFalse(BoardSnapshot.follows(after, fork))
        val resigned = roundTrip(requireNotNull(after.resign(1)))
        assertEquals(2, resigned.winner)
        assertEquals(1, resigned.resigned)
        assertTrue(resigned.legalMoves.isEmpty())
    }
}
