package org.boardgames.prototype

import kotlin.random.Random
import org.boardgames.prototype.QuoridorFixtures.replay
import org.boardgames.prototype.QuoridorFixtures.wall
import org.boardgames.prototype.QuoridorFixtures.withoutWallsInStock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class QuoridorAiTest {
    @Test fun allDifficultiesFindLegalActionsInVariedPositionsAndStopAtTerminal() {
        val opening = QuoridorPosition.initial()
        val jump = replay(67, 13, 58, 22, 49, 31, 40)
        val sidestep = replay(67, 13, 58, 22, 49, 31, 40, wall(4, 3), wall(0, 0))
        val spent = withoutWallsInStock()
        val repetition = replay(75, 3, 76, 4, 75, 3, 76, 4)
        val goal = replay(67, 13, 58, 22, 49, 31, 40, 49, 31, 58, 22, 67, 13, 68, 4)
        for (difficulty in AiDifficulty.entries) {
            for (state in listOf(opening, jump, sidestep, spent)) {
                val action = choose(state, difficulty)
                assertTrue("$difficulty chose $action", action in state.legalMoves)
                assertEquals(action, choose(state, difficulty))
            }
            assertNull(choose(repetition, difficulty))
            assertNull(choose(goal, difficulty))
        }
    }

    @Test fun easyVariesBySeedAndSometimesPlacesAWall() {
        val opening = QuoridorPosition.initial()
        val choices = (0..31).map { seed -> QuoridorAi.choose(opening, AiDifficulty.EASY, Random(seed)) {} }
        assertTrue(choices.distinct().size > 1)
        assertTrue(choices.any { it == 67 })
        assertTrue(choices.any { it != null && QuoridorRules.isWall(it) })
        assertTrue(choices.all { it in opening.legalMoves })
    }

    @Test fun normalAndHardUseAWinningJumpInsteadOfTakingAShortestOrdinaryStep() {
        // On E3 against a pawn in E2: the actual one-move win jumps to E1.
        val ready = replay(67, 13, 58, wall(0, 0, true), 49, wall(2, 0, true), 40, wall(4, 0, true),
            31, wall(6, 0, true), 22, wall(0, 7, true))
        assertEquals(listOf(4), ready.pawnMoves(1).filter { QuoridorRules.isGoal(it, 1) })
        assertEquals(4, choose(ready, AiDifficulty.NORMAL))
        assertEquals(4, choose(ready, AiDifficulty.HARD))
    }

    @Test fun normalAndHardFindTheOnlyWallThatPreventsTheOpponentWinningNextTurn() {
        // The second pawn reaches A8, with only A9 as a winning mouth. B8/B9 is blocked
        // laterally by a vertical wall; one horizontal wall can stop the immediate loss.
        val ready = replay(75, 3, 66, 2, 57, 1, 48, 0, 39, 9, 30, 18, 21, 27,
            wall(6, 0, true), 36, wall(4, 6, true), 45, 22, 54, wall(0, 6, true), 63)
        assertTrue(ready.hasGoalMove(2))
        val defense = wall(7, 0)
        val safeMoves = ready.legalMoves.filter { move ->
            val after = requireNotNull(ready.play(move))
            after.winner == ready.turn || !after.hasGoalMove(after.turn)
        }
        assertEquals(listOf(defense), safeMoves)
        for (difficulty in listOf(AiDifficulty.NORMAL, AiDifficulty.HARD)) {
            assertEquals(defense, choose(ready, difficulty))
            val after = requireNotNull(ready.play(defense))
            assertFalse(after.hasGoalMove(2))
        }
    }

    @Test fun hardAvoidsTheCounterWallThatPunishesTheGreedyBestMove() {
        val ready = replay(77, 13, 68, 121, 59, 22, 50, 83, 190, 31, 41, 142)
        val side = ready.turn
        val normal = choose(ready, AiDifficulty.NORMAL)
        val hard = choose(ready, AiDifficulty.HARD)
        assertEquals(wall(3, 3), normal)
        assertEquals(wall(4, 3), hard)

        val greedy = requireNotNull(ready.play(requireNotNull(normal)))
        val counter = requireNotNull(choose(greedy, AiDifficulty.NORMAL))
        assertEquals(wall(3, 5), counter)
        assertEquals(4, greedy.distance(side))
        assertEquals(6, requireNotNull(greedy.play(counter)).distance(side))

        val prepared = requireNotNull(ready.play(requireNotNull(hard)))
        val bestReply = requireNotNull(choose(prepared, AiDifficulty.NORMAL))
        assertEquals(4, requireNotNull(prepared.play(bestReply)).distance(side))
    }

    @Test fun hardChecksCancellationWhileSearching() {
        var visits = 0
        assertThrows(InterruptedException::class.java) {
            QuoridorAi.choose(QuoridorPosition.initial(), AiDifficulty.HARD, Random(31)) {
                if (++visits == 75) throw InterruptedException()
            }
        }
        assertEquals(75, visits)
    }

    private fun choose(position: QuoridorPosition, difficulty: AiDifficulty): Int? =
        QuoridorAi.choose(position, difficulty, Random(31)) {}
}
