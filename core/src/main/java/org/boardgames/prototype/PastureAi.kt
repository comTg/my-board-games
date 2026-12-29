package org.boardgames.prototype

import kotlin.random.Random

internal object PastureAi {
    fun choose(p: PasturePosition, level: AiDifficulty, random: Random, cancel: () -> Unit): Int? {
        if (level == AiDifficulty.EASY) return p.legalMoves.randomOrNull(random)
        val moves = p.legalMoves.shuffled(random)
        if (level == AiDifficulty.NORMAL) return moves.maxByOrNull(p::gain)
        val me = p.turn
        fun score(next: PasturePosition): Int {
            next.winner?.let { return when (it) { 0 -> 0; me -> 10000; else -> -10000 } }
            var value = 0
            for ((i, side) in next.board.withIndex()) {
                if (side < 1) continue
                val open = PastureRules.range[i].count { next.board[it] == 0 }
                val safety = 8 - PastureRules.neighbors[i].size
                value += (if (side == me) 1 else -1) * (40 + open + 2 * safety)
            }
            return value
        }
        // All births onto the same square have identical effects. Jumps vacate different origins.
        fun unique(actions: Collection<Int>) = actions.distinctBy {
            if (PastureRules.jumps(it)) 49 + it else PastureRules.to(it)
        }
        var best = Int.MIN_VALUE
        var choice: Int? = null
        for (move in unique(moves).sortedByDescending(p::gain)) {
            cancel()
            val child = p.play(move)!!
            var value = score(child)
            if (child.winner == null) {
                val continuing = child.turn == me
                var replyScore = if (continuing) Int.MIN_VALUE else Int.MAX_VALUE
                for (reply in unique(child.legalMoves)) {
                    val outcome = score(child.play(reply)!!)
                    replyScore = if (continuing) maxOf(replyScore, outcome) else minOf(replyScore, outcome)
                    if (!continuing && replyScore <= best) break
                }
                value = replyScore
            }
            if (value > best) {
                best = value
                choice = move
            }
        }
        return choice
    }
}
