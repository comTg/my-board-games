package org.boardgames.prototype

import java.lang.Long.bitCount

internal object ReversiAi {
    private const val ENDGAME_EMPTIES = 10
    private const val HARD_BUDGET = 22_000
    private const val TOP = 0xffL
    private const val BOTTOM = TOP shl 56
    private val edges = longArrayOf(TOP, BOTTOM, ReversiBoard.LEFT_FILE, ReversiBoard.RIGHT_FILE)
    private val edgeMask = edges.reduce { a, b -> a or b }
    private val corners = arrayOf(
        Corner(0, 1, 8), Corner(7, -1, 8), Corner(56, 1, -8), Corner(63, -1, -8),
    )
    private val cornerMask = corners.fold(0L) { mask, corner -> mask or corner.bit }

    private data class Corner(val cell: Int, val dx: Int, val dy: Int) {
        val bit = 1L shl cell
        val orthogonal = (1L shl (cell + dx)) or (1L shl (cell + dy))
        val diagonal = 1L shl (cell + dx + dy)
    }

    fun chooseMove(position: BoardPosition, hard: Boolean, checkCancelled: () -> Unit): Int? {
        checkCancelled()
        if (position.winner != null) return null
        val side = position.turn
        val emptyCount = bitCount(position.reversiBoard.empty)
        val moves = orderedMoves(position, useParity = hard)
        if (moves.size <= 1) return moves.firstOrNull()
        val depth = when {
            !hard -> 3
            emptyCount <= ENDGAME_EMPTIES -> emptyCount
            emptyCount <= 22 || moves.size <= 6 -> 6
            else -> 5
        }
        return BoardSearch(
            side = side,
            checkCancelled = checkCancelled,
            orderedMoves = { orderedMoves(it, useParity = hard) },
            evaluate = { evaluate(it, side) },
            nodeBudget = if (hard) HARD_BUDGET else null,
            cachePositions = hard,
        ).choose(position, depth, moves)
    }

    private fun weightedMobility(moves: Long): Int = bitCount(moves) + 4 * bitCount(moves and cornerMask)

    private fun evaluate(position: BoardPosition, side: Int): Int {
        val board = position.reversiBoard
        val own = board.disks(side)
        val foe = board.disks(3 - side)
        val empty = board.empty
        val empties = bitCount(empty)
        val neighborsOfEmpty = ReversiBoard.neighbors(empty)
        val frontier = bitCount(foe and neighborsOfEmpty) - bitCount(own and neighborsOfEmpty)
        val mobility = weightedMobility(board.legal(side)) - weightedMobility(board.legal(3 - side))
        val stable = bitCount(stableEdges(own, board.occupied)) - bitCount(stableEdges(foe, board.occupied))
        val diskWeight = when {
            empties > 40 -> -2
            empties > 22 -> -1
            else -> (24 - empties) / 2
        }
        return (if (empties > 20) 15 else 10) * mobility +
            (if (empties > 20) 7 else 3) * frontier +
            22 * stable + cornerValue(own, empty) - cornerValue(foe, empty) +
            diskWeight * (bitCount(own) - bitCount(foe))
    }

    private fun cornerValue(disks: Long, empty: Long): Int {
        var value = 80 * bitCount(disks and cornerMask)
        for (corner in corners) if (empty and corner.bit != 0L) {
            value -= 19 * bitCount(disks and corner.orthogonal)
            value -= 43 * bitCount(disks and corner.diagonal)
        }
        return value
    }

    // Conservative stability: entire filled edges and uninterrupted runs from an owned corner.
    private fun stableEdges(disks: Long, occupied: Long): Long {
        var stable = 0L
        for (edge in edges) if ((occupied and edge) == edge) stable = stable or (edge and disks)
        for (corner in corners) if (disks and corner.bit != 0L) {
            stable = stable or corner.bit
            for (distance in 1..6) {
                val bit = 1L shl (corner.cell + distance * corner.dx)
                if (disks and bit == 0L) break
                stable = stable or bit
            }
            for (distance in 1..6) {
                val bit = 1L shl (corner.cell + distance * corner.dy)
                if (disks and bit == 0L) break
                stable = stable or bit
            }
        }
        return stable
    }

    private fun orderedMoves(position: BoardPosition, useParity: Boolean): List<Int> {
        val board = position.reversiBoard
        val side = position.turn
        val moves = board.legal(side)
        if (bitCount(moves) <= 1) return buildList { moves.forEachReversiCell { add(it) } }
        val odd = if (useParity && bitCount(board.empty) <= 14) oddRegions(board.empty) else 0L
        return buildList {
            moves.forEachReversiCell { cell ->
                val bit = 1L shl cell
                val next = checkNotNull(board.play(side, cell))
                val replies = next.legal(3 - side)
                val positional = cornerValue(bit, board.empty) + if (bit and edgeMask != 0L) 5 else 0
                val parity = if (bit and odd != 0L) 18 else 0
                // A forced pass is promising, and corner replies are especially costly.
                val replyCost = if (replies == 0L) -18 else 9 * weightedMobility(replies)
                add(cell to (positional + parity - replyCost))
            }
        }.sortedByDescending { it.second }.map { it.first }
    }

    // Odd orthogonally connected empty regions are a move-ordering hint, not a rule or a cutoff.
    private fun oddRegions(empty: Long): Long {
        var remaining = empty
        var odd = 0L
        while (remaining != 0L) {
            var region = java.lang.Long.lowestOneBit(remaining)
            while (true) {
                val expanded = region or (ReversiBoard.neighbors(region, diagonals = false) and remaining)
                if (expanded == region) break
                region = expanded
            }
            if (bitCount(region) % 2 != 0) odd = odd or region
            remaining = remaining xor region
        }
        return odd
    }
}
