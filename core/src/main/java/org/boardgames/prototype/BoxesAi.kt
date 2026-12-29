package org.boardgames.prototype

import java.lang.Long.bitCount
import java.lang.Long.numberOfTrailingZeros
import kotlin.random.Random

internal object BoxesAi {
    private const val EXACT_LIMIT = 13 // At most 2^13 distinct remaining-edge masks.
    private const val BUDGET = 9_000
    private const val BOX_VALUE = 16

    fun choose(position: BoxesPosition, difficulty: AiDifficulty, random: Random, checkCancelled: () -> Unit): Int? {
        checkCancelled()
        if (position.winner != null) return null
        val moves = position.legalMoves.shuffled(random)
        if (difficulty == AiDifficulty.EASY || moves.size <= 1) return moves.firstOrNull()
        val empty = moves.fold(0L) { mask, move -> mask or BoxesRules.bit(move) }
        val normal = moves.maxBy { priority(empty, it) }
        return if (difficulty == AiDifficulty.NORMAL) normal
        else Search(checkCancelled).choose(empty, moves, normal)
    }

    private fun gain(empty: Long, move: Int): Int {
        val bit = BoxesRules.bit(move)
        return BoxesRules.edgeCells[move].count { BoxesRules.cellMasks[it] and empty == bit }
    }

    private fun priority(empty: Long, move: Int): Int {
        val scored = gain(empty, move)
        if (scored > 0) return 10 + scored
        // A cell with two empty edges will have a one-edge capture after this move.
        return -BoxesRules.edgeCells[move].count { bitCount(BoxesRules.cellMasks[it] and empty) == 2 }
    }

    private fun edges(mask: Long): List<Int> = buildList {
        var rest = mask
        while (rest != 0L) {
            add(numberOfTrailingZeros(rest))
            rest = rest and (rest - 1)
        }
    }

    /** Follow all currently exposed chains, including a shared edge that closes two cells. */
    private fun harvest(empty: Long): Int {
        var rest = empty
        var score = 0
        while (rest != 0L) {
            var captures = 0L
            for (mask in BoxesRules.cellMasks) {
                val open = mask and rest
                if (open != 0L && open and (open - 1) == 0L) captures = captures or open
            }
            if (captures == 0L) break
            while (captures != 0L) {
                val move = numberOfTrailingZeros(captures)
                score += gain(rest, move)
                rest = rest xor BoxesRules.bit(move)
                captures = captures and (captures - 1)
            }
        }
        return score
    }

    private object Exhausted : RuntimeException(null, null, false, false)

    private class Search(private val checkCancelled: () -> Unit) {
        private var remaining = BUDGET
        private val solved = HashMap<Long, Int>()
        private val chains = HashMap<String, Int>()

        private fun visit() {
            checkCancelled()
            if (remaining-- <= 0) throw Exhausted
        }

        fun choose(empty: Long, moves: List<Int>, fallback: Int): Int {
            var best = fallback
            try {
                val chainEndgame = BoxesRules.cellMasks.all { bitCount(it and empty) <= 2 }
                if (moves.size <= EXACT_LIMIT || chainEndgame) {
                    return moves.maxBy { move ->
                        val scored = gain(empty, move)
                        val rest = empty xor BoxesRules.bit(move)
                        val next = exact(rest, canonical = moves.size > EXACT_LIMIT)
                        if (scored == 0) -next else scored + next
                    }
                }
                var order = moves.sortedByDescending { orderScore(empty, it) }
                // Look ahead from every root move; only narrow the interior of early searches.
                for (depth in 2..4) {
                    var alpha = -1_000
                    var choice = order.first()
                    for (move in order) {
                        val score = line(empty, move, depth, alpha, 1_000)
                        if (score > alpha) {
                            alpha = score
                            choice = move
                        }
                    }
                    best = choice
                    order = listOf(best) + order.filter { it != best }
                }
            } catch (_: Exhausted) {
                // A partial layer never displaces a fully searched decision.
            }
            return best
        }

        // Future box differential for the mover depends only on the remaining edges.
        // Scoring preserves the turn. Non-scoring reverses it, including deliberate handouts.
        private fun exact(empty: Long, canonical: Boolean): Int {
            if (empty == 0L) return 0
            val key = if (canonical) componentKey(empty) else null
            (if (key == null) solved[empty] else chains[key])?.let { return it }
            visit()
            val value = edges(empty).maxOf { move ->
                val scored = gain(empty, move)
                val next = exact(empty xor BoxesRules.bit(move), canonical)
                if (scored == 0) -next else scored + next
            }
            if (key == null) solved[empty] = value else chains[key] = value
            return value
        }

        // With <=2 open edges per cell, each component is a path or a loop. Only its size
        // and boundary exits matter, not its location. A loop has no exits and n internal edges;
        // a path has n-1 internal edges and 0, 1 or 2 exits. The key includes both counts.
        private fun componentKey(empty: Long): String {
            var remaining = empty
            val parts = mutableListOf<Char>()
            while (remaining != 0L) {
                var pending = remaining and -remaining
                var seenCells = 0
                var size = 0
                var exits = 0
                var links = 0
                while (pending != 0L) {
                    val move = numberOfTrailingZeros(pending)
                    val bit = BoxesRules.bit(move)
                    remaining = remaining xor bit
                    pending = pending xor bit
                    val adjacent = BoxesRules.edgeCells[move]
                    if (adjacent.size == 1) exits++ else links++
                    for (cell in adjacent) {
                        val cellBit = 1 shl cell
                        if (seenCells and cellBit != 0) continue
                        seenCells = seenCells or cellBit
                        size++
                        pending = pending or (BoxesRules.cellMasks[cell] and remaining)
                    }
                }
                parts.add((4 * size + if (links == size) 3 else exits).toChar())
            }
            return parts.sorted().joinToString("")
        }

        private fun orderScore(empty: Long, move: Int): Int {
            val priority = priority(empty, move)
            return if (priority >= 0) BOX_VALUE * priority
                else priority - BOX_VALUE * harvest(empty xor BoxesRules.bit(move))
        }

        private fun line(empty: Long, move: Int, depth: Int, alpha: Int, beta: Int): Int {
            val scored = BOX_VALUE * gain(empty, move)
            val rest = empty xor BoxesRules.bit(move)
            return if (scored == 0) -probe(rest, depth - 1, -beta, -alpha)
            else scored + probe(rest, depth - 1, alpha - scored, beta - scored)
        }

        private fun probe(empty: Long, depth: Int, low: Int, high: Int): Int {
            visit()
            if (empty == 0L) return 0
            if (depth == 0) return BOX_VALUE * harvest(empty)
            var alpha = low
            var best = Int.MIN_VALUE
            val ordered = edges(empty).sortedByDescending { orderScore(empty, it) }
            // Search all captures and keep non-captures available even when a chain is open.
            val options = ordered.take(7) + ordered.drop(7).filter { gain(empty, it) > 0 }
            for (move in options) {
                val score = line(empty, move, depth, alpha, high)
                best = maxOf(best, score)
                alpha = maxOf(alpha, score)
                if (alpha >= high) break
            }
            return best
        }
    }
}
