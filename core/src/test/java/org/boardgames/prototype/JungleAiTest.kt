package org.boardgames.prototype

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException
import kotlin.random.Random

class JungleAiTest {
    @Test fun allDifficultiesReturnLegalMovesInOpeningTacticsAndSeededPlayouts() {
        val random = Random(42)
        var position = JunglePosition.initial()
        val samples = mutableListOf(position,
            jungleExercise("F6" to 1, "G6" to 7, "D6" to -6, "F5" to -1),
            jungleExercise("C1" to 8, "B1" to -2, "G1" to -3),
            jungleExercise("D2" to 2, "G1" to -6))
        repeat(30) { step ->
            if (position.winner != null) position = JunglePosition.initial()
            if (step % 6 == 5) samples.add(position)
            position = requireNotNull(position.play(position.legalMoves.random(random)))
        }
        for (sample in samples) for (difficulty in AiDifficulty.entries) {
            val move = requireNotNull(JungleAi.choose(sample, difficulty, random) {})
            assertTrue(difficulty.name, move in sample.legalMoves)
            assertNotNull(sample.play(move))
        }
        val end = requireNotNull(jungleExercise("D2" to 2, "G1" to -6).play(jungleMove("D2-D1")))
        for (difficulty in AiDifficulty.entries) assertNull(JungleAi.choose(end, difficulty, random) {})
    }

    @Test fun normalTakesImmediateWinAndStopsOpponentEnteringOnNextMove() {
        val easy = jungleExercise("D2" to 2, "G1" to -6)
        val den = jungleMove("D2-D1")
        assertEquals(den, JungleAi.choose(easy, AiDifficulty.NORMAL, Random(0)) {})
        assertTrue((0..15).map { JungleAi.choose(easy, AiDifficulty.EASY, Random(it)) {} }.toSet().size > 1)
        val threatened = jungleExercise("D8" to -2, "C8" to 3, "G7" to 1, "G1" to -6)
        assertTrue(JungleRules.hasDenMove(threatened.board, 2))
        assertEquals(jungleMove("C8-D8"), JungleAi.choose(threatened, AiDifficulty.NORMAL, Random(0)) {})
    }

    @Test fun hardFindsForcedTwoMoveDenWinInsteadOfNormalsMaterialGain() {
        val position = jungleExercise("D3" to 2, "G7" to 8, "G6" to -2, "A1" to -6)
        val normal = JungleAi.choose(position, AiDifficulty.NORMAL, Random(0)) {}
        val hard = JungleAi.choose(position, AiDifficulty.HARD, Random(0)) {}
        assertEquals(jungleMove("G7-G6"), normal)
        assertEquals(jungleMove("D3-D2"), hard)
        val threatened = requireNotNull(position.play(requireNotNull(hard)))
        assertTrue(threatened.legalMoves.isNotEmpty())
        for (reply in threatened.legalMoves) {
            val after = requireNotNull(threatened.play(reply))
            assertEquals(1, after.play(jungleMove("D2-D1"))?.winner)
        }
    }

    @Test fun hardHasFiniteNodeBudgetAndPropagatesCancellationDuringSearch() {
        val position = JunglePosition.initial()
        var checks = 0
        val move = JungleAi.choose(position, AiDifficulty.HARD, Random(0)) { checks++ }
        assertTrue(move in position.legalMoves)
        assertTrue(checks in (position.legalMoves.size + 2)..(position.legalMoves.size + 6002))
        checks = 0
        assertThrows(CancellationException::class.java) {
            JungleAi.choose(position, AiDifficulty.HARD, Random(0)) {
                if (++checks == position.legalMoves.size + 2) throw CancellationException()
            }
        }
    }
}
