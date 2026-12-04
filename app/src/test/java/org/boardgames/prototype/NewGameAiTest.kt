package org.boardgames.prototype

import java.util.concurrent.CancellationException
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NewGameAiTest {
    @Test fun eachNewGamePlaysLegalRepliesAtAllDifficulties() {
        for (game in listOf(BoardGame.CONNECT_FOUR, BoardGame.XIANGQI)) {
            for (difficulty in AiDifficulty.entries) {
                var position = BoardPosition.initial(game)
                val random = Random(7)
                repeat(4) {
                    val move = BoardAi.chooseMove(position, difficulty, random)
                    assertTrue("$game / $difficulty chose $move", move in position.legalMoves)
                    position = checkNotNull(position.play(position.turn, checkNotNull(move)))
                    assertEquals(position, BoardPosition.restore(game, position.moves, null))
                }
            }
        }
    }

    @Test fun normalAndHardConnectFourTakeWinsAndBlockImmediateLosses() {
        val winningMoves = listOf(35, 41, 36, 34, 37, 27)
        val win = restore(BoardGame.CONNECT_FOUR, winningMoves)
        val block = restore(BoardGame.CONNECT_FOUR, winningMoves.dropLast(1))
        for (difficulty in listOf(AiDifficulty.NORMAL, AiDifficulty.HARD)) {
            assertEquals(38, BoardAi.chooseMove(win, difficulty))
            assertEquals(win.turn, win.play(win.turn, 38)?.winner)
            assertEquals(38, BoardAi.chooseMove(block, difficulty))
        }
    }

    @Test fun hardConnectFourFindsAForcedWinBeyondNormalDepth() {
        val position = restore(BoardGame.CONNECT_FOUR, listOf(37, 38, 41, 40, 33, 39, 36, 31, 24, 26, 30, 34))
        val normal = afterAi(position, AiDifficulty.NORMAL)
        val hard = afterAi(position, AiDifficulty.HARD)
        assertFalse(forcesWin(normal, position.turn, 4))
        assertTrue(forcesWin(hard, position.turn, 4))
    }

    @Test fun normalAndHardXiangqiFindImmediateCheckmate() {
        // Red can mate with a quiet chariot move, so capture ordering alone is not enough.
        val position = restore(BoardGame.XIANGQI, listOf(7353, 1792, 5806, 2338, 8098, 7464, 7734, 373, 4189, 1184))
        for (difficulty in listOf(AiDifficulty.NORMAL, AiDifficulty.HARD)) {
            val mate = afterAi(position, difficulty)
            assertEquals(position.turn, mate.winner)
            assertEquals(XiangqiEnd.CHECKMATE, mate.xiangqiEnd)
        }
    }

    @Test fun hardXiangqiFindsMateBeyondNormalDepth() {
        val position = restore(BoardGame.XIANGQI, listOf(
            6307, 2274, 5761, 2220, 93, 363, 7362, 1783, 635, 5456, 458, 566,
            755, 5102, 6553, 5634, 3181, 2648, 6645, 274, 8036, 4905, 2362, 365,
        ))
        val normal = afterAi(position, AiDifficulty.NORMAL)
        val hard = afterAi(position, AiDifficulty.HARD)
        val checkmate: (BoardPosition) -> Boolean = { it.xiangqiEnd == XiangqiEnd.CHECKMATE }
        assertFalse(forcesWin(normal, position.turn, 2, checkmate))
        assertTrue(forcesWin(hard, position.turn, 2, checkmate))
    }

    @Test fun newGameSearchesPropagateCancellationAfterStarting() {
        for (game in listOf(BoardGame.CONNECT_FOUR, BoardGame.XIANGQI)) {
            var checks = 0
            assertThrows(CancellationException::class.java) {
                BoardAi.chooseMove(BoardPosition.initial(game), AiDifficulty.HARD) {
                    if (++checks == 10) throw CancellationException()
                }
            }
        }
    }

    private fun restore(game: BoardGame, moves: List<Int>): BoardPosition = checkNotNull(BoardPosition.restore(game, moves, null))

    private fun afterAi(position: BoardPosition, difficulty: AiDifficulty): BoardPosition {
        val move = BoardAi.chooseMove(position, difficulty)
        assertNotNull(move)
        return checkNotNull(position.play(position.turn, checkNotNull(move)))
    }

    private fun forcesWin(
        position: BoardPosition,
        side: Int,
        remaining: Int,
        eligible: (BoardPosition) -> Boolean = { true },
    ): Boolean {
        position.winner?.let { return it == side && eligible(position) }
        if (remaining == 0 || position.legalMoves.isEmpty()) return false
        val continuations = position.legalMoves.asSequence().map { checkNotNull(position.play(position.turn, it)) }
        return if (position.turn == side) continuations.any { forcesWin(it, side, remaining - 1, eligible) }
        else continuations.all { forcesWin(it, side, remaining - 1, eligible) }
    }
}
