package org.boardgames.prototype

import org.junit.Assert.*
import org.junit.Test

internal fun jungleCell(coord: String): Int = (coord[1] - '1') * JungleRules.WIDTH + (coord[0] - 'A')
internal fun jungleMove(pair: String): Int = JungleRules.encode(jungleCell(pair.take(2)), jungleCell(pair.takeLast(2)))
internal fun jungleExercise(vararg pieces: Pair<String, Int>, turn: Int = 1, ply: Int = 0): JunglePosition =
    JunglePosition.exercise(MutableList(JungleRules.CELLS) { 0 }.apply {
        for ((cell, piece) in pieces) this[jungleCell(cell)] = piece
    }, turn, ply)

class JungleRulesTest {
    @Test fun openingIsSymmetricImmutableAndRejectsMalformedOrOutOfTurnMoves() {
        val opening = JunglePosition.initial()
        assertEquals(1, opening.turn)
        assertEquals((1..8).toList(), opening.board.filter { it > 0 }.sorted())
        assertEquals(opening.board, opening.board.reversed().map { -it })
        assertEquals(24, opening.legalMoves.size)
        assertEquals(1, opening.board[jungleCell("G7")])
        assertEquals(-6, opening.board[jungleCell("G1")])
        val move = jungleMove("G7-F7")
        val after = requireNotNull(opening.play(move))
        assertEquals(jungleCell("G7"), JungleRules.from(move))
        assertEquals(jungleCell("F7"), JungleRules.to(move))
        assertEquals(2, after.turn)
        assertEquals(1, opening.board[jungleCell("G7")])
        assertEquals(0, opening.board[jungleCell("F7")])
        assertEquals(1, after.board[jungleCell("F7")])
        assertEquals(0, after.board[jungleCell("G7")])
        for (illegal in listOf(-1, Int.MIN_VALUE, Int.MAX_VALUE, 63 * 63, jungleMove("A1-A2"),
            jungleMove("G7-A8"), jungleMove("G7-G7"), jungleMove("G7-F6"))) assertNull(opening.play(illegal))
        assertThrows(UnsupportedOperationException::class.java) { (opening.board as MutableList<Int>)[0] = 0 }
        assertThrows(UnsupportedOperationException::class.java) { (opening.legalMoves as MutableSet<Int>).clear() }
        val mutable = MutableList(63) { 0 }
        val exercise = JunglePosition.exercise(mutable, 1)
        mutable[0] = 7
        assertEquals(0, exercise.board[0])
    }

    @Test fun allRanksCaptureEqualsAndWeakerExceptForElephantMouseReversal() {
        val move = jungleMove("A4-A3")
        for (mine in 1..8) for (enemy in 1..8) {
            val start = jungleExercise("A4" to mine, "A3" to -enemy, "G1" to -3)
            val allowed = when {
                mine == 1 && enemy == 8 -> true
                mine == 8 && enemy == 1 -> false
                else -> mine >= enemy
            }
            assertEquals("$mine vs $enemy", allowed, move in start.legalMoves)
            assertEquals("$mine vs $enemy", allowed, start.play(move) != null)
        }
        assertNull(jungleExercise("A4" to 8, "A3" to 1).play(move))
    }

    @Test fun mouseCrossesBanksOnlyIntoEmptyCellsAndCanCaptureInWater() {
        val onLand = jungleExercise("A4" to 1, "B4" to -1, "G1" to -2)
        assertNull(onLand.play(jungleMove("A4-B4")))
        val inWater = jungleExercise("B4" to 1, "A4" to -8, "C4" to -1)
        assertNull(inWater.play(jungleMove("B4-A4")))
        assertNotNull(inWater.play(jungleMove("B4-C4")))
        assertNotNull(inWater.play(jungleMove("B4-B3")))
        assertNotNull(jungleExercise("A4" to 1, "G1" to -2).play(jungleMove("A4-B4")))
        assertNull(jungleExercise("A4" to 8, "G1" to -2).play(jungleMove("A4-B4")))
    }

    @Test fun bothJumpAxesWithAnyMouseBlockingAndNormalLandingCaptureRules() {
        val across = jungleMove("A5-D5")
        val down = jungleMove("B3-B7")
        val right = jungleExercise("A5" to 6, "D5" to -5, "G1" to -2)
        assertNotNull(right.play(across))
        assertNull(right.play(jungleMove("A5-C5")))
        assertNotNull(jungleExercise("B3" to 7, "G1" to -2).play(down))
        assertNotNull(jungleExercise("B7" to -6, "G9" to 2, turn = 2).play(jungleMove("B7-B3")))
        assertNotNull(jungleExercise("D5" to -7, "G9" to 2, turn = 2).play(jungleMove("D5-A5")))
        for (mouse in listOf(1, -1)) {
            assertNull(jungleExercise("A5" to 6, "C5" to mouse, "G1" to -2).play(across))
            assertNull(jungleExercise("B3" to 7, "B5" to mouse, "G1" to -2).play(down))
        }
        for (landing in listOf(-8, 2)) assertNull(jungleExercise("A5" to 6, "D5" to landing, "G1" to -2).play(across))
    }

