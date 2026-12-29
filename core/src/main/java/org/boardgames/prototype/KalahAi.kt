package org.boardgames.prototype

import kotlin.random.Random

internal object KalahAi {
    private const val WIN = 10_000
    private const val HARD_BUDGET = 24_000

    fun choose(
        position: KalahPosition,
        difficulty: AiDifficulty,
        random: Random,
        checkCancelled: () -> Unit,
    ): Int? {
        checkCancelled()
        val moves = position.legalMoves.toList()
        if (moves.size <= 1) return moves.firstOrNull()
        if (difficulty == AiDifficulty.EASY) return moves.random(random)

        val side = position.turn
        val candidates = moves.shuffled(random).map { move ->
            checkCancelled()
            val next = checkNotNull(position.play(move))
            Candidate(move, next, evaluate(next, side))
        }.sortedByDescending { it.score }
        var choice = candidates.first().move
        if (difficulty == AiDifficulty.NORMAL || candidates.first().score == WIN) return choice

        val search = Search(side, checkCancelled)
        var ordered = candidates
        val inPlay = 48 - position.board[6] - position.board[13]
        val maxDepth = when {
            inPlay <= 12 -> 16
            inPlay <= 20 -> 12
            else -> 8
        }
        for (depth in 2..maxDepth) {
            var best = Int.MIN_VALUE
            var bestMove = choice
            try {
                for (candidate in ordered) {
                    val score = search.score(candidate.next, depth - 1, best, Int.MAX_VALUE, candidate.score)
                    if (score > best) {
                        best = score
                        bestMove = candidate.move
                    }
                }
            } catch (_: BudgetSpent) {
                break // Only use a fully searched root iteration.
            }
            choice = bestMove
            if (best == WIN || best == -WIN) break
            ordered = candidates.sortedByDescending { it.move == choice }
        }
        return choice
    }

    private data class Candidate(val move: Int, val next: KalahPosition, val score: Int)
    private class BudgetSpent : RuntimeException(null, null, false, false)

    private class Search(val side: Int, val checkCancelled: () -> Unit) {
        private var budget = HARD_BUDGET

        private fun tick() {
            checkCancelled()
            if (budget-- == 0) throw BudgetSpent()
        }

        fun score(position: KalahPosition, depth: Int, alpha: Int, beta: Int, estimate: Int): Int {
            tick()
            if (depth == 0 || position.winner != null) return estimate
            // Switch between min and max by the actual turn, never by depth parity.
            val maximize = position.turn == side
            val children = position.legalMoves.map { move ->
                tick()
                val next = checkNotNull(position.play(move))
                next to evaluate(next, side)
            }.sortedByDescending { if (maximize) it.second else -it.second }
            var low = alpha
            var high = beta
            var best = if (maximize) Int.MIN_VALUE else Int.MAX_VALUE
            for ((next, value) in children) {
                val child = score(next, depth - 1, low, high, value)
                if (maximize) {
                    best = maxOf(best, child)
                    low = maxOf(low, best)
                } else {
                    best = minOf(best, child)
                    high = minOf(high, best)
                }
                if (low >= high) break
            }
            return best
        }
    }

    private fun evaluate(position: KalahPosition, side: Int): Int {
        position.winner?.let { return if (it == side) WIN else if (it == 0) 0 else -WIN }
        val board = position.board
        val other = 3 - side
        fun activity(player: Int): Int {
            val pits = KalahRules.pits(player)
            val home = KalahRules.store(player)
            return pits.sumOf { pit ->
                val seeds = board[pit]
                if (seeds == 0) 0 else 2 + if (seeds % 13 == home - pit) 3 else 0
            }
        }
        // Store gains already include captures. Initiative rewards sowing into one's own store.
        return (board[KalahRules.store(side)] - board[KalahRules.store(other)]) * 12 +
            activity(side) - activity(other) + if (position.turn == side) 9 else -9
    }
}
