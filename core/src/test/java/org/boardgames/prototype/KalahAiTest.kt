package org.boardgames.prototype

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException
import kotlin.random.Random

class KalahAiTest {
    private fun choose(position: KalahPosition, difficulty: AiDifficulty): Int? =
        KalahAi.choose(position, difficulty, Random(42)) { }

    @Test fun everyDifficultyPlaysLegalPitsFromOpeningThroughNaturalClear() {
        for (difficulty in AiDifficulty.entries) {
            var position = KalahPosition.initial()
            val random = Random(42)
            while (position.winner == null) {
                val before = position
                val move = KalahAi.choose(before, difficulty, random) { }
                assertTrue("$difficulty at ${before.moveCount}: $move", move in before.legalMoves)
                position = requireNotNull(before.play(requireNotNull(move)))
                assertEquals(48, position.board.sum())
            }
            assertFalse(difficulty.title, position.endedByMoveLimit)
            assertNull(choose(position, difficulty))
        }
    }

    @Test fun easySamplesWhileNormalTakesCaptureAndHardFindsWinningExtraTurn() {
        val position = KalahPosition.fromBoard(listOf(1, 0, 1, 1, 2, 0, 18, 1, 0, 0, 0, 2, 0, 22), 1)
        val easy = (0..31).map { KalahAi.choose(position, AiDifficulty.EASY, Random(it)) { } }.toSet()
        assertEquals(position.legalMoves, easy)
        assertEquals(0, choose(position, AiDifficulty.NORMAL))
        val capture = requireNotNull(position.play(0))
        assertEquals(3, capture.lastCaptured)
        assertEquals(setOf(7), capture.legalMoves)
        assertEquals(2, requireNotNull(capture.play(7)).winner)

        assertEquals(4, choose(position, AiDifficulty.HARD))
        val extra = requireNotNull(position.play(4))
        assertEquals(1, extra.turn)
        assertEquals(6, extra.lastLanding)
        assertEquals(1, optimalWinner(extra))
    }

    private fun optimalWinner(position: KalahPosition): Int {
        position.winner?.let { return it }
        val outcomes = position.legalMoves.map { optimalWinner(requireNotNull(position.play(it))) }
        return if (position.turn in outcomes) position.turn else if (0 in outcomes) 0 else 3 - position.turn
    }

    @Test fun hardSearchChecksCancellationInsideAndStaysWithinItsBudget() {
        val position = KalahPosition.initial()
        val cancelled = CancellationException("test")
        var checks = 0
        try {
            KalahAi.choose(position, AiDifficulty.HARD, Random(42)) {
                if (++checks == 50) throw cancelled
            }
            fail("Expected search cancellation")
        } catch (e: CancellationException) {
            assertSame(cancelled, e)
        }
        checks = 0
        val move = KalahAi.choose(position, AiDifficulty.HARD, Random(42)) { checks++ }
        assertTrue(move in position.legalMoves)
        assertTrue("cancellation checks: $checks", checks in 50..24_008)
    }
}
