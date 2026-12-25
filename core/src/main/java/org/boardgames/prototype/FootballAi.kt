package org.boardgames.prototype

import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random

/**
 * Picks a command from the public position alone: the signature has no access to the player's
 * draft, so the AI can never read a hidden choice.
 */
internal object FootballAi {
    private const val WIN = 1_000_000
    private const val ROUND_MARGIN = 1_000
    private const val MAX_CANDIDATES = 8
    private const val NODE_BUDGET = 20_000
    private const val TIE_RATIO = 0.03
    private const val TIE_LIMIT = 60.0
    private val COLS = FootballRules.COLS

    private object SearchLimit : RuntimeException(null, null, false, false)

    private class Budget(private var remaining: Int, private val checkCancelled: () -> Unit) {
        fun tick() {
            checkCancelled()
            if (remaining-- <= 0) throw SearchLimit
        }
    }

    fun choose(
        state: FootballPosition,
        side: Int,
        difficulty: AiDifficulty,
        random: Random = Random.Default,
        checkCancelled: () -> Unit = {},
    ): FootballCommand? {
        checkCancelled()
        if (state.winner != null) return null
        val mine = candidates(state, side)
        if (mine.isEmpty()) return null
        if (difficulty == AiDifficulty.EASY) {
            val weights = mine.map { easyWeight(state, side, it) }
            return weightedRandom(mine, weights, random)
        }
        val depths = if (difficulty == AiDifficulty.HARD && hot(state)) listOf(2, 1) else listOf(1)
        for (depth in depths) {
            val budget = Budget(NODE_BUDGET, checkCancelled)
            val scored = mutableListOf<Pair<FootballCommand, Double>>()
            try {
                for (command in mine) scored += command to value(state, side, command, depth, budget)
            } catch (_: SearchLimit) {
                // Only candidates that finished the whole search are comparable.
                if (scored.isEmpty()) continue
            }
            if (scored.isNotEmpty()) return pickBest(scored, random)
        }
        return mine.random(random)
    }

    /** One joint round: our command against every reply, weighted by how likely the reply is. */
    private fun value(
        state: FootballPosition,
        side: Int,
        command: FootballCommand,
        depth: Int,
        budget: Budget,
    ): Double {
        val foe = FootballRules.other(side)
        val replies = candidates(state, foe)
        val live = liveShotCells(state, state.holder)
        var sum = 0.0
        var total = 0.0
        var worst = Double.POSITIVE_INFINITY
        for (reply in replies) {
            val outcome = resolve(state, side, command, reply) ?: continue
            budget.tick()
            val next = outcome.next
            val score = if (depth <= 1) {
                evaluate(next, side).toDouble()
            } else {
                joint(next, side, depth - 1, budget)
            }
            val weight = prior(state, foe, reply, live)
            sum += weight * score
            total += weight
            if (score < worst) worst = score
        }
        if (total == 0.0) return evaluate(state, side).toDouble()
        return 0.7 * (sum / total) + 0.3 * worst
    }

    private fun joint(state: FootballPosition, side: Int, depth: Int, budget: Budget): Double {
        if (state.winner != null) return evaluate(state, side).toDouble()
        val mine = candidates(state, side)
        if (mine.isEmpty()) return evaluate(state, side).toDouble()
        var best = Double.NEGATIVE_INFINITY
        for (command in mine) {
            val score = value(state, side, command, depth, budget)
            if (score > best) best = score
        }
        return best
    }

    private fun resolve(
        state: FootballPosition,
        side: Int,
        mine: FootballCommand,
        theirs: FootballCommand,
    ): FootballOutcome? =
        if (side == 1) FootballRules.resolve(state, mine, theirs)
        else FootballRules.resolve(state, theirs, mine)

    private fun evaluate(state: FootballPosition, side: Int): Int {
        val winner = state.winner
        if (winner != null) {
            if (winner == 0) return 0
            val settled = state.rounds.size / 2 * ROUND_MARGIN
            return if (winner == side) WIN - settled else settled - WIN
        }
        val foe = FootballRules.other(side)
        val holder = state.holder
        val cell = state.cell(holder)
        val dir = FootballRules.dir(holder)
        val mine = holder == side
        val reach = if (FootballRules.inZone(cell, dir)) 25 else -22 * distanceToZone(cell, dir)
        var score = (state.score(side) - state.score(foe)) * 1000
        score += if (mine) 40 + reach else -40 - reach
        if (state.cooldown(side)) score -= 18
        return score
    }

