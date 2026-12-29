package org.boardgames.prototype

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class HiddenAiTest {
    private val games = listOf(BoardGame.PLANES, BoardGame.BANQI, BoardGame.MINES)

    @Test fun allDifficultiesPlayToNaturalResultsOnTheSameTableAsTheHuman() {
        for (game in games) for (level in AiDifficulty.entries) {
            val random = Random(41)
            val table = BoardTable(BoardPosition.initial(game), 1, host = true, solo = true, random = random)
            table.hangar?.apply {
                for (cell in listOf(2, 17, 63)) assertTrue(place(cell, 0))
                lock()
            }
            while (table.position.winner == null) {
                val before = table.position
                val action = BoardAi.chooseMove(before, level, random)!!
                assertTrue("$game $level $action", action in before.legalMoves)
                assertTrue(table.play(before.turn, action))
                assertEquals(before.moves.size + 1, table.position.moves.size)
                assertTrue(table.position.moves.size <= game.maxMoves)
            }
            assertNull(BoardAi.chooseMove(table.position, level))
            val replay = BoardPosition.restore(game, table.position.moves, null)!!
            assertEquals(table.position.winner, replay.winner)
            assertEquals(table.position.board, replay.board)
        }
    }

    @Test fun differentSecretsCannotChangeChoicesGivenTheSamePublicEvents() {
        for (game in games) {
            val positions = listOf(1, 92).map { seed ->
                BoardTable(BoardPosition.initial(game), 1, host = true, solo = true, random = Random(seed)).position
            }
            for (level in AiDifficulty.entries) {
                val actions = positions.map { BoardAi.chooseMove(it, level, Random(11)) }
                assertEquals(actions.first(), actions.last())
            }
        }
    }

    @Test fun aSubsetOfTwoCluesProvesBothOuterCellsContainMines() {
        val game = BoardGame.MINES
        val one = BoardPosition.restore(game, listOf(Reveal.event(0, 3)), null)!!
        val two = BoardPosition.restore(game, listOf(Reveal.event(0, 1), Reveal.event(1, 3)), null)!!
        val outside = setOf(2, 10)
        for (seed in 0..10) {
            assertTrue(BoardAi.chooseMove(one, AiDifficulty.NORMAL, Random(seed)) in setOf(1, 8, 9))
            assertTrue(BoardAi.chooseMove(two, AiDifficulty.HARD, Random(seed)) in outside)
        }
        assertTrue((0..10).any { BoardAi.chooseMove(two, AiDifficulty.NORMAL, Random(it)) !in outside })
        assertTrue((0..10).any { BoardAi.chooseMove(one, AiDifficulty.EASY, Random(it)) !in setOf(1, 8, 9) })
    }

    @Test fun headHuntingUsesWingsAndTheFullFleetRatherThanUnseenCells() {
        val shots = listOf(10, 11, 12, 13, 14)
        val history = shots.flatMapIndexed { i, cell -> listOf(Reveal.event(cell, 1), Reveal.event(i, 0)) }
        val p = BoardPosition.restore(BoardGame.PLANES, history, null)!!
        assertTrue(BoardAi.chooseMove(p, AiDifficulty.NORMAL, Random(7)) in setOf(2, 22))
        assertEquals(2, BoardAi.chooseMove(p, AiDifficulty.HARD, Random(7)))
        assertTrue((0..10).any { BoardAi.chooseMove(p, AiDifficulty.EASY, Random(it)) !in setOf(2, 22) })
        var checked = 0
        BoardAi.chooseMove(BoardPosition.initial(BoardGame.PLANES), AiDifficulty.HARD, Random(1)) { checked++ }
        assertTrue(checked > 1)
    }

    @Test fun banqiTakesAFreeGeneralAndSamplesFlipsOnlyOnHard() {
        val p = BoardPosition.restore(BoardGame.BANQI, listOf(
            Reveal.event(0, BanqiRules.code(7)), Reveal.event(1, BanqiRules.code(-1))), null)!!
        val capture = BanqiRules.encode(0, 1)
        for (level in listOf(AiDifficulty.NORMAL, AiDifficulty.HARD)) {
            assertEquals(capture, BoardAi.chooseMove(p, level, Random(42)))
        }
        assertTrue((0..10).any { BoardAi.chooseMove(p, AiDifficulty.EASY, Random(it)) != capture })
        val separated = BoardPosition.restore(BoardGame.BANQI, listOf(
            Reveal.event(0, BanqiRules.code(7)), Reveal.event(31, BanqiRules.code(-6))), null)!!
        val choices = (0..20).map { BoardAi.chooseMove(separated, AiDifficulty.NORMAL, Random(it)) }
        assertTrue(choices.none { it == 27 || it == 30 })
        assertTrue((0..20).any { choices[it] != BoardAi.chooseMove(separated, AiDifficulty.HARD, Random(it)) })
    }
}
