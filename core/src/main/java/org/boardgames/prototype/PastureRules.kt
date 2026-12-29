package org.boardgames.prototype

import kotlin.math.abs

internal object PastureRules {
    const val ROCK = 24
    const val LIMIT = 200
    private fun distance(a: Int, b: Int) = maxOf(abs(a % 7 - b % 7), abs(a / 7 - b / 7))
    private fun ring(radius: Int) = Array(49) { cell -> (0..48).filter { distance(it, cell) == radius } }
    val neighbors = ring(1)
    private val distant = ring(2)
    val range = Array(49) { neighbors[it] + distant[it] }
    fun encode(from: Int, to: Int) = from * 49 + to
    fun from(move: Int) = move / 49
    fun to(move: Int) = move % 49
    fun jumps(move: Int) = distance(from(move), to(move)) == 2
}

internal enum class PastureEnd(val label: String) {
    ELIMINATED("一方羊群清零"), BLOCKED("双方无路可走"), REPETITION("同一局面第三次出现"), LIMIT("满 200 手")
}

internal data class PasturePosition(
    override val board: List<Int> = List(49) { when (it) { 6, 42 -> 1; 0, 48 -> 2; PastureRules.ROCK -> -1; else -> 0 } },
    override val turn: Int = 1,
    val ply: Int = 0,
    val passed: Int? = null,
    val end: PastureEnd? = null,
    private val history: List<Pair<Int, List<Int>>> = emptyList(),
) : TurnPosition {
    fun count(side: Int) = board.count { it == side }
    override val winner = if (end == null) null else higherScore(count(1), count(2))
    val reason get() = end?.let { "${it.label}，红方 ${count(1)} 只，蓝方 ${count(2)} 只。" }

    override val legalMoves: Set<Int> by lazy {
        buildSet {
            if (end != null) return@buildSet
            for (from in board.indices) if (board[from] == turn) {
                for (to in PastureRules.range[from]) if (board[to] == 0) add(PastureRules.encode(from, to))
            }
        }
    }

    fun converts(to: Int) = PastureRules.neighbors[to].filter { board[it] == 3 - turn }
    fun gain(move: Int) = 2 * converts(PastureRules.to(move)).size + if (PastureRules.jumps(move)) 0 else 1

    override fun play(move: Int): PasturePosition? {
        if (move !in legalMoves) return null
        val from = PastureRules.from(move)
        val to = PastureRules.to(move)
        val jump = PastureRules.jumps(move)
        val next = board.toMutableList()
        if (jump) next[from] = 0
        next[to] = turn
        for (cell in converts(to)) next[cell] = turn
        fun mobile(side: Int) = next.indices.any { i -> next[i] == side && PastureRules.range[i].any { next[it] == 0 } }
        val other = 3 - turn
        val nextSide = if (mobile(other)) other else turn
        // A birth increases occupancy permanently, so only jumps can repeat a position.
        val previous = if (jump) history + (turn to board) else emptyList()
        val finish = when {
            other !in next -> PastureEnd.ELIMINATED
            nextSide == turn && !mobile(turn) -> PastureEnd.BLOCKED
            previous.count { it.first == nextSide && it.second == next } >= 2 -> PastureEnd.REPETITION
            ply + 1 == PastureRules.LIMIT -> PastureEnd.LIMIT
            else -> null
        }
        return PasturePosition(next, nextSide, ply + 1, other.takeIf { nextSide == turn && finish == null }, finish, previous)
    }
}
