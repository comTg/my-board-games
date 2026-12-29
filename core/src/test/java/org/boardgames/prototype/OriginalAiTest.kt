package org.boardgames.prototype

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class OriginalAiTest {
    private val games = listOf(BoardGame.ICE, BoardGame.DUEL, BoardGame.PASTURE)

    @Test fun everyLevelFinishesOfflineAgainstLegalInputAndReplaysToTheSameResult() {
        for (game in games) for (level in AiDifficulty.entries) {
            val random = Random(609)
            val table = BoardTable(BoardPosition.initial(game), 1, true, solo = true)
            while (table.position.winner == null) {
                val before = table.position
                assertTrue(before.moves.size < game.maxMoves)
                if (table.aiToMove) {
                    val move = BoardAi.chooseMove(before, level, random)!!
                    assertTrue("$game $level AI: $move", table.play(2, move))
                    assertEquals(before.revision + 1, table.position.revision)
                } else {
                    val options = (before.rules as? RoundPosition)?.choices(1) ?: before.legalMoves
                    assertTrue(table.play(1, options.random(random)))
                    if (game.pairedRounds) {
                        assertSame(before, table.position)
                        assertTrue(table.aiToMove)
                        assertFalse(table.play(1, options.first()))
                    }
                }
            }
            val end = table.position
            assertEquals(end, BoardPosition.restore(game, end.moves, null))
            assertNull(BoardAi.chooseMove(end, level))
            assertFalse(table.aiToMove)
        }
    }

    @Test fun iceAvoidsCertainReboundIntoItsOwnHole() {
        val p = BoardPosition.restore(BoardGame.ICE, listOf(RoundPosition.pair(31, 24)), null)!!
        val choices = (p.rules as IcePosition).choices(2)
        val easy = (0..40).map { BoardAi.chooseMove(p, AiDifficulty.EASY, Random(it)) }.toSet()
        assertEquals(choices, easy)
        for (level in listOf(AiDifficulty.NORMAL, AiDifficulty.HARD)) {
            val action = BoardAi.chooseMove(p, level, Random(7))!!
            assertNotEquals(31, action)
            assertTrue(action in choices)
        }
    }

    @Test fun hardIceMovesTowardOpenSpaceRatherThanMaximizingImmediateExits() {
        val path = listOf(RoundPosition.pair(31, 18), RoundPosition.pair(31, 18), RoundPosition.pair(38, 25))
        val p = BoardPosition.restore(BoardGame.ICE, path, null)!!
        assertTrue(BoardAi.chooseMove(p, AiDifficulty.NORMAL, Random(23)) in setOf(25, 26))
        assertEquals(32, BoardAi.chooseMove(p, AiDifficulty.HARD, Random(23)))
    }

    @Test fun hardPastureLeavesASmallerImmediateCounterattack() {
        val moves = listOf(6 to 11, 48 to 41, 11 to 19).map { (a, b) -> PastureRules.encode(a, b) }
        val p = BoardPosition.restore(BoardGame.PASTURE, moves, null)!!
        val flock = p.rules as PasturePosition
        fun worstGain(level: AiDifficulty): Int {
            val move = BoardAi.chooseMove(p, level, Random(23))!!
            val next = flock.play(move)!!
            assertEquals(1, next.turn)
            return flock.gain(move) - next.legalMoves.maxOf(next::gain)
        }
        assertTrue(worstGain(AiDifficulty.HARD) > worstGain(AiDifficulty.NORMAL))
    }

    @Test fun hardDuelUsesRevealedHabitsNotTheCurrentLock() {
        // Both red attacks were blocked. Replacing the second strike with a dodge leaves the
        // same HP and stamina, but makes a heavy attack less attractive next round.
        fun history(red: DuelMove) = BoardPosition.restore(BoardGame.DUEL,
            listOf(RoundPosition.pair(0, 2), RoundPosition.pair(red.ordinal, 2)), null)!!
        val attacks = history(DuelMove.STRIKE)
        val dodges = history(DuelMove.DODGE)
        assertEquals(attacks.rules, dodges.rules)
        fun pick(p: BoardPosition, difficulty: AiDifficulty) = BoardAi.chooseMove(p, difficulty, Random(23))
        assertEquals(pick(attacks, AiDifficulty.NORMAL), pick(dodges, AiDifficulty.NORMAL))
        assertEquals(DuelMove.HEAVY.ordinal, pick(attacks, AiDifficulty.HARD))
        assertEquals(DuelMove.STRIKE.ordinal, pick(dodges, AiDifficulty.HARD))
        val answers = DuelMove.entries.map {
            val table = BoardTable(BoardPosition.initial(BoardGame.DUEL), 1, true, solo = true)
            assertTrue(table.play(1, it.ordinal))
            pick(table.position, AiDifficulty.HARD)
        }
        assertEquals(1, answers.distinct().size)
    }

    @Test fun pastureGreedyBirthVersusJumpToWipeOutTheLastOpponent() {
        val initial = PasturePosition()
        val normal = PastureAi.choose(initial, AiDifficulty.NORMAL, Random(11)) {}!!
        assertFalse(PastureRules.jumps(normal))
        val last = PasturePosition(List(49) { when (it) { 0 -> 1; 3 -> 2; 24 -> -1; else -> 0 } })
        for (level in listOf(AiDifficulty.NORMAL, AiDifficulty.HARD)) {
            val action = PastureAi.choose(last, level, Random(1)) {}!!
            assertEquals(1, last.play(action)!!.winner)
        }
        assertTrue((0..12).any { seed ->
            last.play(PastureAi.choose(last, AiDifficulty.EASY, Random(seed)) {}!!)!!.winner == null
        })
    }
}
