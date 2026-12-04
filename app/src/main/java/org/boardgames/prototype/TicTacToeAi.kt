package org.boardgames.prototype

internal object TicTacToeAi {
    private val lines = arrayOf(
        intArrayOf(0, 1, 2), intArrayOf(3, 4, 5), intArrayOf(6, 7, 8),
        intArrayOf(0, 3, 6), intArrayOf(1, 4, 7), intArrayOf(2, 5, 8),
        intArrayOf(0, 4, 8), intArrayOf(2, 4, 6),
    )
    private val order = listOf(4, 0, 2, 6, 8, 1, 3, 5, 7)
    private val weights = intArrayOf(0, 2, 5, 0)

    fun chooseMove(position: BoardPosition, hard: Boolean, checkCancelled: () -> Unit): Int? {
        val side = position.turn
        return BoardSearch(
            side,
            checkCancelled,
            orderedMoves = { p -> order.filter { it in p.legalMoves } },
            evaluate = { if (hard) 0 else evaluate(it.board, side) },
            cachePositions = hard,
        ).choose(position, depth = if (hard) position.legalMoves.size else 2)
    }

    private fun evaluate(board: List<Int>, side: Int): Int {
        // Normal prioritizes immediate lines and corners, without solving future forks.
        val foe = 3 - side
        val lineScore = lines.sumOf { line ->
            val own = line.count { board[it] == side }
            val opposing = line.count { board[it] == foe }
            when {
                opposing == 0 -> weights[own]
                own == 0 -> -weights[opposing]
                else -> 0
            }
        }
        val corners = intArrayOf(0, 2, 6, 8)
        return lineScore + 2 * (corners.count { board[it] == side } - corners.count { board[it] == foe })
    }
}
