package org.boardgames.prototype

import java.util.concurrent.CancellationException
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FootballAiTest {
    @Test fun everyDifficultyOnlyPlaysLegalCommands() {
        for (difficulty in AiDifficulty.entries) {
            val random = Random(7)
            var state = FootballRules.initial(1)
            while (state.winner == null) {
                val first = checkNotNull(FootballAi.choose(state, 1, difficulty, random))
                val second = checkNotNull(FootballAi.choose(state, 2, difficulty, random))
                assertTrue("$difficulty / 1 chose $first", FootballRules.isLegal(state, 1, first))
                assertTrue("$difficulty / 2 chose $second", FootballRules.isLegal(state, 2, second))
                state = checkNotNull(FootballRules.resolve(state, first, second)).next
            }
            assertNotNull(state.winner)
        }
    }

    @Test fun theSameSeedAndPositionGiveTheSameCommand() {
        val state = position(F3, G3, round = 20, score1 = 2)
        for (difficulty in AiDifficulty.entries) {
            val first = FootballAi.choose(state, 2, difficulty, Random(42))
            assertNotNull(first)
            assertEquals(first, FootballAi.choose(state, 2, difficulty, Random(42)))
        }
    }

    @Test fun theAiCannotSeeAPendingDraft() {
        val session = FootballSession("ai", 1, 1)
        val before = FootballAi.choose(session.position, 2, AiDifficulty.HARD, Random(1))
        assertTrue(session.pick(FootballKind.MOVE))
        assertTrue(session.target(E3))
        assertEquals(before, FootballAi.choose(session.position, 2, AiDifficulty.HARD, Random(1)))
    }

    @Test fun aCoolingDefenderNeverTacklesAndAHolderOutsideTheZoneNeverShoots() {
        for (difficulty in AiDifficulty.entries) {
            val cooling = checkNotNull(FootballAi.choose(position(F3, F4, cd2 = true), 2, difficulty, Random(1)))
            assertNotEquals(FootballKind.TACKLE, cooling.kind)
            assertTrue(FootballRules.isLegal(position(F3, F4, cd2 = true), 2, cooling))

            val outside = checkNotNull(FootballAi.choose(position(E3, F4), 1, difficulty, Random(1)))
            assertNotEquals(FootballKind.SHOOT, outside.kind)
        }
        val over = checkNotNull(FootballRules.resign(position(F3, F4), 1))
        assertNull(FootballAi.choose(over, 2, AiDifficulty.HARD))
    }

    @Test fun normalAndHardDenyEveryImmediateGoal() {
        val state = position(F3, G3)
        for (difficulty in listOf(AiDifficulty.NORMAL, AiDifficulty.HARD)) {
            val choice = checkNotNull(FootballAi.choose(state, 2, difficulty, Random(1)))
            val replies = FootballRules.commands(state, 1)
            assertTrue("$difficulty chose $choice", replies.none { resolve(state, it, choice).goal })
        }
    }

    @Test fun normalAndHardTakeAMatchWinningShotNobodyCanStop() {
        val state = position(G3, B3, holder = 2, score2 = 2)
        for (difficulty in listOf(AiDifficulty.NORMAL, AiDifficulty.HARD)) {
            val choice = checkNotNull(FootballAi.choose(state, 2, difficulty, Random(1)))
            assertEquals(FootballKind.SHOOT, choice.kind)
            assertTrue(FootballRules.commands(state, 1).all { resolve(state, it, choice).next.winner == 2 })
        }
    }

    @Test fun hardNeverLeavesAForcedGoalOpenWhenASafeCommandExists() {
        var traps = 0
        var normalWalkedIntoOne = 0
        for (holderCell in listOf(E3, F2, F3, G2, G3)) {
            for (defenderCell in listOf(E3, F3, G2, G3, G4)) {
                if (holderCell == defenderCell) continue
                val state = position(holderCell, defenderCell, round = 20, score1 = 2)
                val commands = FootballRules.commands(state, 2)
                val safe = commands.filter { !unsafe(state, 2, it, 2) }
                if (safe.isEmpty() || safe.size == commands.size) continue
                traps++
                val hard = checkNotNull(FootballAi.choose(state, 2, AiDifficulty.HARD, Random(3)))
                assertTrue("holder $holderCell defender $defenderCell chose $hard", hard in safe)
                val normal = checkNotNull(FootballAi.choose(state, 2, AiDifficulty.NORMAL, Random(3)))
                if (normal !in safe) normalWalkedIntoOne++
            }
        }
        assertTrue("no position with a trap was scanned", traps > 0)
        assertTrue("normal never differed from hard", normalWalkedIntoOne > 0)
    }

    @Test fun searchesStopWhenCancelled() {
        val state = position(F3, G3, round = 20, score1 = 2)
        for (difficulty in listOf(AiDifficulty.NORMAL, AiDifficulty.HARD)) {
            var checks = 0
            assertThrows(CancellationException::class.java) {
                FootballAi.choose(state, 2, difficulty, Random(1)) {
                    if (++checks == 10) throw CancellationException()
                }
            }
        }
    }

    /** True when the defender's [command] still lets the attacker force a goal within [rounds] rounds. */
    private fun unsafe(state: FootballPosition, defender: Int, command: FootballCommand, rounds: Int): Boolean {
        val attacker = FootballRules.other(defender)
        for (attack in FootballRules.commands(state, attacker)) {
            val outcome = if (attacker == 1) resolve(state, attack, command) else resolve(state, command, attack)
            if (outcome.goal) return true
            if (rounds > 1 && outcome.next.holder == attacker && canForce(outcome.next, attacker, rounds - 1)) {
                return true
            }
        }
        return false
    }

    /** A small independent oracle: the attacker must score whatever the defender replies. */
    private fun canForce(state: FootballPosition, attacker: Int, rounds: Int): Boolean {
        if (state.winner != null) return state.winner == attacker
        if (state.holder != attacker) return false
        val defender = FootballRules.other(attacker)
        for (attack in FootballRules.commands(state, attacker)) {
            var forces = true
            for (defence in FootballRules.commands(state, defender)) {
                val outcome = if (attacker == 1) resolve(state, attack, defence) else resolve(state, defence, attack)
                if (outcome.goal) continue
                if (rounds > 1 && outcome.next.holder == attacker && canForce(outcome.next, attacker, rounds - 1)) {
                    continue
                }
                forces = false
                break
            }
            if (forces) return true
        }
        return false
    }

    private fun resolve(state: FootballPosition, first: FootballCommand, second: FootballCommand) =
        checkNotNull(FootballRules.resolve(state, first, second))

    private fun position(
        p1: Int,
        p2: Int,
        holder: Int = 1,
        round: Int = 1,
        score1: Int = 0,
        score2: Int = 0,
        cd1: Boolean = false,
        cd2: Boolean = false,
    ) = FootballPosition(1, p1, p2, holder, score1, score2, round, cd1, cd2, emptyList())

    private companion object {
        const val COLS = FootballRules.COLS
        fun at(col: Int, row: Int) = row * COLS + col
        val B3 = at(1, 2)
        val E3 = at(4, 2)
        val F2 = at(5, 1)
        val F3 = at(5, 2)
        val F4 = at(5, 3)
        val G2 = at(6, 1)
        val G3 = at(6, 2)
        val G4 = at(6, 3)
    }
}
