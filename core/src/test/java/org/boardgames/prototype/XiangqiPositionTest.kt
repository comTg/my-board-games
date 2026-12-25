package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XiangqiPositionTest {
    private val game = BoardGame.XIANGQI

    @Test fun roundTripsEncodedMovesIncludingCapturesAndMate() {
        // Red's last cannon captures black's cannon and delivers mate along the e-file.
        val moves = listOf(5827, 1756, 6061, 654, 6367, 4189, 6079)
        var host = BoardPosition.initial(game)
        for (move in moves) {
            host = host.play(host.turn, move)!!
            val guest = BoardPosition.restore(game, host.moves, null)!!
            assertEquals(host, guest)
            assertEquals(host.legalMoves, guest.legalMoves)
        }
        assertEquals(7, host.revision)
        assertEquals(1, host.winner)
        assertEquals(XiangqiEnd.CHECKMATE, host.xiangqiEnd)
        assertTrue(host.inCheck)
        assertEquals(XiangqiRules.CANNON, host.board[49])
        assertTrue(host.legalMoves.isEmpty())
        assertNull(BoardPosition.restore(game, moves + 0, null))
        assertNull(BoardPosition.restore(game, moves, 2))
        assertNull(BoardPosition.restore(game, listOf(moves[1]), null))
        assertNull(BoardPosition.restore(game, listOf(8_100), null))
    }

    @Test fun thirdOccurrenceOfAQuietPositionDrawsForBothPeers() {
        val encode = XiangqiRules::encode
        val cycle = listOf(encode(82, 65), encode(1, 20), encode(65, 82), encode(20, 1))
        val once = BoardPosition.restore(game, cycle, null)!!
        assertNull(once.winner)
        assertEquals(BoardPosition.initial(game).board, once.board)
        assertFalse(once.inCheck)
        val end = BoardPosition.restore(game, cycle + cycle, null)!!
        assertEquals(0, end.winner)
        assertEquals(XiangqiEnd.REPETITION, end.xiangqiEnd)
        assertEquals(8, end.revision)
        assertNull(BoardPosition.restore(game, end.moves + cycle.first(), null))
    }

    @Test fun unilateralPerpetualCheckLosesOnReplay() {
        val opening = listOf(7443, 198, 5752, 1733, 7537, 3194, 7445, 2120, 5815, 4549, 5926, 562,
            7353, 746, 6334, 102, 7989, 2266, 3067, 373, 8090, 3012, 4987, 2357, 6077, 4460, 6298,
            4552, 633, 2, 7278, 4759, 3366, 1184, 5736, 463, 6007, 200, 6098, 1193, 5269, 1465)
        val cycle = listOf(3281, 2083, 3726, 1193)
        var position = BoardPosition.restore(game, opening, null)!!
        for ((ply, move) in (cycle + cycle).withIndex()) {
            assertNull(position.winner)
            position = position.play(position.turn, move)!!
            assertEquals(ply % 2 == 0, position.inCheck)
        }
        assertEquals(2, position.winner)
        assertEquals(XiangqiEnd.PERPETUAL_CHECK, position.xiangqiEnd)
        assertEquals(position, BoardPosition.restore(game, opening + cycle + cycle, null))
    }
}
