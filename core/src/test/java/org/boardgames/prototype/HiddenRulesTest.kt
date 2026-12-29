package org.boardgames.prototype

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class HiddenRulesTest {
    @Test fun allOrientationsTouchEdgesWithoutWrappingAndTheFleetLocksOnce() {
        for ((dir, head) in listOf(2, 29, 97, 70).withIndex()) {
            val p = requireNotNull(PlanesRules.plane(head, dir))
            assertEquals(10, p.cells.toSet().size)
            assertEquals(head, p.cells.first())
            assertTrue(p.cells.all { it in 0..99 })
            assertEquals(PlanesRules.HEAD, PlanesRules.answer(listOf(p), head))
            assertEquals(PlanesRules.BODY, PlanesRules.answer(listOf(p), p.cells.last()))
        }
        for (dir in 0..3) assertNull(PlanesRules.plane(0, dir))
        assertEquals(listOf(2, 10, 11, 12, 13, 14, 22, 31, 32, 33), PlanesRules.plane(2, 0)?.cells)
        val hangar = Hangar()
        assertTrue(hangar.place(2, 0))
        assertFalse(hangar.place(3, 0))
        assertFalse(hangar.place(97, 0))
        hangar.lock()
        assertFalse(hangar.locked)
        assertTrue(hangar.place(17, 0))
        assertTrue(hangar.place(63, 0))
        hangar.undo()
        assertTrue(hangar.place(63, 0))
        hangar.lock()
        val before = hangar.fleet
        hangar.undo()
        hangar.shuffle()
        assertSame(before, hangar.fleet)
        assertFalse(hangar.place(2, 0))
    }

    @Test fun shotsArePerAttackerAndWreckageStillCountsAsBody() {
        val start = PlanesPosition.initial()
        assertNull(start.play(2))
        assertNull(start.play(Reveal.event(0, PlanesRules.HEAD)))
        assertNull(start.play(Reveal.event(2, 3)))
        val head = start.play(Reveal.event(2, 2))!!
        assertEquals(1, head.score(1))
        val other = head.play(Reveal.event(2, 2))!!
        assertNull(other.play(Reveal.event(2, 2)))
        val body = other.play(Reveal.event(12, 1))!!
        assertEquals(1, body.score(1))
        assertEquals(1, body.score(2))
        assertEquals(1, body.shots(1)[12])
        // An apparently legal miss cannot rule out the only possible direction of this head.
        assertNull(other.play(Reveal.event(12, 0)))
    }

    private fun flip(p: BanqiPosition, i: Int, piece: Int) = p.play(Reveal.event(i, BanqiRules.code(piece)))!!

    @Test fun firstColorBagAndCaptureExceptions() {
        val start = BanqiPosition.initial()
        assertEquals(0, start.redSeat)
        assertEquals(32, start.unseen.size)
        assertNull(start.play(0))
        val black = flip(start, 0, -1)
        assertEquals(2, black.redSeat)
        assertEquals(2, black.turn)
        assertNull(black.play(Reveal.event(1, BanqiRules.code(-1))))
        assertNull(black.play(Reveal.event(0, BanqiRules.code(1))))
        val pawn = flip(black, 1, 7)
        assertNull(pawn.play(BanqiRules.encode(0, 1)))
        val again = flip(pawn, 3, 2)
        val captured = again.play(BanqiRules.encode(1, 0))!!
        assertEquals(7, captured.board[0])
        assertEquals(29, captured.unseen.size)
        assertFalse(-1 in captured.unseen)
        assertFalse(BanqiRules.encode(3, 4) in BanqiRules.actions(captured.board, 1))
        val same = flip(flip(start, 0, 5), 1, -5)
        assertNotNull(same.play(BanqiRules.encode(0, 1)))
        val higher = flip(flip(start, 0, 5), 1, -4)
        assertNotNull(higher.play(BanqiRules.encode(0, 1)))
    }

    @Test fun lastFlipCanLeaveTheOpponentWithoutAnyAction() {
        // Pack both halves. The only red pieces on the border are pawns facing horses
        // and chariots; the red cannons are too far back to take anything.
        val red = BanqiRules.bag.filter { it > 0 }.toMutableList()
        repeat(4) { red.remove(7) }
        val black = BanqiRules.bag.filter { it < 0 }.toMutableList()
        val flank = listOf(-4, -4, -5, -5)
        flank.forEach { black.remove(it) }
        val layout = red.sortedBy { it != 6 } + List(4) { 7 } + flank + black
        var p = BanqiPosition.initial()
        for ((cell, piece) in layout.withIndex()) {
            assertTrue(cell in p.legalMoves)
            assertEquals(32 - cell, p.unseen.size)
            p = flip(p, cell, piece)
        }
        assertTrue(p.unseen.isEmpty())
        assertEquals(2, p.winner)
        assertTrue(p.legalMoves.isEmpty())
    }

    @Test fun cannonNeedsExactlyOneScreenAndCannotTakeUnrevealedPieces() {
        val p = flip(flip(BanqiPosition.initial(), 0, 6), 2, -1)
        assertNotNull(p.play(BanqiRules.encode(0, 2)))
        assertNull(p.play(BanqiRules.encode(0, 8)))
        val two = flip(flip(p, 3, -4), 4, -7)
        assertNull(two.play(BanqiRules.encode(0, 3)))
        assertNull(two.play(BanqiRules.encode(0, 4)))
        assertNull(two.play(BanqiRules.encode(0, 1)))
    }

    @Test fun thirdOccurrenceIncludesPlayerToMoveAndResetsOnACapture() {
        var p = BanqiPosition.initial()
        for ((i, piece) in listOf(1, -2, 7, -1).withIndex()) p = flip(p, i, piece)
        p = p.play(BanqiRules.encode(0, 1))!!
        // Black general cannot eat the soldier, so open a different pair.
        p = flip(p, 4, -5)
        p = flip(p, 5, 4)
        p = p.play(BanqiRules.encode(4, 5))!!
        val cycle = listOf(1 to 0, 5 to 4, 0 to 1, 4 to 5)
        for ((from, to) in cycle + cycle) {
            assertNull(p.winner)
            p = p.play(BanqiRules.encode(from, to))!!
        }
        assertEquals(0, p.winner)
        assertTrue(p.legalMoves.isEmpty())
    }

    @Test fun sixtyQuietPliesDrawEvenWithUnflippedPiecesRemaining() {
        var p = BanqiPosition.initial()
        // Four alternating captures leave a half-empty block and 24 backs.
        for ((i, piece) in listOf(5, -7, -5, 7, 4, -7, -4, 7).withIndex()) p = flip(p, i, piece)
        for (i in listOf(0, 2, 4, 6)) p = p.play(BanqiRules.encode(i, i + 1))!!
        val rnd = Random(31)
        repeat(60) { n ->
            assertNull(p.winner)
            val walks = p.legalMoves.filter { it >= BanqiRules.MOVE_BASE && p.board[BanqiRules.to(it)] == 0 }
            p = walks.shuffled(rnd).map { p.play(it)!! }.first { it.winner == null || n == 59 }
        }
        assertEquals(0, p.winner)
        assertTrue(p.reason!!.contains("60 手"))
    }

    @Test fun minesIncludeDiagonalNeighborsAndDiscoveredMinesWithNoFloodOrFirstMoveProtection() {
        val layout = MinesRules.layout(setOf(1, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17))
        assertEquals(3, layout[0])
        assertEquals(0, layout[63])
        assertEquals(11, layout.count { it == 9 })
        var p = MinesPosition.initial()
        assertNull(p.play(Reveal.event(0, 4)))
        assertNull(p.play(Reveal.event(7, 10)))
        p = p.play(Reveal.event(1, layout[1]))!!
        assertEquals(1, p.turn)
        assertNull(p.play(Reveal.event(1, 9)))
        assertNull(p.play(Reveal.event(0, 0)))
        p = p.play(Reveal.event(0, layout[0]))!!
        assertEquals(2, p.turn)
        assertNull(p.play(Reveal.event(9, 2)))
        p = p.play(Reveal.event(63, layout[63]))!!
        assertEquals(61, p.legalMoves.size)
        assertNull(p.play(Reveal.event(54, 9)))
        for (i in 8..12) p = p.play(Reveal.event(i, layout[i]))!!
        assertEquals(1, p.winner)
        assertEquals(6, p.score(1))
        assertTrue(p.legalMoves.isEmpty())
        assertNull(p.play(Reveal.event(13, 9)))
    }

    @Test fun minesRejectJointlyImpossibleNumbersEvenIfEveryPairFits() {
        // A1=C1=A3=1 leaves at most four neighbors of C3 available as mines.
        val prefix = listOf(200, 202, 216)
        assertNotNull(BoardPosition.restore(BoardGame.MINES, prefix + 518, null))
        assertNull(BoardPosition.restore(BoardGame.MINES, prefix + 618, null))
        val body = org.json.JSONObject().put("kind", "snapshot").put("id", "room").put("game", "mines")
            .put("moves", org.json.JSONArray(prefix + 618)).put("resigned", 0)
        val confirmed = BoardPosition.restore(BoardGame.MINES, prefix, null)!!
        assertNull(BoardSnapshot.read(body, "room", BoardGame.MINES, confirmed))
    }

    @Test fun minesFeasibilityMatchesExhaustiveCompletionsOnPartiallyCoveredBoards() {
        val random = Random(248)
        repeat(80) {
            val layout = MinesRules.deal(random)
            val concealed = ((0..62).shuffled(random).take(9) + 63).toSet()
            val known = layout.indices.filter { it !in concealed && layout[it] == MinesRules.MINE }.toSet()
            val completions = (0 until (1 shl concealed.size)).filter {
                Integer.bitCount(it) == MinesRules.TOTAL - known.size
            }.map { mask ->
                MinesRules.layout(known + concealed.filterIndexed { i, _ -> mask and (1 shl i) != 0 })
            }
            val visible = layout.mapIndexed { i, cell -> if (i in concealed) -1 else cell }.toMutableList()
            val clue = visible.indices.filter { visible[it] in 0..8 }.random(random)
            for (n in 0..8) {
                visible[clue] = n
                val possible = completions.any { candidate -> visible.indices.all { i ->
                    visible[i] == -1 || visible[i] == candidate[i]
                } }
                assertEquals(possible, MinesRules.feasible(visible))
            }
        }
    }

    @Test fun randomDealsAlwaysAgreeWithPublicReplay() {
        val random = Random(77)
        repeat(40) {
            val deal = MinesRules.deal(random)
            var p = MinesPosition.initial()
            for (i in deal.indices.shuffled(random)) {
                if (p.winner != null) break
                p = requireNotNull(p.play(Reveal.event(i, deal[i])))
            }
            assertEquals(6, p.score(p.winner!!))
            assertTrue(p.score(3 - p.winner) <= 5)
        }
    }
}
