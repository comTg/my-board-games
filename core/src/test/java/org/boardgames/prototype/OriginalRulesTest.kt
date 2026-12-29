package org.boardgames.prototype

import org.junit.Assert.*
import org.junit.Test

class OriginalRulesTest {
    private fun ice(r: Int, b: Int, vararg holes: Int) = IcePosition(List(49) {
        when (it) { r -> 1; b -> 2; in holes -> -1; else -> 0 }
    })

    private fun IcePosition.step(r: Int, b: Int) = play(RoundPosition.pair(r, b)) as IcePosition

    @Test fun iceUsesTheStartingSurfaceForBothMoves() {
        val initial = IcePosition()
        assertEquals(setOf(31, 24, 30, 32, 38), initial.choices(1))
        assertNull(initial.play(RoundPosition.pair(23, 17)))
        assertEquals(initial.board, initial.step(24, 24).board)
        assertEquals(IceEvent.CLASH, initial.step(24, 24).event)
        val adjacent = initial.step(24, 17)
        assertEquals(-1, adjacent.board[31])
        assertNull(adjacent.play(RoundPosition.pair(31, 10)))
        assertEquals(adjacent.board, adjacent.step(17, 24).board)
        assertEquals(IceEvent.SWAP, adjacent.step(17, 24).event)
        val follow = adjacent.step(17, 10)
        assertEquals(1, follow.board[17])
        assertEquals(2, follow.board[10])
        assertEquals(-1, follow.board[24])
        assertEquals(2, follow.board.count { it == -1 })
    }

    @Test fun standingReflectsTheAttackerWithoutWrappingRowsAndFallingBeatsTheDeadline() {
        val pushed = ice(24, 25).step(25, 25)
        assertEquals(23, pushed.red)
        assertEquals(25, pushed.blue)
        assertEquals(-1, pushed.board[24])
        assertNull(pushed.winner)
        assertEquals(2, ice(7, 8).step(8, 8).winner)
        assertEquals(1, ice(12, 13).step(12, 12).winner)
        assertEquals(2, ice(0, 7).step(7, 7).winner)
        val last = ice(31, 24, 17).copy(round = 29).step(31, 31)
        assertEquals(-1, last.blue)
        assertEquals(1, last.winner)
        assertTrue(last.choices(1).isEmpty())
        assertEquals(1, ice(31, 0).copy(round = 29).step(31, 0).winner)
        assertEquals(0, IcePosition(round = 29).step(31, 17).winner)
    }

    @Test fun everyDuelPairChargesOnceAndIsSymmetric() {
        // Rows attack, columns defend: strike, heavy, block, dodge, charge.
        val damage = listOf("11011", "22102", "00000", "01000", "00000")
        val energy = listOf(2, 1, 4, 2, 4)
        for (red in 0..4) for (blue in 0..4) {
            val next = DuelPosition().play(RoundPosition.pair(red, blue)) as DuelPosition
            assertEquals(Fighter(5 - damage[blue][red].digitToInt(), energy[red]), next.red)
            assertEquals(Fighter(5 - damage[red][blue].digitToInt(), energy[blue]), next.blue)
            val reversed = DuelPosition().resolve(blue, red)
            assertEquals(next.red, reversed.blue)
            assertEquals(next.blue, reversed.red)
            assertEquals(1, next.round)
        }
    }

    @Test fun duelEnforcesStaminaKnockoutsAndFinalHp() {
        val tired = DuelPosition(red = Fighter(5, 0), blue = Fighter(5, 1))
        assertEquals(setOf(2, 4), tired.choices(1))
        assertEquals(setOf(0, 2, 3, 4), tired.choices(2))
        assertNull(tired.play(RoundPosition.pair(0, 4)))
        assertNull(tired.play(RoundPosition.pair(2, 1)))
        assertEquals(4, DuelPosition().resolve(4, 4).resolve(2, 2).red.energy)
        val tie = DuelPosition(Fighter(1), Fighter(2)).resolve(1, 0)
        assertEquals(0, tie.winner)
        assertNull(tie.play(RoundPosition.pair(4, 4)))
        assertEquals(2, DuelPosition(Fighter(1), Fighter(), 19).resolve(1, 3).winner)
        assertEquals(0, DuelPosition(round = 19).resolve(2, 2).winner)
        assertEquals(1, DuelPosition(round = 19).resolve(0, 4).winner)
    }

    private fun PasturePosition.step(from: Int, to: Int) = play(PastureRules.encode(from, to))!!

    @Test fun pastureBirthJumpRockAndEightNeighbors() {
        val initial = PasturePosition()
        val clone = initial.step(6, 12)
        assertEquals(1, clone.board[6])
        assertEquals(1, clone.board[12])
        assertEquals(0, initial.step(6, 4).board[6])
        assertNull(initial.play(PastureRules.encode(0, 1)))
        assertNull(initial.play(PastureRules.encode(6, 7)))
        assertNull(initial.play(PastureRules.encode(6, 6)))
        val rock = PasturePosition(List(49) { when (it) { 23 -> 1; 24 -> -1; 48 -> 2; else -> 0 } })
        assertNull(rock.play(PastureRules.encode(23, 24)))
        val jump = rock.step(23, 25)
        assertEquals(-1, jump.board[24])
        assertEquals(1, jump.board[25])
        val surround = PasturePosition(List(49) {
            when (it) { 3 -> 1; 24 -> -1; 0, 1, 2, 7, 9, 14, 15, 16 -> 2; else -> 0 }
        })
        assertEquals(8, surround.converts(8).size)
        val finish = surround.step(3, 8)
        assertEquals(9, finish.count(1))
        assertEquals(PastureEnd.ELIMINATED, finish.end)
        assertEquals(1, finish.winner)
        assertTrue(finish.legalMoves.isEmpty())
    }

    @Test fun pastureRealGameCanReturnControlAfterOnlyOneConfirmedPly() {
        // Offline acceptance, easy seed 248: blue still has sheep, but no destination.
        val history = listOf(299, 9, 248, 2399, 456, 2393, 458, 2384, 866, 2343, 466, 2008,
            1607, 2035, 1942, 1301, 1994, 2393, 1957, 1686, 1994, 992)
        val before = BoardPosition.restore(BoardGame.PASTURE, history, null)!!
        val table = BoardTable(before, 1, host = true, solo = true)
        assertTrue(table.play(1, 1238))
        assertEquals(23, table.position.revision)
        assertEquals(2, table.position.passed)
        assertEquals(1, table.position.turn)
        assertNull(table.position.winner)
        assertFalse(table.aiToMove)
    }

    @Test fun pasturePassesAndCountsInsteadOfForcingADraw() {
        val trapped = PasturePosition(List(49) { when (it) { 0 -> 2; 24 -> -1; 47, 48 -> 0; else -> 1 } })
        val again = trapped.step(46, 47)
        assertEquals(1, again.turn)
        assertEquals(2, again.passed)
        assertNull(again.winner)
        val full = again.step(47, 48)
        assertEquals(PastureEnd.BLOCKED, full.end)
        assertEquals(1, full.winner)
        val limit = PasturePosition(ply = 199).step(6, 5)
        assertEquals(PastureEnd.LIMIT, limit.end)
        assertEquals(1, limit.winner)
        var p = PasturePosition()
        repeat(2) {
            assertNull(p.winner)
            p = p.step(6, 4).step(0, 2).step(4, 6).step(2, 0)
        }
        assertEquals(0, p.winner)
        assertEquals(PastureEnd.REPETITION, p.end)
    }
}
