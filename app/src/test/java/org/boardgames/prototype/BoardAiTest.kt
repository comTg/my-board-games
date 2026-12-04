package org.boardgames.prototype

import java.util.concurrent.CancellationException
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardAiTest {
    @Test fun everyGameHasLegalAiRepliesInAllDifficultiesAndStopsAtGameOver() {
        for (game in BoardGame.entries) {
            val start = BoardPosition.initial(game)
            val afterPlayer = start.play(start.turn, start.legalMoves.first())!!
            for (difficulty in AiDifficulty.entries) {
                val move = BoardAi.chooseMove(afterPlayer, difficulty, Random(42))
                assertTrue("$game / $difficulty: $move", move in afterPlayer.legalMoves)
                assertNotNull(afterPlayer.play(afterPlayer.turn, move!!))
                assertNull(BoardAi.chooseMove(afterPlayer.resign(1)!!, difficulty))
            }
        }
    }

    @Test fun normalAndHardGomokuTakeAWinOrBlockAForcedLoss() {
        val win = BoardPosition.restore(BoardGame.GOMOKU, listOf(105, 0, 106, 2, 107, 30, 108, 32), null)!!
        val block = BoardPosition.restore(BoardGame.GOMOKU, win.moves.dropLast(1), null)!!
        for (difficulty in listOf(AiDifficulty.NORMAL, AiDifficulty.HARD)) {
            assertEquals(109, BoardAi.chooseMove(win, difficulty))
            assertEquals(109, BoardAi.chooseMove(block, difficulty))
        }
    }

    @Test fun hardGomokuFindsAnOpenFourThatForcesAWin() {
        val position = BoardPosition.restore(BoardGame.GOMOKU, listOf(111, 0, 112, 17, 113, 34), null)!!
        val move = BoardAi.chooseMove(position, AiDifficulty.HARD)
        assertTrue(move in setOf(110, 114))
    }

    @Test fun hardReversiHandlesTheSameSideMovingAgainAfterAPass() {
        val beforePass = BoardPosition.restore(BoardGame.REVERSI, listOf(
            37, 29, 18, 46, 21, 34, 43, 13, 33, 26, 22, 40, 45, 10, 20, 30, 17, 54, 19, 31,
            1, 50, 52, 11, 57, 44, 32, 12, 53, 51, 25, 9, 61, 59, 4, 49, 15, 41, 39, 24,
            55, 3, 16, 47, 60, 5, 48, 62, 63, 14, 38, 42, 8, 56, 23, 0, 58,
        ), null)!!
        val afterPass = beforePass.play(beforePass.turn, 6)!!
        assertEquals(1, afterPass.passed)
        assertEquals(beforePass.turn, afterPass.turn)
        val move = BoardAi.chooseMove(afterPass, AiDifficulty.HARD)!!
        assertEquals(2, move)
        assertEquals(2, afterPass.play(afterPass.turn, move)?.winner)
    }

    @Test fun hardTicTacToeNeverLosesAgainstAnyOpponentMoveSequence() {
        fun visit(position: BoardPosition, ai: Int) {
            val winner = position.winner
            if (winner != null) {
                assertTrue("Lost as $ai following ${position.moves}", winner == ai || winner == 0)
                return
            }
            val moves = if (position.turn == ai) listOf(BoardAi.chooseMove(position, AiDifficulty.HARD)!!)
                else position.legalMoves
            for (move in moves) visit(position.play(position.turn, move)!!, ai)
        }
        for (ai in 1..2) visit(BoardPosition.initial(BoardGame.TIC_TAC_TOE), ai)
    }

    @Test fun deepSearchCanBeCancelledAfterItStarts() {
        var checks = 0
        assertThrows(CancellationException::class.java) {
            BoardAi.chooseMove(BoardPosition.initial(BoardGame.TIC_TAC_TOE), AiDifficulty.HARD) {
                if (++checks == 10) throw CancellationException()
            }
        }
    }
}
