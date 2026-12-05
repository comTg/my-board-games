package org.boardgames.prototype

import org.boardgames.prototype.QuoridorFixtures.cell
import org.boardgames.prototype.QuoridorFixtures.replay
import org.boardgames.prototype.QuoridorFixtures.wall
import org.boardgames.prototype.QuoridorFixtures.withoutWallsInStock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuoridorRulesTest {
    @Test fun opensWithBothPawnsTenWallsAndTheDocumentedEncoding() {
        val opening = QuoridorPosition.initial()
        assertEquals(81, opening.board.size)
        assertEquals(1, opening.board[E9])
        assertEquals(2, opening.board[E1])
        assertEquals(2, opening.board.count { it != 0 })
        assertEquals(listOf(10, 10), opening.stock)
        assertEquals(1, opening.turn)
        assertEquals(setOf(E8, D9, F9), opening.legalMoves.filterNot(QuoridorRules::isWall).toSet())
        assertEquals(128, opening.legalMoves.count(QuoridorRules::isWall))
        assertEquals(81, wall(0, 0))
        assertEquals(144, wall(7, 7))
        assertEquals(145, wall(0, 0, true))
        assertEquals(208, wall(7, 7, true))
        assertEquals(63, QuoridorRules.wallAnchor(208))
        assertTrue(QuoridorRules.isVerticalWall(145))
        assertFalse(QuoridorRules.isVerticalWall(209))
        for (invalid in listOf(-1, 209, Int.MIN_VALUE, Int.MAX_VALUE, E9, E1, E7)) {
            assertNull(opening.play(invalid))
        }
    }

    @Test fun jumpsStraightUnlessItsLandingIsBlockedAndNeverJumpsThroughAWall() {
        val adjacent = replay(E8, E2, E7, E3, E6, E4, E5)
        assertEquals(2, adjacent.turn)
        assertEquals(setOf(E3, D4, F4, E6), adjacent.pawnMoves(2).toSet())
        assertNull(adjacent.play(E5))
        assertNull(adjacent.play(D5))
        assertNull(adjacent.play(F5))

        val behindBlocked = requireNotNull(adjacent.play(wall(4, 3))).play(wall(0, 0))!!
        assertEquals(setOf(E3, D4, F4, D5, F5), behindBlocked.pawnMoves(2).toSet())
        assertNull(behindBlocked.play(E6))
        val oneSideBlocked = requireNotNull(adjacent.play(wall(4, 3))).play(wall(3, 4, true))!!
        assertEquals(setOf(E3, D4, D5), oneSideBlocked.pawnMoves(2).toSet())

        val betweenThem = requireNotNull(adjacent.play(wall(3, 3)))
        assertEquals(setOf(E6, D5, F5), betweenThem.pawnMoves(1).toSet())
        assertNull(betweenThem.play(E3))
    }

    @Test fun boardEdgeLetsAPawnGoAroundAndReachTheGoal() {
        val walls = (0..6 step 2).flatMap { row -> listOf(wall(row, 0, true), wall(row, 2, true)) }
        val moves = (8 downTo 2).flatMapIndexed { index, row -> listOf(cell(row, 4), walls[index]) }
        val edge = replay(*moves.toIntArray())
        assertEquals(2, edge.board[E1])
        assertEquals(setOf(E3, D2, F2, D1, F1), edge.pawnMoves(1).toSet())
        val won = requireNotNull(edge.play(F1))
        assertEquals(1, won.winner)
        assertEquals(QuoridorEnd.GOAL, won.end)
        assertEquals(2, won.turn)
        assertTrue(won.legalMoves.isEmpty())
        assertNull(won.play(E2))
        assertEquals("对局已结束", won.wallError(wall(1, 1)))
    }

    @Test fun wallsBlockTwoEdgesAndMayTouchButNotOverlapOrCross() {
        val horizontal = wall(7, 3)
        val after = replay(horizontal)
        assertEquals(listOf(horizontal), after.walls)
        assertEquals(listOf(9, 10), after.stock)
        assertEquals(2, after.turn)
        assertEquals(setOf(D9, F9), after.pawnMoves(1).toSet())
        val underSecondSegment = requireNotNull(after.play(E2)).play(D9)!!
        assertFalse(D8 in underSecondSegment.pawnMoves(1))
        for (move in listOf(horizontal, wall(7, 2), wall(7, 4), wall(7, 3, true))) {
            assertEquals("和已有墙重叠或交叉", after.wallError(move))
            assertNull(after.play(move))
        }
        assertNull(after.wallError(wall(7, 5)))
        assertNull(after.wallError(wall(6, 3)))
        val vertical = replay(wall(7, 4, true))
        assertFalse(F9 in vertical.pawnMoves(1))
        val aboveFirstSegment = requireNotNull(vertical.play(E2)).play(E8)!!
        assertFalse(F8 in aboveFirstSegment.pawnMoves(1))
        assertNull(vertical.wallError(wall(5, 4, true)))
        assertEquals("墙的位置超出棋盘", vertical.wallError(209))
    }

    @Test fun rejectsSealingEitherPlayersPathWithoutCountingPawnsAsWalls() {
        val top = wall(7, 3)
        val left = wall(7, 2, true)
        val right = wall(7, 4, true)
        val self = replay(top, left)
        assertEquals("会封死自己的路线", self.wallError(right))
        assertNull(self.play(right))
        val other = replay(top, left, D9)
        assertEquals("会封死对手的路线", other.wallError(right))
        assertNull(other.play(right))
        assertEquals(listOf(9, 9), other.stock)
        assertEquals(2, other.turn)

        // The bottom-left corner can only exit via A8; an opposing pawn there is not a wall.
        val positions = replay(D9, E2, C9, D2, B9, C2, A9, B2, A8, A2, A9, A3, B9, A4, A9,
            A5, B9, A6, A9, A7, B9, A8, A9)
        val cutAcross = wall(7, 0, true)
        assertNull(positions.wallError(cutAcross))
        val corridor = requireNotNull(positions.play(cutAcross))
        assertEquals(1, corridor.board[cell(9, 0)])
        assertEquals(2, corridor.board[cell(8, 0)])
        assertEquals(setOf(cell(7, 0)), corridor.pawnMoves(1).toSet())
    }

    @Test fun eachSideCanSpendExactlyTenWalls() {
        val emptyStock = withoutWallsInStock()
        assertEquals(listOf(0, 0), emptyStock.stock)
        assertEquals(20, emptyStock.walls.size)
        assertTrue(emptyStock.legalMoves.none(QuoridorRules::isWall))
        assertEquals("没有剩余的墙", emptyStock.wallError(wall(6, 6)))
        assertNull(emptyStock.play(wall(6, 6)))
        assertTrue(emptyStock.play(E8) != null)
    }

    @Test fun countsTheOpeningAtThirdOccurrenceAndAPlacedWallResetsTheHistory() {
        val cycle = intArrayOf(D9, D1, E9, E1)
        val twice = replay(*cycle)
        assertNull(twice.winner)
        val three = replay(*cycle, *cycle)
        assertEquals(0, three.winner)
        assertEquals(QuoridorEnd.REPETITION, three.end)
        assertTrue(three.legalMoves.isEmpty())
        assertNull(three.play(D9))
        val left = wall(0, 0)
        val right = wall(0, 6, true)
        val afterWalls = replay(*cycle, left, right, *cycle)
        assertNull(afterWalls.winner)
        assertEquals(listOf(left, right), afterWalls.walls)
        assertEquals(QuoridorEnd.REPETITION, replay(*cycle, left, right, *cycle, *cycle).end)
    }

    @Test fun the256thPlyDrawsUnlessItReachesAGoal() {
        // Disjoint circuits have lengths 20 and 24. The pair repeats after 120 rounds,
        // but does not reach its third occurrence before the hand limit.
        val first = listOf(E9, F9, cell(9, 6), cell(9, 7), cell(9, 8), cell(8, 8), cell(7, 8), cell(6, 8)) +
            (7 downTo 1).map { cell(6, it) } + listOf(cell(7, 1), cell(8, 1), B9, C9, D9)
        val second = (4..8).map { cell(1, it) } + (2..5).map { cell(it, 8) } +
            (7 downTo 0).map { cell(5, it) } + (4 downTo 1).map { cell(it, 0) } + (1..3).map { cell(1, it) }
        val prefix = (1..120).flatMap { listOf(first[it % first.size], second[it % second.size]) }
        val drawn = prefix + (121..128).flatMap { listOf(first[it % first.size], second[it % second.size]) }
        val finish = prefix + (121..128).flatMap { listOf(first[it % first.size], cell(it - 119, 4)) }
        assertEquals(QuoridorRules.MOVE_LIMIT, drawn.size)
        assertNull(replay(*drawn.dropLast(1).toIntArray()).end)
        val draw = replay(*drawn.toIntArray())
        assertEquals(0, draw.winner)
        assertEquals(QuoridorEnd.MOVE_LIMIT, draw.end)
        assertNull(replay(*finish.dropLast(1).toIntArray()).end)
        val winner = replay(*finish.toIntArray())
        assertEquals(2, winner.winner)
        assertEquals(QuoridorEnd.GOAL, winner.end)
    }

    companion object {
        private const val E1 = 4
        private const val D1 = 3
        private const val F1 = 5
        private const val A2 = 9
        private const val B2 = 10
        private const val C2 = 11
        private const val D2 = 12
        private const val E2 = 13
        private const val F2 = 14
        private const val A3 = 18
        private const val E3 = 22
        private const val A4 = 27
        private const val D4 = 30
        private const val E4 = 31
        private const val F4 = 32
        private const val A5 = 36
        private const val D5 = 39
        private const val E5 = 40
        private const val F5 = 41
        private const val A6 = 45
        private const val E6 = 49
        private const val A7 = 54
        private const val E7 = 58
        private const val A8 = 63
        private const val D8 = 66
        private const val E8 = 67
        private const val F8 = 68
        private const val A9 = 72
        private const val B9 = 73
        private const val C9 = 74
        private const val D9 = 75
        private const val E9 = 76
        private const val F9 = 77
    }
}

internal object QuoridorFixtures {
    fun cell(row: Int, col: Int): Int = (row - 1) * QuoridorRules.SIZE + col
    fun wall(row: Int, col: Int, vertical: Boolean = false): Int =
        QuoridorRules.wallMove(row * QuoridorRules.WALL_GRID + col, vertical)

    fun replay(vararg moves: Int): QuoridorPosition =
        moves.foldIndexed(QuoridorPosition.initial()) { index, position, move ->
            checkNotNull(position.play(move)) { "Illegal move $move at ply ${index + 1}: ${position.wallError(move)}" }
        }

    fun withoutWallsInStock(): QuoridorPosition = replay(*(0..6 step 2).flatMap { row ->
        (0..4).map { col -> wall(row, col, true) }
    }.toIntArray())
}
