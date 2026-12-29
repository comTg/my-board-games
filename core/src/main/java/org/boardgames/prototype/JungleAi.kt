package org.boardgames.prototype

import kotlin.math.abs
import kotlin.random.Random

internal object JungleAi {
    private const val WIN = 20_000
    private const val HARD_BUDGET = 6_000
    private const val HARD_MAX_DEPTH = 5
    // Mouse has tactical value beyond its rank (elephant counter and river blocker).
    private val material = intArrayOf(0, 120, 95, 125, 150, 190, 285, 310, 335)

    fun choose(
        position: JunglePosition,
        difficulty: AiDifficulty,
        random: Random,
        checkCancelled: () -> Unit,
    ): Int? {
        checkCancelled()
        if (position.winner != null) return null
        val legal = position.legalMoves
        if (legal.isEmpty()) return null
        if (difficulty == AiDifficulty.EASY) return legal.elementAt(random.nextInt(legal.size))

        val side = position.turn
        val root = ArrayList<Choice>(legal.size)
        for (move in legal) {
            checkCancelled()
            val after = checkNotNull(position.play(move))
            if (after.winner == side) return move
            val landing = JungleRules.to(move)
            val score = when {
                after.winner == 0 -> 0
                JungleRules.hasDenMove(after.board, after.turn) -> -WIN + 2
                else -> {
                    val exposed = after.legalMoves.any { JungleRules.to(it) == landing }
                    val risk = if (exposed) material[abs(after.board[landing])] * 2 / 3 else 0
                    evaluate(after, side) - risk
                }
            }
            root.add(Choice(move, after, score))
        }
        val ordered = root.sortedByDescending { it.score }
        if (difficulty == AiDifficulty.NORMAL || ordered.first().score == -WIN + 2) return ordered.first().move
        return Search(checkCancelled).choose(ordered)
    }

    private data class Choice(val move: Int, val after: JunglePosition, val score: Int)

    private fun evaluate(position: JunglePosition, side: Int): Int {
        var score = 0
        var mine = JungleRules.CELLS
        var theirs = JungleRules.CELLS
        for ((cell, piece) in position.board.withIndex()) {
            if (piece == 0) continue
            val owner = JungleRules.side(piece)
            val trapped = JungleRules.trapped(cell, piece)
            val route = JungleRules.distanceToDen(cell, piece)
            val value = material[abs(piece)] + (12 - route) * 5 - if (trapped) 32 else 0
            if (owner == side) {
                score += value
                mine = minOf(mine, route)
            } else {
                score -= value
                theirs = minOf(theirs, route)
            }
        }
        score += 17 * (theirs - mine)
        // When ahead, prefer to keep the game moving instead of approaching a repetition draw.
        return if (position.isRepeated()) score * 3 / 4 else score
    }

    private fun priority(position: JunglePosition, move: Int): Int {
        val from = JungleRules.from(move)
        val to = JungleRules.to(move)
        if (to == JungleRules.den(3 - position.turn)) return WIN
        val piece = position.board[from]
        val victim = position.board[to]
        val capture = if (victim != 0) material[abs(victim)] * 8 - material[abs(piece)] else 0
        return capture + 5 * (JungleRules.distanceToDen(from, piece) - JungleRules.distanceToDen(to, piece))
    }

    private object Exhausted : RuntimeException(null, null, false, false)

    private class Search(private val checkCancelled: () -> Unit) {
        private var remaining = HARD_BUDGET

        fun choose(ordered: List<Choice>): Int {
            var choices = ordered
            var fallback = choices.first()
            try {
                // Keep the normal move or the last completely searched layer, never a partial layer.
                for (depth in 2..HARD_MAX_DEPTH) {
                    var alpha = -WIN
                    var best = choices.first()
                    for (choice in choices) {
                        val score = -negamax(choice.after, depth - 1, 1, -WIN, -alpha)
                        if (score > alpha) {
                            alpha = score
                            best = choice
                        }
                    }
                    fallback = best
                    if (alpha >= WIN - depth - 1) break
                    choices = listOf(best) + choices.filter { it.move != best.move }
                }
            } catch (_: Exhausted) {
                // The caller's cancellation exception is not swallowed.
            }
            return fallback.move
        }

        private fun negamax(position: JunglePosition, depth: Int, ply: Int, lower: Int, upper: Int): Int {
            checkCancelled()
            if (remaining-- <= 0) throw Exhausted
            when (position.winner) {
                position.turn -> return WIN - ply
                3 - position.turn -> return -WIN + ply
                0 -> return 0
            }
            if (JungleRules.hasDenMove(position.board, position.turn)) return WIN - ply - 1
            if (depth == 0) return evaluate(position, position.turn)
            val moves = position.legalMoves.sortedByDescending { priority(position, it) }
            var alpha = lower
            var best = -WIN
            for (move in moves) {
                val next = checkNotNull(position.play(move))
                best = maxOf(best, -negamax(next, depth - 1, ply + 1, -upper, -alpha))
                if (best >= upper) break
                alpha = maxOf(alpha, best)
            }
            return best
        }
    }
}