    @Test fun feedbackMatchesLegalTargetsIncludingBlockedJumpsAndTraps() {
        val p = jungleExercise("A5" to 6, "C5" to -1, "B4" to 1, "A4" to -8, "C1" to 8, "B1" to -2)
        for (from in p.board.indices.filter { p.board[it] > 0 }) for (to in p.board.indices) {
            assertEquals(JungleRules.encode(from, to) in p.legalMoves, JungleRules.moveError(p.board, from, to) == null)
        }
        assertEquals("河里有鼠挡路，不能跳", JungleRules.moveError(p.board, jungleCell("A5"), jungleCell("D5")))
        assertEquals("不能跨岸吃子", JungleRules.moveError(p.board, jungleCell("B4"), jungleCell("A4")))
        assertTrue(JungleRules.trapped(jungleCell("C1"), 8))
    }

    @Test fun trapWeakensOnlyIntrudersAndRankReturnsAfterLeavingWithoutCapture() {
        assertNotNull(jungleExercise("C8" to 8, "C9" to -1, "G1" to -2).play(jungleMove("C8-C9")))
        assertNotNull(jungleExercise("D7" to 1, "D8" to -8, "G1" to -2).play(jungleMove("D7-D8")))
        val trapped = jungleExercise("C1" to 8, "B1" to -2, "G1" to -3)
        assertNull(trapped.play(jungleMove("C1-B1")))
        val escaped = requireNotNull(trapped.play(jungleMove("C1-C2")))
        val redAgain = requireNotNull(escaped.play(jungleMove("B1-B2")))
        assertNotNull(redAgain.play(jungleMove("C2-B2")))
        assertNotNull(jungleExercise("C9" to 8, "C8" to -2, "G1" to -3).play(jungleMove("C9-C8")))
        assertNull(jungleExercise("C9" to 8, "G1" to -2).play(jungleMove("C9-D9")))
        assertNull(jungleExercise("C1" to -8, "G9" to 2, turn = 2).play(jungleMove("C1-D1")))
    }

    @Test fun denEliminationAndImmobilizationWinInOrderBeforeMoveLimit() {
        val den = requireNotNull(jungleExercise("D2" to 2, "G1" to -6, ply = 255).play(jungleMove("D2-D1")))
        val elimination = requireNotNull(jungleExercise("A4" to 1, "A3" to -8, ply = 255).play(jungleMove("A4-A3")))
        // Blue's corner cat cannot capture either of the two red pieces sealing its exits.
        val stuck = requireNotNull(jungleExercise("A1" to -2, "B1" to 6, "A3" to 8, ply = 255).play(jungleMove("A3-A2")))
        for ((result, reason) in listOf(den to "占领兽穴", elimination to "吃光敌子", stuck to "对方无路可走")) {
            assertEquals(1, result.winner)
            assertEquals(reason, result.reason)
            assertEquals(2, result.turn)
            assertTrue(result.legalMoves.isEmpty())
            assertNull(result.play(jungleMove("G1-G2")))
        }
    }

    @Test fun thirdOccurrenceCountsInitialPositionAndRepetitionPrecedesMoveLimit() {
        val loop = listOf("G9-G8", "A1-A2", "G8-G9", "A2-A1").map(::jungleMove)
        var start = JunglePosition.initial()
        repeat(7) { index ->
            start = requireNotNull(start.play(loop[index % 4]))
            assertNull(start.winner)
            if (index == 3) assertTrue(start.isRepeated())
        }
        val third = requireNotNull(start.play(loop.last()))
        assertEquals(0, third.winner)
        assertEquals("三次重复", third.reason)
        var at248 = jungleExercise("A1" to -7, "G9" to 7, ply = 248)
        repeat(8) { at248 = requireNotNull(at248.play(loop[it % 4])) }
        assertEquals("三次重复", at248.reason)
    }

    @Test fun moveLimitTriggersOn256Not255() {
        val position = jungleExercise("A1" to -7, "G9" to 7, ply = 254)
        val beforeLimit = requireNotNull(position.play(jungleMove("G9-G8")))
        assertNull(beforeLimit.winner)
        val limit = requireNotNull(beforeLimit.play(jungleMove("A1-A2")))
        assertEquals(0, limit.winner)
        assertEquals("256 手", limit.reason)
        assertTrue(limit.legalMoves.isEmpty())
    }
}
