package org.boardgames.prototype

import kotlin.math.abs

/** Alpha-beta over the same moves and outcomes as local and remote play. */
internal class BoardSearch(
    private val side: Int,
    private val checkCancelled: () -> Unit,
    private val orderedMoves: (BoardPosition) -> List<Int>,
    private val evaluate: (BoardPosition) -> Int,
    nodeBudget: Int? = null,
    cachePositions: Boolean = false,
    private val tacticalMoves: ((BoardPosition) -> List<Int>)? = null,
    private val tacticalPlies: Int = 0,
) {
    private companion object {
        const val MATE = 1_000_000
        const val INF = Int.MAX_VALUE
    }

    private object SearchLimit : RuntimeException(null, null, false, false)
    private enum class Bound { EXACT, LOWER, UPPER }
    private data class Key(val layout: Any, val turn: Int)
    private data class Entry(val depth: Int, val score: Int, val bound: Bound, val move: Int)

    // These games have no history-dependent outcomes, and the occupied cell count fixes ply.
    private val cache = if (cachePositions) HashMap<Key, Entry>() else null
    private var remaining = nodeBudget

    fun choose(position: BoardPosition, depth: Int, moves: List<Int> = orderedMoves(position)): Int? {
        var choice = moves.firstOrNull() ?: return null
        val depths = if (remaining == null) depth..depth else 1..depth
        for (horizon in depths) {
            var best = -INF
            var candidate = choice
            try {
                for (move in preferredFirst(moves, choice)) {
                    val score = search(play(position, move), horizon - 1, 1, best, INF)
                    if (score > best) {
                        best = score
                        candidate = move
                    }
                }
            } catch (_: SearchLimit) {
                // Do not compare partially searched root alternatives.
                break
            }
            choice = candidate
            if (abs(best) >= MATE - position.game.maxMoves) break
        }
        return choice
    }

    private fun search(position: BoardPosition, depth: Int, ply: Int, alpha: Int, beta: Int): Int {
        terminal(position, ply)?.let { return it }
        if (depth == 0) return quiet(position, tacticalPlies, ply, alpha, beta)
        val key = cache?.let {
            val layout = if (position.game == BoardGame.REVERSI) position.reversiBoard else position.board
            Key(layout, position.turn)
        }
        val cached = key?.let { cache[it] }
        if (cached != null && cached.depth >= depth) {
            when (cached.bound) {
                Bound.EXACT -> return cached.score
                Bound.LOWER -> if (cached.score >= beta) return cached.score
                Bound.UPPER -> if (cached.score <= alpha) return cached.score
            }
        }
        // Reversi can leave the same side to move when the other side has to pass.
        val maximizing = position.turn == side
        val moves = preferredFirst(orderedMoves(position), cached?.move)
        var bestMove = moves.first()
        var best = if (maximizing) -INF else INF
        var low = alpha
        var high = beta
        for (move in moves) {
            val score = search(play(position, move), depth - 1, ply + 1, low, high)
            if (if (maximizing) score > best else score < best) {
                best = score
                bestMove = move
            }
            if (maximizing) low = maxOf(low, best) else high = minOf(high, best)
            if (low >= high) break
        }
        if (key != null && (cached == null || depth >= cached.depth)) {
            val bound = when {
                best <= alpha -> Bound.UPPER
                best >= beta -> Bound.LOWER
                else -> Bound.EXACT
            }
            cache[key] = Entry(depth, best, bound, bestMove)
        }
        return best
    }

    private fun quiet(position: BoardPosition, depth: Int, ply: Int, alpha: Int, beta: Int): Int {
        if (depth == 0 || tacticalMoves == null) return evaluate(position)
        val maximizing = position.turn == side
        // Outside check, static evaluation is the baseline if no capture improves it.
        // In check, standing still is illegal, so search all evasions instead.
        var best = if (!position.inCheck) evaluate(position) else if (maximizing) -INF else INF
        var low = if (maximizing) maxOf(alpha, best) else alpha
        var high = if (maximizing) beta else minOf(beta, best)
        if (low >= high) return best
        for (move in tacticalMoves.invoke(position)) {
            val next = play(position, move)
            val score = terminal(next, ply + 1) ?: quiet(next, depth - 1, ply + 1, low, high)
            if (maximizing) {
                best = maxOf(best, score)
                low = maxOf(low, best)
            } else {
                best = minOf(best, score)
                high = minOf(high, best)
            }
            if (low >= high) break
        }
        return best
    }

    private fun terminal(position: BoardPosition, ply: Int): Int? = when (position.winner) {
        null -> null
        0 -> 0
        side -> MATE - ply
        else -> ply - MATE
    }

    private fun play(position: BoardPosition, move: Int): BoardPosition {
        checkCancelled()
        remaining?.let {
            if (it == 0) throw SearchLimit
            remaining = it - 1
        }
        return checkNotNull(position.play(position.turn, move))
    }

    private fun preferredFirst(moves: List<Int>, preferred: Int?): List<Int> =
        if (preferred == null || moves.firstOrNull() == preferred || preferred !in moves) moves
        else listOf(preferred) + moves.filter { it != preferred }
}
