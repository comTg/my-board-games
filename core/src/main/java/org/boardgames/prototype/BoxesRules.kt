package org.boardgames.prototype

import java.util.Collections

internal object BoxesRules {
    const val DOTS = 5
    const val CELLS = DOTS - 1
    const val HORIZONTAL = DOTS * CELLS
    const val EDGES = 2 * HORIZONTAL

    // Each orientation is row-major: horizontal rows have four edges, vertical rows five.
    fun vertical(edge: Int) = edge >= HORIZONTAL
    fun row(edge: Int) = if (vertical(edge)) (edge - HORIZONTAL) / DOTS else edge / CELLS
    fun column(edge: Int) = if (vertical(edge)) (edge - HORIZONTAL) % DOTS else edge % CELLS
    fun bit(edge: Int) = 1L shl edge

    val cellEdges = Array(CELLS * CELLS) { cell ->
        val left = HORIZONTAL + cell / CELLS * DOTS + cell % CELLS
        intArrayOf(cell, cell + CELLS, left, left + 1)
    }
    val cellMasks = cellEdges.map { edges -> edges.fold(0L) { mask, edge -> mask or bit(edge) } }
    val edgeCells = List(EDGES) { edge -> cellEdges.indices.filter { edge in cellEdges[it] } }
}

@ConsistentCopyVisibility
internal data class BoxesPosition private constructor(
    override val board: List<Int>, // Edge owners, not dot or box owners.
    val cells: List<Int>,
    override val turn: Int,
    override val winner: Int?, // null while playing, 0 for a draw.
) : TurnPosition {
    companion object {
        fun initial() = BoxesPosition(
            Collections.nCopies(BoxesRules.EDGES, 0),
            Collections.nCopies(BoxesRules.CELLS * BoxesRules.CELLS, 0),
            turn = 1,
            winner = null,
        )
    }

    override val legalMoves: Set<Int> by lazy {
        if (winner != null) emptySet()
        else Collections.unmodifiableSet(board.indices.filterTo(linkedSetOf()) { board[it] == 0 })
    }

    override fun play(move: Int): BoxesPosition? {
        if (winner != null || move !in board.indices || board[move] != 0) return null
        val nextBoard = board.toMutableList().apply { this[move] = turn }
        val nextCells = cells.toMutableList()
        var scored = false
        for (cell in BoxesRules.edgeCells[move]) {
            if (BoxesRules.cellEdges[cell].all { nextBoard[it] != 0 }) {
                nextCells[cell] = turn
                scored = true
            }
        }
        val result = if (0 in nextBoard) null else {
            val red = nextCells.count { it == 1 }
            val blue = nextCells.size - red
            when { red > blue -> 1; red < blue -> 2; else -> 0 }
        }
        return BoxesPosition(
            Collections.unmodifiableList(nextBoard),
            Collections.unmodifiableList(nextCells),
            if (scored) turn else 3 - turn,
            result,
        )
    }
}
