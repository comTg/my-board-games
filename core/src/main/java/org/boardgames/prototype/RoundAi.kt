package org.boardgames.prototype

import kotlin.random.Random

/** Only sees confirmed pairs. Evaluate simultaneous replies, not a turn-based response to a draft. */
internal object RoundAi {
    fun choose(position: BoardPosition, seat: Int, level: AiDifficulty, random: Random, cancel: () -> Unit): Int? {
        val start = position.rules as RoundPosition
        if (position.winner != null) return null
        val options = start.choices(seat)
        if (level == AiDifficulty.EASY) return options.randomOrNull(random)
        val other = 3 - seat
        val hard = level == AiDifficulty.HARD
        val habit = if (hard && start is DuelPosition) position.moves.takeLast(6).map { RoundPosition.action(it, other) }
            else emptyList()

        fun score(p: RoundPosition): Int {
            p.winner?.let { return when (it) { seat -> 1000; other -> -1000; else -> 0 } }
            return when (p) {
                is IcePosition -> {
                    val space = p.exits(seat) - p.exits(other)
                    if (hard) space * 20 + p.reachable(seat) - p.reachable(other) else space * 20
                }
                is DuelPosition -> {
                    val a = p.fighter(seat)
                    val b = p.fighter(other)
                    (a.hp - b.hp) * 60 + (a.energy - b.energy) * 9
                }
            }
        }

        fun value(p: RoundPosition, move: Int, depth: Int): Int {
            cancel()
            var total = 0
            var weights = 0
            var worst = Int.MAX_VALUE
            for (response in p.choices(other)) {
                val child = if (seat == 1) p.resolve(move, response) else p.resolve(response, move)
                val weight = 2 + habit.count { it == response } * 3
                val utility = if (depth == 1 || child.winner != null) score(child)
                    else child.choices(seat).maxOf { value(child, it, depth - 1) }
                total += utility * weight
                weights += weight
                worst = minOf(worst, utility)
            }
            val mean = total / weights
            return if (p is IcePosition) (mean + worst) / 2 else (3 * mean + worst) / 4
        }

        val scores = options.associateWith { value(start, it, if (hard) 2 else 1) }
        val best = scores.values.max()
        // Mix near-equivalent attacks and defenses rather than always leading with the same move.
        val margin = if (start is DuelPosition && hard) 7 else 0
        return scores.filterValues { it >= best - margin }.keys.random(random)
    }

    private fun IcePosition.reachable(side: Int): Int {
        val seen = BooleanArray(49)
        val queue = IntArray(49)
        queue[0] = cell(side)
        seen[queue[0]] = true
        var count = 1
        var i = 0
        while (i < count) {
            val at = queue[i++]
            for (to in IcePosition.adjacent[at]) if (!seen[to] && board[to] == 0) {
                seen[to] = true
                queue[count++] = to
            }
        }
        return count
    }
}
