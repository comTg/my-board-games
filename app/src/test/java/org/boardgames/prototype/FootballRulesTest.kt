package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FootballRulesTest {
    @Test fun shotPathsFollowThePrototype() {
        assertEquals(listOf(G2), FootballRules.shotPath(F3, 1, 1))
        assertEquals(listOf(G4), FootballRules.shotPath(F3, 3, 1))
        assertEquals(listOf(G3), FootballRules.shotPath(F3, 2, 1))
        assertEquals(listOf(G3, G4), FootballRules.shotPath(G2, 3, 1))
        assertEquals(emptyList<Int>(), FootballRules.shotPath(G2, 1, 1))
        assertEquals(listOf(A3), FootballRules.shotPath(B3, 2, -1))
    }

    @Test fun shootingNeedsTheTwoColumnsInFrontOfTheGoal() {
        assertNotNull(FootballRules.legal(position(F3, F4), 1).shoot)
        val outside = FootballRules.legal(position(E3, F4), 1)
        assertNull(outside.shoot)
        assertEquals("进入对方门前两列才能射门", outside.whyShoot)
        assertEquals(listOf(1, 2, 3), FootballRules.legal(position(F3, F4), 1).shoot)
    }

    @Test fun aTackleOnTheCarrierWinsTheBall() {
        val before = position(F3, F4, round = 9, score1 = 1, score2 = 1)
        val outcome = resolve(before, shoot(1), tackle(F3))
        assertTrue(outcome.tackleHit)
        assertTrue(outcome.tackled)
        assertTrue(outcome.cancelled)
        assertFalse(outcome.goal)
        assertEquals(2, outcome.next.holder)
        assertEquals(1, outcome.next.score1)
        assertFalse(outcome.next.cd2)
    }

    @Test fun guardingMakesTheTackleMissAndCostsTheNextRound() {
        val before = position(F3, F4, round = 9, score1 = 1, score2 = 1)
        val outcome = resolve(before, guard(), tackle(F3))
        assertFalse(outcome.tackleHit)
        assertFalse(outcome.tackled)
        assertFalse(outcome.goal)
        assertEquals(1, outcome.next.holder)
        assertTrue(outcome.next.cd2)
        val cooling = FootballRules.legal(outcome.next, 2)
        assertNull(cooling.tackle)
        assertEquals("上一回合抢断落空，本回合只能补位或封堵", cooling.whyTackle)
        assertTrue(cooling.move.isNotEmpty())
        assertTrue(cooling.block.isNotEmpty())
    }

    @Test fun steppingAwayMakesTheTackleMiss() {
        val before = position(F3, F4, round = 9, score1 = 1, score2 = 1)
        val outcome = resolve(before, move(E3), tackle(F3))
        assertFalse(outcome.tackled)
        assertEquals(E3, outcome.next.p1)
        assertTrue(outcome.next.cd2)
        assertNull(FootballRules.legal(outcome.next, 1).shoot)
    }

    @Test fun contestingOneCellKeepsBothInPlace() {
        val outcome = resolve(position(D3, F3), move(E3), move(E3))
        assertEquals(D3, outcome.next.p1)
        assertEquals(F3, outcome.next.p2)
    }

    @Test fun swappingCellsIsRefused() {
        val outcome = resolve(position(D3, E3), move(E3), move(D3))
        assertEquals(D3, outcome.next.p1)
        assertEquals(E3, outcome.next.p2)
    }

    @Test fun aDefenderWhoStaysBlocksTheCell() {
        val outcome = resolve(position(D3, E3), move(E3), block(D3))
        assertEquals(D3, outcome.next.p1)
        assertEquals(E3, outcome.next.p2)
    }

    @Test fun aDefenderWhoLeavesFreesTheCell() {
        val outcome = resolve(position(D3, E3), move(E3), move(E2))
        assertEquals(E3, outcome.next.p1)
        assertEquals(E2, outcome.next.p2)
    }

    @Test fun aGoalRestartsWithTheConcedingSideKickingOff() {
        val before = position(F3, E2, round = 11, score1 = 1, score2 = 2, cd1 = true, cd2 = true)
        val outcome = resolve(before, shoot(3), move(E3))
        assertTrue(outcome.goal)
        assertTrue(outcome.kickoff)
        assertEquals(2, outcome.next.score1)
        assertEquals(2, outcome.next.holder)
        assertEquals(D3, outcome.next.p2)
        assertEquals(B3, outcome.next.p1)
        assertEquals(12, outcome.next.round)
        assertFalse(outcome.next.cd1)
        assertFalse(outcome.next.cd2)
    }

    @Test fun aBlockOnThePathIntercepts() {
        val outcome = resolve(position(F3, G4), shoot(2), block(G3))
        assertEquals(G3, outcome.blockCell)
        assertEquals(G3, outcome.intercept)
        assertFalse(outcome.goal)
        assertEquals(2, outcome.next.holder)
    }

    @Test fun theDefenderStandingOnThePathIntercepts() {
        val outcome = resolve(position(F3, G1), shoot(1), move(G2))
        assertEquals(G2, outcome.intercept)
        assertFalse(outcome.goal)
        assertEquals(2, outcome.next.holder)
    }

    @Test fun threeGoalsWinTheMatch() {
        val outcome = resolve(position(F3, E2, score1 = 2), shoot(2), move(E3))
        assertTrue(outcome.goal)
        assertFalse(outcome.kickoff)
        assertEquals(1, outcome.next.winner)
        assertEquals(FootballEnd.THREE_GOALS, outcome.next.end)
        assertEquals("先得 3 球", FootballRules.reason(outcome.next))
    }

    @Test fun theRoundLimitSettlesByScore() {
        val last = FootballRules.MAX_ROUNDS
        val lost = resolve(position(D3, F3, round = last, score1 = 1, score2 = 2), guard(), move(G3))
        assertEquals(2, lost.next.winner)
        assertEquals(FootballEnd.ROUND_LIMIT, lost.next.end)
        assertEquals("第 24 回合结束，比分领先", FootballRules.reason(lost.next))

        val won = resolve(position(D3, F3, round = last, score1 = 2, score2 = 1), guard(), move(G3))
        assertEquals(1, won.next.winner)

        val drawn = resolve(position(D3, F3, round = last, score1 = 1, score2 = 1), guard(), move(G3))
        assertEquals(0, drawn.next.winner)
        assertEquals("第 24 回合结束，同分平局", FootballRules.reason(drawn.next))
    }

    @Test fun illegalCommandsAreRejected() {
        val state = position(E3, F4)
        assertFalse(FootballRules.isLegal(state, 1, shoot(1)))
        assertFalse(FootballRules.isLegal(state, 2, guard()))
        assertFalse(FootballRules.isLegal(state, 2, tackle(G1)))
        assertNull(FootballRules.resolve(state, shoot(1), move(E4)))

        val cooling = position(F3, F4, cd2 = true)
        assertFalse(FootballRules.isLegal(cooling, 2, tackle(F3)))
        assertTrue(FootballRules.isLegal(cooling, 2, block(F3)))
        assertTrue(FootballRules.isLegal(cooling, 2, move(E4)))
    }

    @Test fun resignEndsTheMatch() {
        val resigned = checkNotNull(FootballRules.resign(position(F3, F4), 2))
        assertEquals(1, resigned.winner)
        assertEquals(2, resigned.resigned)
        assertEquals(FootballEnd.RESIGN, resigned.end)
        assertEquals("认输", FootballRules.reason(resigned))
        assertNull(FootballRules.resign(resigned, 1))
        assertNull(FootballRules.resign(position(F3, F4), 3))
    }

    @Test fun mirroredPositionsResolveToMirroredOutcomes() {
        assertEquals(mirror(FootballRules.initial(1)), FootballRules.initial(2))
        val scenarios = listOf(
            Triple(position(F3, F4, round = 9, score1 = 1, score2 = 1), shoot(1), tackle(F3)),
            Triple(position(F3, F4, round = 9, score1 = 1, score2 = 1), guard(), tackle(F3)),
            Triple(position(D3, F3), move(E3), move(E3)),
            Triple(position(D3, E3), move(E3), move(D3)),
            Triple(position(D3, E3), move(E3), block(D3)),
            Triple(position(F3, E2, round = 11, score1 = 1, score2 = 2), shoot(3), move(E3)),
            Triple(position(F3, G4), shoot(2), block(G3)),
            Triple(position(F3, G1), shoot(1), move(G2)),
            Triple(position(F3, E2, score1 = 2), shoot(2), move(E3)),
        )
        for ((before, first, second) in scenarios) {
            val outcome = resolve(before, first, second)
            val mirrored = resolve(mirror(before), mirrorCommand(second), mirrorCommand(first))
            assertEquals(mirror(outcome.next), mirrored.next)
            assertEquals(outcome.goal, mirrored.goal)
            assertEquals(outcome.tackled, mirrored.tackled)
        }
    }

    @Test fun theRecapDescribesBothCommandsAndTheResult() {
        val before = position(F3, E2, round = 11, score1 = 1, score2 = 2)
        val recap = FootballRules.describe(resolve(before, shoot(3), move(E3))) { if (it == 1) "我" else "友" }
        assertEquals(
            listOf("① 移动：我留在 F3；友补位到 E3。", "③ 射门：F3 → G4 → 入门，进球。"),
            recap.steps,
        )
        assertEquals("我射门（右角）；友补位到 E3。进球！比分 2 : 2。", recap.text())
        assertEquals("进球！由友开球", recap.banner)

        val tackled = FootballRules.describe(
            resolve(position(F3, F4), shoot(1), tackle(F3)),
        ) { if (it == 1) "我" else "友" }
        assertEquals("② 抢断：友抢 F3，命中，球权易手。", tackled.steps[1])
        assertEquals("③ 射门：起脚前被抢断，这一脚取消。", tackled.steps[2])
        assertEquals("我射门（左角）；友抢断 F3。抢断成功，球权易手。", tackled.text())
        assertNull(tackled.banner)
    }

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

    private fun resolve(state: FootballPosition, first: FootballCommand, second: FootballCommand) =
        checkNotNull(FootballRules.resolve(state, first, second))

    private fun move(cell: Int) = FootballCommand(FootballKind.MOVE, cell)
    private fun guard() = FootballCommand(FootballKind.GUARD)
    private fun shoot(row: Int) = FootballCommand(FootballKind.SHOOT, row)
    private fun tackle(cell: Int) = FootballCommand(FootballKind.TACKLE, cell)
    private fun block(cell: Int) = FootballCommand(FootballKind.BLOCK, cell)

    private fun mirror(state: FootballPosition) = FootballPosition(
        first = FootballRules.other(state.first),
        p1 = mirrorCell(state.p2),
        p2 = mirrorCell(state.p1),
        holder = FootballRules.other(state.holder),
        score1 = state.score2,
        score2 = state.score1,
        round = state.round,
        cd1 = state.cd2,
        cd2 = state.cd1,
        rounds = mirrorRounds(state.rounds),
        winner = state.winner?.let { if (it == 0) 0 else FootballRules.other(it) },
        resigned = state.resigned?.let { FootballRules.other(it) },
        end = state.end,
    )

    private fun mirrorRounds(rounds: List<Int>): List<Int> = buildList {
        for (index in rounds.indices step 2) {
            add(mirrorCommand(checkNotNull(FootballCommand.fromCode(rounds[index + 1]))).code())
            add(mirrorCommand(checkNotNull(FootballCommand.fromCode(rounds[index]))).code())
        }
    }

    private fun mirrorCommand(command: FootballCommand) =
        if (command.kind == FootballKind.SHOOT) command
        else FootballCommand(command.kind, mirrorCell(command.cell))

    private fun mirrorCell(cell: Int) = cell / COLS * COLS + (COLS - 1 - cell % COLS)

    private companion object {
        const val COLS = FootballRules.COLS
        fun at(col: Int, row: Int) = row * COLS + col
        val A3 = at(0, 2)
        val B3 = at(1, 2)
        val D3 = at(3, 2)
        val E2 = at(4, 1)
        val E3 = at(4, 2)
        val E4 = at(4, 3)
        val F3 = at(5, 2)
        val F4 = at(5, 3)
        val G1 = at(6, 0)
        val G2 = at(6, 1)
        val G3 = at(6, 2)
        val G4 = at(6, 3)
    }
}
