package org.boardgames.prototype

/** Immutable, platform-independent rules for a 15×15 free-style match. */
@ConsistentCopyVisibility
internal data class GomokuPosition private constructor(
    val board: List<Int>,
    val moves: List<Int>,
    val turn: Int,
    val winner: Int? = null, // 0 is a draw, null is in progress.
    val winning: List<Int> = emptyList(),
    val resigned: Int? = null,
) {
    val revision get() = moves.size + if (resigned != null) 1 else 0

    fun play(stone: Int, index: Int): GomokuPosition? {
        if (winner != null || stone != turn || index !in board.indices || board[index] != 0) return null
        val next = board.toMutableList().also { it[index] = stone }
        val line = lineThrough(next, index, stone)
        return GomokuPosition(
            next, moves + index, 3 - stone,
            winner = if (line.isNotEmpty()) stone else if (moves.size + 1 == SIZE * SIZE) 0 else null,
            winning = line,
        )
    }

    fun resign(stone: Int): GomokuPosition? = if (winner != null || stone !in 1..2) null
        else copy(winner = 3 - stone, resigned = stone)

    companion object {
        const val SIZE = 15
        const val CELLS = SIZE * SIZE
        val initial get() = GomokuPosition(List(CELLS) { 0 }, emptyList(), 1)

        fun restore(moves: List<Int>, resigned: Int?): GomokuPosition? {
            if (moves.size > CELLS) return null
            var result = initial
            for (move in moves) result = result.play(result.turn, move) ?: return null
            return if (resigned == null) result else result.resign(resigned)
        }

        private fun lineThrough(board: List<Int>, index: Int, stone: Int): List<Int> {
            val x = index % SIZE
            val y = index / SIZE
            for ((dx, dy) in listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1)) {
                fun scan(sign: Int): List<Int> {
                    val result = mutableListOf<Int>()
                    for (step in 1 until SIZE) {
                        val nx = x + sign * step * dx
                        val ny = y + sign * step * dy
                        if (nx !in 0 until SIZE || ny !in 0 until SIZE) break
                        val cell = ny * SIZE + nx
                        if (board[cell] != stone) break
                        result += cell
                    }
                    return result
                }
                val line = scan(-1).asReversed() + index + scan(1)
                if (line.size >= 5) return line
            }
            return emptyList()
        }
    }
}
