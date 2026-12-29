package org.boardgames.prototype

import java.util.Collections
import kotlin.math.abs
import kotlin.random.Random

internal object MinesRules {
    const val UNKNOWN = -1
    const val MINE = 9
    const val TOTAL = 11
    private val neighbors = List(64) { i ->
        (0..63).filter { j -> i != j && abs(i / 8 - j / 8) <= 1 && abs(i % 8 - j % 8) <= 1 }
    }
    fun deal(random: Random): List<Int> = layout((0..63).shuffled(random).take(TOTAL).toSet())
    fun layout(mines: Set<Int>): List<Int> {
        require(mines.size == TOTAL && mines.all { it in 0..63 })
        return List(64) { i -> if (i in mines) MINE else neighbors[i].count { it in mines } }
    }

    /** One bit per still covered cell. Both colors' flags count towards every adjacent clue. */
    data class Clue(val cells: Long, val count: Int) {
        val size get() = java.lang.Long.bitCount(cells)
    }
    fun clues(board: List<Int>): List<Clue> = buildList {
        var covered = 0L
        var left = TOTAL
        for ((i, value) in board.withIndex()) when {
            value == UNKNOWN -> covered = covered or (1L shl i)
            value >= MINE -> left--
            else -> {
                var cells = 0L
                var count = value
                for (j in neighbors[i]) {
                    if (board[j] == UNKNOWN) cells = cells or (1L shl j)
                    if (board[j] >= MINE) count--
                }
                add(Clue(cells, count))
            }
        }
        add(Clue(covered, left))
    }

    /** Replay needs an actual witness, not just the pairwise deductions used by the AI.
     * Each clue is an exact sum; the final one covers every remaining square. Squares
     * in exactly the same clues are interchangeable, so branch on their count, not order. */
    fun feasible(board: List<Int>): Boolean {
        val constraints = clues(board)
        val total = constraints.last()
        fun solve(unknown: Long, mines: Long): Boolean {
            var open = unknown
            var flags = mines
            while (true) {
                var forced = 0L
                var safe = 0L
                var tight = 0L
                var smallest = 9
                for (clue in constraints) {
                    val cells = clue.cells and open
                    val size = java.lang.Long.bitCount(cells)
                    val need = clue.count - java.lang.Long.bitCount(clue.cells and flags)
                    if (need !in 0..size) return false
                    when {
                        need == 0 -> safe = safe or cells
                        need == size -> forced = forced or cells
                        clue !== total && size < smallest -> { tight = cells; smallest = size }
                    }
                }
                if (forced and safe != 0L) return false
                if (forced or safe != 0L) {
                    flags = flags or forced
                    open = open and (forced or safe).inv()
                    continue
                }
                // Only the total remains; any subset of that size is a witness.
                if (tight == 0L) return true
                val pivot = tight and -tight
                var group = tight
                for (clue in constraints) {
                    group = group and if (clue.cells and pivot != 0L) clue.cells else clue.cells.inv()
                }
                val rest = open xor group
                var subset = 0L
                while (true) {
                    if (solve(rest, flags or subset)) return true
                    if (subset == group) return false
                    val unused = group xor subset
                    subset = subset or (unused and -unused)
                }
            }
        }
        return solve(total.cells, 0L)
    }

    // Split overlapping neighborhoods at their intersection. Tight bounds can determine
    // a difference even when neither individual number identifies a mine.
    fun combine(input: List<Clue>): List<Clue>? {
        val counts = linkedMapOf<Long, Int>()
        fun include(mask: Long, n: Int): Boolean {
            if (n !in 0..java.lang.Long.bitCount(mask)) return false
            if (mask == 0L) return true
            val existing = counts[mask]
            if (existing != null) return existing == n
            if (counts.size < 128) counts[mask] = n
            return true
        }
        for (c in input) if (!include(c.cells, c.count)) return null
        do {
            val list = counts.map { Clue(it.key, it.value) }
            for (i in list.indices) for (j in 0 until i) {
                val a = list[i]
                val b = list[j]
                val both = a.cells and b.cells
                if (both == 0L) continue
                val size = java.lang.Long.bitCount(both)
                val min = maxOf(0, a.count - (a.size - size), b.count - (b.size - size))
                val max = minOf(size, a.count, b.count)
                if (min > max) return null
                if (min == max && (!include(both, min) || !include(a.cells xor both, a.count - min) ||
                        !include(b.cells xor both, b.count - min))) return null
            }
        } while (counts.size != list.size)
        return counts.map { Clue(it.key, it.value) }
    }
}

/** -1 unknown, 0..8 safe, 9/10 a mine claimed by seat 1/2. */
internal class MinesPosition private constructor(
    override val board: List<Int>, override val turn: Int, override val winner: Int?,
) : TurnPosition {
    fun score(side: Int) = board.count { it == MinesRules.MINE + side - 1 }
    override val legalMoves by lazy {
        if (winner != null) emptySet() else board.indices.filterTo(linkedSetOf()) { board[it] == MinesRules.UNKNOWN }
    }
    override fun play(move: Int): MinesPosition? {
        val cell = Reveal.cell(move)
        val value = Reveal.value(move)
        if (cell !in legalMoves || value !in 0..MinesRules.MINE) return null
        val hit = value == MinesRules.MINE
        val next = board.toMutableList()
        next[cell] = if (hit) value + turn - 1 else value
        if (!MinesRules.feasible(next)) return null
        return MinesPosition(Collections.unmodifiableList(next), if (hit) turn else 3 - turn,
            turn.takeIf { hit && score(turn) == 5 })
    }
    companion object { fun initial() = MinesPosition(List(64) { MinesRules.UNKNOWN }, 1, null) }
}
