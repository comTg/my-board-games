package org.boardgames.prototype

import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class BoxesAiTest {
    @Test fun everyDifficultyCanPlayALegalGameFromOpeningToFinish() {
        for (difficulty in AiDifficulty.entries) {
            val random = Random(28)
            var position = BoxesPosition.initial()
            repeat(40) {
                var checks = 0
                val edge = requireNotNull(BoxesAi.choose(position, difficulty, random) { checks++ })
                assertTrue("${difficulty.title}: $edge", edge in position.legalMoves)
                assertTrue("search must be bounded: $checks", checks in 1..9_002)
                position = requireNotNull(position.play(edge))
            }
            assertNotNull(position.winner)
            assertTrue(position.cells.all { it in 1..2 })
            assertNull(BoxesAi.choose(position, difficulty, random) {})
        }
    }

    @Test fun normalAvoidsThirdEdgesAndPrefersDoubleCaptureUnlikeRandomEasy() {
        val before = after(listOf(1, 5, 2, 6))
        val offers = setOf(21, 22, 23)
        assertTrue((0..30).any { choose(before, AiDifficulty.EASY, it) in offers })
        for (seed in 0..30) assertFalse(choose(before, AiDifficulty.NORMAL, seed) in offers)

        val capture = after(listOf(1, 5, 21, 2, 6, 23))
        assertTrue((0..10).any { choose(capture, AiDifficulty.EASY, it) != 22 })
        assertEquals(22, choose(capture, AiDifficulty.NORMAL))
    }

    @Test fun hardMakesTwoBoxHandoutToKeepControlOfLongerChains() {
        val twoPlusFour = setOf(20, 21, 35, 36, 37, 38, 39)
        // Also exercise canonical chain search above the small exact endgame threshold.
        for (empty in listOf(twoPlusFour, twoPlusFour + (25..34))) {
            val position = after((0..39).filterNot { it in empty })
            val takeIt = requireNotNull(position.play(21))
            assertEquals(position.turn, takeIt.turn)
            val handout = requireNotNull(position.play(20))
            assertEquals(position.cells, handout.cells)
            assertEquals(3 - position.turn, handout.turn)
            assertEquals(21, choose(position, AiDifficulty.NORMAL))
            assertEquals(20, choose(position, AiDifficulty.HARD))
            val forcedGift = requireNotNull(handout.play(21))
            assertEquals(2, forcedGift.cells.indices.count { handout.cells[it] != forcedGift.cells[it] })
        }
    }

    @Test fun propagatesCancellationFromInsideHardSearch() {
        var visits = 0
        val cancelled = CancellationException("stop")
        try {
            BoxesAi.choose(BoxesPosition.initial(), AiDifficulty.HARD, Random(42)) {
                if (++visits == 20) throw cancelled
            }
            fail("search did not cancel")
        } catch (actual: CancellationException) {
            assertSame(cancelled, actual)
            assertEquals(20, visits)
        }
    }

    private fun choose(position: BoxesPosition, level: AiDifficulty, seed: Int = 42) =
        BoxesAi.choose(position, level, Random(seed)) {}

    private fun after(moves: List<Int>) = moves.fold(BoxesPosition.initial()) { position, edge ->
        requireNotNull(position.play(edge))
    }
}
