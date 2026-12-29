package org.boardgames.prototype

import kotlin.math.abs
import kotlin.random.Random

/** The only inputs are public positions and independent tie-breaking randomness. */
internal object HiddenAi {
    fun planes(p: PlanesPosition, random: Random, hard: Boolean, checkCancelled: () -> Unit): Int? {
        val scores = IntArray(100)
        if (hard) {
            var count = 0
            PlanesRules.fleets(p.board) { a, b, c ->
                if (count++ % 512 == 0) checkCancelled()
                scores[a.head]++
                scores[b.head]++
                scores[c.head]++
            }
        } else {
            for (plane in PlanesRules.candidates(p.board)) {
                val hits = plane.cells.count { p.board[it] == PlanesRules.BODY }
                scores[plane.head] += 1 + hits * hits * 5
            }
        }
        return p.legalMoves.shuffled(random).maxByOrNull { scores[it] }
    }

    fun mines(p: MinesPosition, random: Random, hard: Boolean): Int? {
        val local = MinesRules.clues(p.board)
        val clues = if (hard) MinesRules.combine(local) ?: local else local
        val baseline = local.last().count.toDouble() / local.last().size
        return p.legalMoves.shuffled(random).maxByOrNull { cell ->
            val bit = 1L shl cell
            var score = baseline
            for (clue in clues) if (clue.cells and bit != 0L) {
                if (clue.count == 0) return@maxByOrNull -1.0
                if (clue.count == clue.size) return@maxByOrNull 1.0
                if (hard) score = maxOf(score, clue.count.toDouble() / clue.size)
            }
            score
        }
    }

    private fun value(piece: Int) = when (abs(piece)) {
        0 -> 0
        XiangqiRules.CANNON -> 55
        else -> BanqiRules.rank(piece) * 10
    }

    private fun captures(p: BanqiPosition) = p.legalMoves.filter { it >= BanqiRules.MOVE_BASE && p.board[BanqiRules.to(it)] != 0 }

    private fun replyCost(p: BanqiPosition, hard: Boolean): Int {
        if (p.winner != null) return if (p.winner == 0) 0 else -1000
        return captures(p).maxOfOrNull { move ->
            val gain = value(p.board[BanqiRules.to(move)])
            if (!hard) gain else {
                val after = checkNotNull(p.play(move))
                if (after.winner == p.turn) 1000 else gain - (captures(after).maxOfOrNull {
                    value(after.board[BanqiRules.to(it)])
                } ?: 0) * 3 / 4
            }
        }?.coerceAtLeast(0) ?: 0
    }

    fun banqi(p: BanqiPosition, random: Random, hard: Boolean, checkCancelled: () -> Unit): Int? {
        if (p.redSeat == 0) return p.legalMoves.randomOrNull(random)
        // Sampling the same multiset for each square keeps differences positional.
        val sample = p.unseen.shuffled(random).take(8)
        return p.legalMoves.shuffled(random).maxByOrNull { action ->
            checkCancelled()
            when {
                action >= BanqiRules.MOVE_BASE -> {
                    val next = checkNotNull(p.play(action))
                    val gain = value(p.board[BanqiRules.to(action)])
                    val pressure = if (!hard) 0 else BanqiRules.actions(next.board, p.color(p.turn))
                        .count { it >= BanqiRules.MOVE_BASE && next.board[BanqiRules.to(it)] != 0 } * 2
                    gain + pressure - replyCost(next, hard)
                }
                !hard -> {
                    val enemy = p.color(3 - p.turn)
                    val danger = p.board.indices.count { cell -> BanqiRules.color(p.board[cell]) == enemy &&
                        abs(cell / 4 - action / 4) + abs(cell % 4 - action % 4) == 1 }
                    6 - danger * 12
                }
                else -> 7 - sample.sumOf { piece ->
                    val after = checkNotNull(p.play(Reveal.event(action, BanqiRules.code(piece))))
                    replyCost(after, true)
                } / sample.size
            }
        }
    }
}
