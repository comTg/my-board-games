package org.boardgames.prototype

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class KalahReplayTest {
    private val game = BoardGame.KALAH
    private val id = "a".repeat(32)
    private val finish = listOf(2, 0, 7, 1, 2, 8, 9, 0, 10, 0, 11, 0, 12)

    private fun packet() = JSONObject().put("id", id).put("kind", "snapshot").put("game", game.wireId)
    private fun replay(moves: List<Int>) = requireNotNull(BoardPosition.restore(game, moves, null))
    private fun receive(host: BoardPosition): BoardPosition = requireNotNull(BoardSnapshot.read(
        JSONObject(BoardSnapshot.write(packet(), host).put("winner", 2).put("turn", 2).toString()), id, game))

    @Test fun reconnectDuringExtraTurnRestoresSamePlayerAndLegalPits() {
        val host = replay(finish.take(1))
        val guest = receive(host)
        assertEquals(listOf(2), guest.moves)
        assertEquals(host.board, guest.board)
        assertEquals(host.kalah, guest.kalah)
        assertEquals(1, guest.turn)
        assertEquals(setOf(0, 1, 3, 4, 5), guest.legalMoves)
        assertEquals(6, guest.kalah?.lastLanding)
        assertNull(guest.play(2, 7))
        val continuation = requireNotNull(guest.play(1, 0))
        assertEquals(2, continuation.turn)
        assertTrue(BoardSnapshot.follows(guest, continuation))
        assertFalse(BoardSnapshot.follows(guest, replay(listOf(0))))
    }

    @Test fun everySnapshotFromOpeningToClearReplaysWithExactTurnAndScore() {
        val movers = listOf(1, 1, 2, 1, 1, 2, 2, 1, 2, 1, 2, 1, 2)
        var host = BoardPosition.initial(game)
        for ((i, pit) in finish.withIndex()) {
            val guest = receive(host)
            assertNull(guest.winner)
            assertEquals("ply $i", movers[i], guest.turn)
            assertEquals(host.legalMoves, guest.legalMoves)
            val local = requireNotNull(host.play(host.turn, pit))
            val remote = requireNotNull(guest.play(guest.turn, pit))
            assertEquals(local.board, remote.board)
            assertEquals(local.kalah, remote.kalah)
            assertEquals(48, remote.board.sum())
            host = local
        }
        val settled = receive(host)
        assertEquals(finish, settled.moves)
        assertEquals(1, settled.winner)
        assertEquals(34, settled.board[6])
        assertEquals(14, settled.board[13])
        assertEquals(9, settled.kalah?.lastCaptured)
        assertTrue(settled.legalMoves.isEmpty())
        assertNull(BoardPosition.restore(game, finish + 0, null))
    }

    @Test fun snapshotRejectsWrongSideStoresEmptyPitsAndOversizedHistories() {
        for (moves in listOf(listOf(2, 7), listOf(2, 2), listOf(6), listOf(13), listOf(-1), List(513) { 2 })) {
            assertNull(moves.toString(), BoardSnapshot.read(packet().put("moves", JSONArray(moves)).put("resigned", 0), id, game))
        }
        assertNull(BoardSnapshot.read(packet().put("moves", JSONArray(listOf("2"))).put("resigned", 0), id, game))
    }
}
