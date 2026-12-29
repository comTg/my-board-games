package org.boardgames.prototype

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class JungleReplayTest {
    private val id = "a".repeat(32)
    private val game = BoardGame.JUNGLE
    // A real game from the standard setup, including both mice entering water,
    // the red lion jumping G5–D5 to take the blue wolf, and D2–D1 taking the den.
    private val finish = (
        "G7-F7 E3-D3 F7-F6 D3-D4 G9-G8 D4-D5 G8-G7 A1-A2 G7-G6 A2-A1 " +
            "G6-G5 A3-B3 G5-D5 B3-B4 D5-D4 B4-C4 D4-D3 C4-C5 D3-D2 C5-B5 D2-D1"
        ).split(' ').map(::jungleMove)

    private fun packet(kind: String = "snapshot") = JSONObject().put("id", id).put("kind", kind).put("game", game.wireId)
    private fun restore(moves: List<Int>, resigned: Int? = null) = requireNotNull(BoardPosition.restore(game, moves, resigned))
    private fun wire(moves: List<Int>) = packet().put("moves", JSONArray(moves)).put("resigned", 0)

    @Test fun standardGameReplaysEveryConfirmedPrefixAndFinishesWithoutTrustingClaimedWinner() {
        var host = BoardPosition.initial(game)
        for ((index, move) in finish.withIndex()) {
            assertNull(host.winner)
            val next = requireNotNull(host.play(host.turn, move))
            val packet = BoardSnapshot.write(packet(), next, guest = 2).put("winner", 2)
            val guest = requireNotNull(BoardSnapshot.read(JSONObject(packet.toString()), id, game))
            assertTrue(BoardSnapshot.follows(host, guest))
            assertEquals(finish.take(index + 1), guest.moves)
            assertEquals(next.board, guest.board)
            assertEquals(next.turn, guest.turn)
            assertEquals(next.winner, guest.winner)
            assertEquals(next.legalMoves, guest.legalMoves)
            assertEquals(next.jungle, guest.jungle)
            assertEquals(2, BoardSnapshot.readGuest(packet))
            host = next
        }
        assertEquals(1, host.winner)
        assertEquals("占领兽穴", host.jungle?.reason)
        assertEquals(7, host.board[jungleCell("D1")])
        assertEquals(1, host.board[jungleCell("F6")])
        assertEquals(-1, host.board[jungleCell("B5")])
        assertFalse(-4 in host.board)
        assertTrue(host.legalMoves.isEmpty())
    }

    @Test fun refusesWrongMatchWrongTurnMalformedJumpAndPlayAfterSettlement() {
        val valid = wire(finish)
        assertNull(BoardSnapshot.read(valid, "different", game))
        assertNull(BoardSnapshot.read(valid, id, BoardGame.GOMOKU))
        assertNull(BoardSnapshot.read(JSONObject(valid.toString()).apply { remove("game") }, id, game))
        for (bad in listOf(listOf(-1), listOf(JungleRules.CELLS * JungleRules.CELLS), listOf(finish[1]),
            finish.take(10) + jungleMove("G6-D6"), finish + jungleMove("G1-G2"), List(257) { finish[0] })) {
            assertNull(bad.toString(), BoardSnapshot.read(wire(bad), id, game))
        }
        assertNull(BoardSnapshot.read(packet().put("moves", JSONArray(listOf(finish.first().toString()))).put("resigned", 0), id, game))
        assertNull(BoardPosition.restore(game, finish, 2))
    }

    @Test fun reconnectCannotRollBackRewriteOrResumeResignedHistory() {
        val early = restore(finish.take(4))
        val longer = restore(finish.take(7))
        assertTrue(BoardSnapshot.follows(early, early))
        assertTrue(BoardSnapshot.follows(early, longer))
        assertFalse(BoardSnapshot.follows(longer, early))
        val fork = restore(finish.take(3) + jungleMove("D3-D2"))
        assertFalse(BoardSnapshot.follows(early, fork))
        val resigned = restore(early.moves, 1)
        val replayed = requireNotNull(BoardSnapshot.read(BoardSnapshot.write(packet(), resigned), id, game))
        assertEquals(2, replayed.winner)
        assertEquals(1, replayed.resigned)
        assertTrue(replayed.legalMoves.isEmpty())
        assertFalse(BoardSnapshot.follows(replayed, longer))
    }

    @Test fun flipIsAnInvolutionAndBoardAiDelegatesToTheJungleRules() {
        for (cell in 0 until JungleRules.CELLS) {
            assertEquals(cell, JungleRules.viewCell(cell, false))
            assertEquals(cell, JungleRules.viewCell(JungleRules.viewCell(cell, true), true))
        }
        assertEquals(jungleCell("G9"), JungleRules.viewCell(jungleCell("A1"), true))
        val position = restore(finish.dropLast(1))
        for (difficulty in AiDifficulty.entries) {
            assertTrue(BoardAi.chooseMove(position, difficulty, Random(42)) in position.legalMoves)
            assertNull(BoardAi.chooseMove(restore(finish), difficulty))
        }
    }
}
