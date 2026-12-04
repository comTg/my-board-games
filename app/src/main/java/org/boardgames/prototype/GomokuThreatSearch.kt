package org.boardgames.prototype

/** Bounded continuous-four search for freestyle Gomoku (five or more wins, no forbidden moves). */
internal class GomokuThreatSearch(board: List<Int>, private val checkCancelled: () -> Unit) {
    private val cells = board.toIntArray()

    fun win(side: Int): Int? = winningMove(side, ATTACK_TURNS, Budget(ATTACK_NODES)).takeIf { it >= 0 }

    fun defenses(side: Int, width: Int, candidates: () -> List<Int>): List<Int>? {
        val opponent = 3 - side
        // If passing would allow a proven attack, check candidate defenses with the same search.
        if (winningMove(opponent, ATTACK_TURNS, Budget(ATTACK_NODES)) < 0) return null
        val safeWithinHorizon = mutableListOf<Int>()
        val budget = Budget(DEFENSE_NODES)
        for (cell in candidates()) {
            cells[cell] = side
            val attack = try {
                winningMove(opponent, ATTACK_TURNS, budget)
            } finally {
                cells[cell] = 0
            }
            if (attack == UNKNOWN) break // An unfinished refutation is not a safe move.
            if (attack == NONE) {
                safeWithinHorizon += cell
                if (safeWithinHorizon.size == width) break
            }
        }
        return safeWithinHorizon.takeIf { it.isNotEmpty() }
    }

    private class Budget(var nodes: Int)

    private fun winningMove(side: Int, turns: Int, budget: Budget): Int {
        checkCancelled()
        if (budget.nodes == 0) return UNKNOWN
        budget.nodes--
        var opponentWin = NONE
        val threats = if (turns > 1) IntArray(cells.size) { NONE } else null
        for (line in lines) {
            var own = 0
            var other = 0
            var empty = NONE
            var secondEmpty = NONE
            for (cell in line) {
                when (cells[cell]) {
                    side -> own++
                    0 -> { secondEmpty = empty; empty = cell }
                    else -> other++
                }
                if (own != 0 && other != 0) break
            }
            if (own == 4 && other == 0) return empty
            if (other == 4 && own == 0 && threats != null) opponentWin = addTarget(opponentWin, empty)
            if (own == 3 && other == 0 && threats != null) {
                threats[empty] = addTarget(threats[empty], secondEmpty)
                threats[secondEmpty] = addTarget(threats[secondEmpty], empty)
            }
        }
        if (threats == null || opponentWin == MULTIPLE) return NONE

        fun forcingMove(cell: Int) = (opponentWin == NONE || cell == opponentWin) && threats[cell] != NONE
        // Distinct winning cells matter: two overlapping windows may share the same blocker.
        for (cell in threats.indices) if (forcingMove(cell) && threats[cell] == MULTIPLE) return cell

        if (turns == 2) return NONE // Blocking a single target leaves no immediate follow-up win.
        for (cell in threats.indices) {
            if (!forcingMove(cell)) continue
            val reply = threats[cell]
            // The defender has no immediate win of their own. Only this reply stops the five.
            cells[cell] = side
            cells[reply] = 3 - side
            val followUp = try {
                winningMove(side, turns - 1, budget)
            } finally {
                cells[reply] = 0
                cells[cell] = 0
            }
            if (followUp >= 0) return cell
            if (followUp == UNKNOWN) return UNKNOWN
        }
        return NONE
    }

    private fun addTarget(current: Int, next: Int): Int =
        if (current == NONE || current == next) next else MULTIPLE

    companion object {
        private const val NONE = -1
        private const val MULTIPLE = -2
        private const val UNKNOWN = -3
        private const val ATTACK_TURNS = 4 // Includes the winning placement: up to seven total plies.
        private const val ATTACK_NODES = 256
        private const val DEFENSE_NODES = 768
        private val boardSize = BoardGame.GOMOKU.size
        private val directions = listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1)
        private val lines = buildList {
            for (y in 0 until boardSize) for (x in 0 until boardSize) for ((dx, dy) in directions) {
                if (x + 4 * dx !in 0 until boardSize || y + 4 * dy !in 0 until boardSize) continue
                add(IntArray(5) { (y + it * dy) * boardSize + x + it * dx })
            }
        }
        val windowsThrough = Array(boardSize * boardSize) { cell -> lines.filter { cell in it } }
    }
}
