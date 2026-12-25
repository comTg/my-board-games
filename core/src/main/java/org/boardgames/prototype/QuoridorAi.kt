package org.boardgames.prototype

import kotlin.random.Random

internal object QuoridorAi {
    private const val WIN = 10_000
    private const val HARD_BUDGET = 3_000
    private const val HARD_MAX_DEPTH = 4

    fun choose(
        position: QuoridorPosition,
        difficulty: AiDifficulty,
        random: Random,
        checkCancelled: () -> Unit,
    ): Int? {
        checkCancelled()
        if (position.winner != null) return null
        if (difficulty == AiDifficulty.EASY) return easy(position, random, checkCancelled)
        val root = ordered(position, checkCancelled)
        val fallback = root.firstOrNull() ?: return null
        if (difficulty == AiDifficulty.NORMAL || fallback.score >= WIN - 1) return fallback.move
        return Search(checkCancelled).choose(root, position.hasGoalMove(3 - position.turn))
    }

    private fun easy(position: QuoridorPosition, random: Random, checkCancelled: () -> Unit): Int? {
        val side = position.turn
        if (position.stock[side - 1] > 0 && random.nextInt(8) == 0) {
            val walls = QuoridorRules.wallMoves.shuffled(random)
            for (wall in walls) {
                checkCancelled()
                if (position.wallError(wall) == null) return wall
            }
        }
        val now = position.distance(side)
        val weighted = position.pawnMoves(side).map { move ->
            checkCancelled()
            val after = checkNotNull(position.play(move))
            move to if (after.winner == side) 24 else when {
                after.distance(side) < now -> 8
                after.distance(side) == now -> 3
                else -> 1
            }
        }
        var pick = if (weighted.isEmpty()) return null else random.nextInt(weighted.sumOf { it.second })
        for ((move, weight) in weighted) {
            if (pick < weight) return move
            pick -= weight
        }
        return null
    }

    private data class Choice(val move: Int, val after: QuoridorPosition, val score: Int)

    /** Scores all pawn moves and walls able to change a route, or all walls when a goal must be stopped. */
    private fun ordered(position: QuoridorPosition, visit: () -> Unit): List<Choice> {
        val side = position.turn
        val opponent = 3 - side
        val pawns = position.pawnMoves(side)
        pawns.firstOrNull { QuoridorRules.isGoal(it, side) }?.let {
            return listOf(Choice(it, checkNotNull(position.play(it)), WIN - 1))
        }
        val threatened = position.hasGoalMove(opponent)
        val choices = mutableListOf<Choice>()
        fun tryMove(move: Int) {
            visit()
            val after = position.play(move) ?: return
            val score = when {
                after.winner == 0 -> 0
                after.hasGoalMove(opponent) -> -WIN + 2
                else -> evaluate(after, side) - if (QuoridorRules.isWall(move)) 3 else 0
            }
            choices.add(Choice(move, after, score))
        }
        pawns.forEach(::tryMove)
        if (position.stock[side - 1] > 0) {
            // A pawn move can itself give the opponent a winning jump. If every pawn move
            // does so, a wall may be a safe waiting move even if it changes neither route.
            val needDefense = threatened || choices.all { it.score <= -WIN + 2 }
            for (move in QuoridorRules.wallMoves) {
                if (needDefense || position.touchesShortestPath(move)) tryMove(move)
            }
        }
        return choices.sortedByDescending { it.score }
    }

    private fun evaluate(position: QuoridorPosition, side: Int): Int {
        val other = 3 - side
        val mine = position.distance(side)
        val theirs = position.distance(other)
        return 16 * (theirs - mine) + 3 * (position.stock[side - 1] - position.stock[other - 1])
    }

    private fun shortlist(choices: List<Choice>, threatened: Boolean, wallLimit: Int): List<Choice> {
        // Defensive moves must not compete for the usual wall shortlist. All losing replies are equivalent.
        if (threatened) return choices.filter { it.score > -WIN + 2 }.ifEmpty { choices.take(1) }
        var walls = 0
        return choices.filter { !QuoridorRules.isWall(it.move) || walls++ < wallLimit }
    }

    private object Exhausted : RuntimeException(null, null, false, false)

    private class Search(private val checkCancelled: () -> Unit) {
        private var budget = HARD_BUDGET

        private fun visit() {
            checkCancelled()
            if (budget-- <= 0) throw Exhausted
        }

        fun choose(ordered: List<Choice>, threatened: Boolean): Int {
            var frontier = shortlist(ordered, threatened, wallLimit = 8)
            var fallback = frontier.first().move
            try {
                for (depth in 2..HARD_MAX_DEPTH) {
                    var alpha = -WIN
                    var best = frontier.first()
                    for (choice in frontier) {
                        val score = -negamax(choice.after, depth - 1, 1, -WIN, -alpha)
                        if (score > alpha) {
                            alpha = score
                            best = choice
                        }
                    }
                    fallback = best.move
                    if (alpha >= WIN - depth) break
                    frontier = listOf(best) + frontier.filter { it != best }
                }
            } catch (_: Exhausted) {
                // An incomplete layer cannot displace the normal choice or last fully searched result.
            }
            return fallback
        }

        private fun negamax(position: QuoridorPosition, depth: Int, ply: Int, lower: Int, upper: Int): Int {
            visit()
            val side = position.turn
            when (position.winner) {
                side -> return WIN - ply
                3 - side -> return -WIN + ply
                0 -> return 0
            }
            if (position.hasGoalMove(side)) return WIN - ply - 1
            if (depth == 0) return evaluate(position, side)
            val moves = shortlist(ordered(position, ::visit), position.hasGoalMove(3 - side), wallLimit = 5)
            var best = -WIN
            var alpha = lower
            for (choice in moves) {
                val score = -negamax(choice.after, depth - 1, ply + 1, -upper, -alpha)
                if (score > best) best = score
                if (best >= upper) break
                if (best > alpha) alpha = best
            }
            return best
        }
    }
}