    /** Prunes to the most relevant commands; every shot is kept, so an open goal is never dropped. */
    private fun candidates(state: FootballPosition, side: Int): List<FootballCommand> {
        val all = FootballRules.commands(state, side)
        if (all.size <= MAX_CANDIDATES) return all
        val live = liveShotCells(state, state.holder)
        return all.sortedByDescending { priority(state, side, it, live) }.take(MAX_CANDIDATES)
    }

    private fun priority(state: FootballPosition, side: Int, command: FootballCommand, live: Set<Int>): Int {
        val holder = state.holder
        return when (command.kind) {
            FootballKind.SHOOT -> 100
            FootballKind.GUARD -> 30
            FootballKind.MOVE -> {
                val cell = state.cell(side)
                val forward = (command.cell % COLS - cell % COLS) * FootballRules.dir(side)
                20 + (if (forward > 0) 10 else 0) + (if (command.cell in live) 40 else 0)
            }
            FootballKind.TACKLE -> 40 + (if (command.cell == state.cell(holder)) 20 else 0)
            FootballKind.BLOCK -> 30 + (if (command.cell in live) 40 else 0)
        }
    }

    /** How likely the opponent is to send this command, judged only from the public position. */
    private fun prior(state: FootballPosition, side: Int, command: FootballCommand, live: Set<Int>): Double {
        val cell = state.cell(side)
        return when (command.kind) {
            FootballKind.SHOOT -> 6.0
            FootballKind.GUARD -> 2.0
            FootballKind.MOVE -> if (advances(cell, command.cell, side)) 3.0 else 1.0
            FootballKind.TACKLE -> if (command.cell == state.cell(FootballRules.other(side))) 4.0 else 2.0
            FootballKind.BLOCK -> if (command.cell in live) 4.0 else 1.0
        }
    }

    private fun easyWeight(state: FootballPosition, side: Int, command: FootballCommand): Int = when (command.kind) {
        FootballKind.SHOOT -> 4
        FootballKind.MOVE -> if (advances(state.cell(side), command.cell, side)) 3 else 1
        else -> 1
    }

    /** Cells a shot could travel through this round, from where the holder stands or can step to. */
    private fun liveShotCells(state: FootballPosition, holder: Int): Set<Int> {
        if (state.winner != null) return emptySet()
        val dir = FootballRules.dir(holder)
        val origin = state.cell(holder)
        val starts = buildList {
            if (FootballRules.inZone(origin, dir)) add(origin)
            FootballRules.legal(state, holder).move
                .filter { FootballRules.inZone(it, dir) }
                .forEach { add(it) }
        }
        return starts
            .flatMap { start -> FootballRules.GOAL_ROWS.flatMap { FootballRules.shotPath(start, it, dir) } }
            .toSet()
    }

    private fun advances(from: Int, to: Int, side: Int) =
        (to % COLS - from % COLS) * FootballRules.dir(side) > 0

    private fun distanceToZone(cell: Int, dir: Int): Int {
        val column = cell % COLS
        return if (dir > 0) max(0, COLS - 2 - column) else max(0, column - 1)
    }

    /** Close to a goal, near three goals, or near the round limit is where depth pays off. */
    private fun hot(state: FootballPosition): Boolean {
        val holder = state.holder
        val cell = state.cell(holder)
        return distanceToZone(cell, FootballRules.dir(holder)) <= 2 ||
            state.score1 >= FootballRules.GOALS_TO_WIN - 1 ||
            state.score2 >= FootballRules.GOALS_TO_WIN - 1 ||
            state.round >= FootballRules.MAX_ROUNDS - 3
    }

    private fun pickBest(scored: List<Pair<FootballCommand, Double>>, random: Random): FootballCommand {
        val best = scored.maxOf { it.second }
        // A winning line one round later must not count as tied with winning now.
        val tolerance = minOf(abs(best) * TIE_RATIO, TIE_LIMIT) + 1.0
        return scored.filter { it.second >= best - tolerance }.random(random).first
    }

    private fun weightedRandom(commands: List<FootballCommand>, weights: List<Int>, random: Random): FootballCommand {
        var roll = random.nextInt(weights.sum())
        for (index in commands.indices) {
            roll -= weights[index]
            if (roll < 0) return commands[index]
        }
        return commands.last()
    }
}
