package org.boardgames.prototype

import java.util.Collections

internal object KalahRules {
    const val MOVE_LIMIT = 512
    private const val CELLS = 14
    private const val SEEDS = 48

    fun pits(side: Int): IntRange = if (side == 1) 0..5 else 7..12
    fun store(side: Int): Int = if (side == 1) 6 else 13

    /** Returns the final drop; the opponent's store never consumes a seed. */
    fun sow(start: Int, seeds: Int, side: Int, drop: (Int) -> Unit): Int {
        val skip = store(3 - side)
        var pit = start
        repeat(seeds) {
            pit = (pit + 1) % CELLS
            if (pit == skip) pit = (pit + 1) % CELLS
            drop(pit)
        }
        return pit
    }

    fun validSetup(board: List<Int>, turn: Int, moveCount: Int): Boolean =
        board.size == CELLS && board.all { it in 0..SEEDS } && board.sum() == SEEDS &&
            turn in 1..2 && moveCount in 0 until MOVE_LIMIT &&
            (1..2).all { side -> pits(side).any { board[it] > 0 } }
}

/** Sowing order: red pits, red store, blue pits, blue store. */
@ConsistentCopyVisibility
internal data class KalahPosition private constructor(
    override val board: List<Int>,
    override val turn: Int,
    override val winner: Int? = null,
    val moveCount: Int = 0,
    val lastLanding: Int? = null,
    val lastCaptured: Int = 0,
    val lastSown: Int = 0,
    val endedByMoveLimit: Boolean = false,
) : TurnPosition {
    override val legalMoves: Set<Int> get() = if (winner != null) emptySet()
        else Collections.unmodifiableSet(KalahRules.pits(turn).filterTo(linkedSetOf()) { board[it] > 0 })

    override fun play(move: Int): KalahPosition? {
        val own = KalahRules.pits(turn)
        if (winner != null || move !in own || board[move] == 0) return null
        val opponent = 3 - turn
        val home = KalahRules.store(turn)
        val next = board.toMutableList()
        next[move] = 0
        val landing = KalahRules.sow(move, board[move], turn) { next[it]++ }
        val opposite = 12 - landing
        // A count of one means it was empty before the last drop, even after a lap.
        val captured = if (landing in own && next[landing] == 1 && next[opposite] > 0) {
            (next[opposite] + 1).also {
                next[home] += it
                next[landing] = 0
                next[opposite] = 0
            }
        } else 0

        val red = KalahRules.pits(1).sumOf { next[it] }
        val blue = KalahRules.pits(2).sumOf { next[it] }
        val clear = red == 0 || blue == 0
        if (clear) {
            next[6] += red
            next[13] += blue
            for (pit in KalahRules.pits(1)) next[pit] = 0
            for (pit in KalahRules.pits(2)) next[pit] = 0
        }
        val count = moveCount + 1
        val capped = !clear && count == KalahRules.MOVE_LIMIT
        val result = when {
            clear -> when {
                next[6] > next[13] -> 1
                next[6] < next[13] -> 2
                else -> 0
            }
            capped -> 0
            else -> null
        }
        return KalahPosition(Collections.unmodifiableList(next), if (landing == home) turn else opponent,
            result, count, landing, captured, lastSown = board[move], endedByMoveLimit = capped)
    }

    companion object {
        fun initial(): KalahPosition = fromBoard(List(14) { if (it == 6 || it == 13) 0 else 4 }, turn = 1)

        /** Constructs a live position for rule examples; wire state is always reconstructed by play. */
        fun fromBoard(board: List<Int>, turn: Int, moveCount: Int = 0): KalahPosition {
            val snapshot = board.toList()
            require(KalahRules.validSetup(snapshot, turn, moveCount))
            return KalahPosition(Collections.unmodifiableList(snapshot), turn, moveCount = moveCount)
        }
    }
}
