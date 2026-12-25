package org.boardgames.prototype

import java.util.concurrent.CancellationException
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReversiAiTest {
    private val game = BoardGame.REVERSI

    @Test fun hardFindsTheOnlyWinningMoveWithNineEmptySquares() {
        val position = restore(listOf(
            37, 45, 53, 29, 19, 34, 41, 61, 43, 18, 20, 21, 44, 51, 10, 33, 32, 26, 17, 12,
            13, 5, 6, 2, 9, 11, 30, 16, 0, 22, 52, 42, 15, 60, 46, 31, 3, 24, 40, 7,
            59, 4, 14, 48, 62, 50, 8, 58, 23, 25, 56,
        ))
        val outcomes = outcomes(position)
        assertEquals(9, position.board.count { it == 0 })
        assertEquals(mapOf(1 to 1, 47 to -1, 54 to -1, 55 to -1, 63 to -1), outcomes)
        val normal = checkNotNull(ReversiAi.chooseMove(position, hard = false) {})
        val hard = checkNotNull(ReversiAi.chooseMove(position, hard = true) {})
        assertEquals(-1, outcomes.getValue(normal))
        assertEquals(1, outcomes.getValue(hard))
    }

    @Test fun hardCanSaveADrawRatherThanLoseWithNineEmptySquares() {
        val position = restore(listOf(
            37, 43, 50, 29, 34, 46, 18, 42, 30, 44, 49, 41, 48, 23, 38, 58, 51, 56, 31, 52,
            53, 26, 25, 22, 13, 45, 55, 47, 33, 63, 39, 16, 32, 15, 14, 60, 59, 61, 20, 57,
            54, 17, 62, 21, 40, 19, 7, 24, 11, 12, 3,
        ))
        val outcomes = outcomes(position)
        assertEquals(mapOf(2 to 0, 4 to -1, 5 to -1, 6 to -1), outcomes)
        assertEquals(0, outcomes.getValue(checkNotNull(ReversiAi.chooseMove(position, hard = true) {})))
    }

    @Test fun hardWinsFromARepeatedTurnAndStopsAtGameOver() {
        val position = restore(listOf(
            37, 29, 18, 46, 21, 34, 43, 13, 33, 26, 22, 40, 45, 10, 20, 30, 17, 54, 19, 31,
            1, 50, 52, 11, 57, 44, 32, 12, 53, 51, 25, 9, 61, 59, 4, 49, 15, 41, 39, 24,
            55, 3, 16, 47, 60, 5, 48, 62, 63, 14, 38, 42, 8, 56, 23, 0, 58,
        ))
        val outcomes = outcomes(position)
        assertEquals(mapOf(2 to 1, 6 to 1, 7 to -1), outcomes)
        val move = checkNotNull(ReversiAi.chooseMove(position, hard = true) {})
        assertEquals(1, outcomes.getValue(move))
        var after = checkNotNull(position.play(position.turn, move))
        assertEquals(position.turn, after.turn)
        assertEquals(3 - position.turn, after.passed)
        while (after.winner == null) {
            val next = checkNotNull(ReversiAi.chooseMove(after, hard = true) {})
            after = checkNotNull(after.play(after.turn, next))
        }
        assertEquals(position.turn, after.winner)
        assertNull(ReversiAi.chooseMove(after, hard = true) {})
    }

    @Test fun hardSearchChecksForCancellationAfterStarting() {
        var checks = 0
        assertThrows(CancellationException::class.java) {
            ReversiAi.chooseMove(BoardPosition.initial(game), hard = true) {
                if (++checks == 10) throw CancellationException()
            }
        }
    }

    @Test fun bitboardRulesMatchCoordinateScansInSeededCompleteGames() {
        for (seed in 0..7) {
            val random = Random(seed)
            var position = BoardPosition.initial(game)
            while (position.winner == null) {
                val side = position.turn
                val replies = referenceMoves(position.board, side)
                assertEquals("seed $seed, ply ${position.revision}", replies.keys, position.legalMoves)
                val move = replies.keys.random(random)
                val next = checkNotNull(position.play(side, move))
                val expected = replies.getValue(move)
                assertEquals(expected, next.board)
                val other = 3 - side
                when {
                    referenceMoves(expected, other).isNotEmpty() -> {
                        assertEquals(other, next.turn)
                        assertNull(next.passed)
                        assertNull(next.winner)
                    }
                    referenceMoves(expected, side).isNotEmpty() -> {
                        assertEquals(side, next.turn)
                        assertEquals(other, next.passed)
                        assertNull(next.winner)
                    }
                    else -> {
                        val diff = expected.count { it == side } - expected.count { it == other }
                        assertEquals(if (diff > 0) side else if (diff < 0) other else 0, next.winner)
                        assertTrue(next.legalMoves.isEmpty())
                    }
                }
                position = next
            }
            assertEquals(position, restore(position.moves))
        }
    }

    private fun restore(moves: List<Int>): BoardPosition = checkNotNull(BoardPosition.restore(game, moves, null))

    // Full-width win/draw/loss minimax: no heuristic, move ordering, pruning, or node budget.
    private fun outcomes(position: BoardPosition): Map<Int, Int> {
        val rootSide = position.turn
        fun solve(node: BoardPosition): Int {
            node.winner?.let { return if (it == rootSide) 1 else if (it == 0) 0 else -1 }
            val values = node.legalMoves.map { solve(checkNotNull(node.play(node.turn, it))) }
            return if (node.turn == rootSide) values.max() else values.min()
        }
        return position.legalMoves.associateWith { solve(checkNotNull(position.play(rootSide, it))) }
    }

    private fun referenceMoves(board: List<Int>, side: Int): Map<Int, List<Int>> = buildMap {
        for (cell in board.indices) {
            if (board[cell] != 0) continue
            val flips = mutableListOf<Int>()
            for (dy in -1..1) for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                var x = cell % 8 + dx
                var y = cell / 8 + dy
                val ray = mutableListOf<Int>()
                while (x in 0..7 && y in 0..7 && board[y * 8 + x] == 3 - side) {
                    ray += y * 8 + x
                    x += dx
                    y += dy
                }
                if (x in 0..7 && y in 0..7 && board[y * 8 + x] == side) flips += ray
            }
            if (flips.isNotEmpty()) put(cell, board.toMutableList().apply {
                this[cell] = side
                for (flipped in flips) this[flipped] = side
            })
        }
    }
}
