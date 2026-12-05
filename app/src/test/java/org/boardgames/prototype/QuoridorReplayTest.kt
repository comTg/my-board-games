package org.boardgames.prototype

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class QuoridorReplayTest {
    private val game = BoardGame.QUORIDOR
    private val id = "a".repeat(32)
    private val mixed = listOf(81, 146, 67, 13) // A1 horizontal, B1 vertical, E8, E2.
    private val finish = listOf(67, 13, 58, 22, 49, 31, 40, 49, 31, 58, 22, 67, 13, 76)

    private fun packet(kind: String = "snapshot") = JSONObject().put("id", id).put("kind", kind).put("game", game.wireId)

    private fun replay(moves: List<Int>, resigned: Int? = null): BoardPosition =
        requireNotNull(BoardPosition.restore(game, moves, resigned))

    @Test fun restoresBothWallOrientationsPawnLocationsAndRemainingWalls() {
        val host = replay(mixed)
        val guest = requireNotNull(BoardSnapshot.read(JSONObject(BoardSnapshot.write(packet(), host).toString()), id, game))
        assertEquals(host.moves, guest.moves)
        assertEquals(host.board, guest.board)
        assertEquals(host.turn, guest.turn)
        assertEquals(host.legalMoves, guest.legalMoves)
        assertEquals(listOf(81, 146), guest.quoridor?.walls)
        assertEquals(listOf(9, 9), guest.quoridor?.stock)
        assertEquals(1, guest.board[67])
        assertEquals(2, guest.board[13])
        assertEquals(4, guest.quoridorLastFrom)
        assertNull(guest.winner)
    }

    @Test fun replayReconstructsGoalResultAndResignationWithoutTrustingResultFields() {
        val terminal = replay(finish)
        val playedOut = requireNotNull(BoardSnapshot.read(BoardSnapshot.write(packet(), terminal).put("winner", 1), id, game))
        assertEquals(2, playedOut.winner)
        assertEquals(QuoridorEnd.GOAL, playedOut.quoridor?.end)
        val quit = requireNotNull(BoardSnapshot.read(BoardSnapshot.write(packet(), replay(mixed, 2)), id, game))
        assertEquals(1, quit.winner)
        assertEquals(2, quit.resigned)
        assertTrue(quit.legalMoves.isEmpty())
        assertEquals(mixed.size + 1, quit.revision)
        assertNull(BoardPosition.restore(game, finish + 4, null))
        assertNull(BoardPosition.restore(game, finish, 2))
    }

    @Test fun rejectsMalformedWrongGameOverlappingOrCrossingWallHistory() {
        val valid = BoardSnapshot.write(packet(), replay(mixed))
        assertNull(BoardSnapshot.read(valid, "other", game))
        assertNull(BoardSnapshot.read(valid, id, BoardGame.GOMOKU))
        assertNull(BoardSnapshot.read(JSONObject(valid.toString()).apply { remove("game") }, id, game))
        for (moves in listOf(listOf(81, 82), listOf(81, 145), listOf(210), listOf(13), List(257) { 67 })) {
            assertNull(moves.toString(), BoardSnapshot.read(packet().put("moves", JSONArray(moves)).put("resigned", 0), id, game))
        }
        assertNull(BoardSnapshot.read(packet().put("moves", JSONArray(listOf("67"))).put("resigned", 0), id, game))
    }

    @Test fun reconnectMayExtendButNotOverwriteConfirmedHistory() {
        val known = replay(mixed.take(2))
        assertTrue(BoardSnapshot.follows(known, replay(mixed)))
        assertTrue(BoardSnapshot.follows(known, replay(mixed.take(2))))
        assertFalse(BoardSnapshot.follows(known, replay(mixed.take(1))))
        assertFalse(BoardSnapshot.follows(known, replay(listOf(82, 147))))
        assertFalse(BoardSnapshot.follows(known, replay(listOf(82, 147, 67, 13))))
        assertFalse(BoardSnapshot.follows(replay(mixed.take(2), 2), replay(mixed)))
    }

    @Test fun normalBoardAiDispatchesLegalActionsAtEveryDifficulty() {
        val position = replay(mixed.take(3))
        for (difficulty in AiDifficulty.entries) {
            val move = BoardAi.chooseMove(position, difficulty, Random(42))
            assertTrue(difficulty.title, move in position.legalMoves)
            assertNotNull(position.play(position.turn, requireNotNull(move)))
            assertNull(BoardAi.chooseMove(replay(mixed, 1), difficulty))
        }
    }
}
