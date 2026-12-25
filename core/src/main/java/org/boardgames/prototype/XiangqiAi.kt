package org.boardgames.prototype

import kotlin.math.abs
import kotlin.math.min

internal object XiangqiAi {
    private val material = intArrayOf(0, 10_000, 120, 120, 410, 900, 450, 100)

    fun chooseMove(position: BoardPosition, hard: Boolean, checkCancelled: () -> Unit): Int? {
        val side = position.turn
        return BoardSearch(
            side,
            checkCancelled,
            orderedMoves = { p -> rank(p, p.legalMoves) },
            evaluate = { evaluate(it, side) },
            nodeBudget = if (hard) 16_000 else 900,
            // The same board can have different repetition or perpetual-check outcomes.
            tacticalMoves = if (!hard) null else { p ->
                rank(p, if (p.inCheck) p.legalMoves else XiangqiRules.legalMoves(p.board, p.turn, capturesOnly = true))
            },
            tacticalPlies = if (hard) 4 else 0,
        ).choose(position, depth = if (hard) 5 else 2)
    }

    private fun rank(position: BoardPosition, moves: Set<Int>): List<Int> {
        val board = position.board
        return moves.map { move ->
            val from = XiangqiRules.from(move)
            val to = XiangqiRules.to(move)
            val piece = board[from]
            val victim = board[to]
            val capture = if (victim == 0) 0 else 10 * material[abs(victim)] - material[abs(piece)]
            move to (capture + placement(piece, to) - placement(piece, from))
        }.sortedByDescending { it.second }.map { it.first }
    }

    private fun evaluate(position: BoardPosition, side: Int): Int {
        var value = 0
        var attackers = 0
        var shelter = 0
        for ((cell, piece) in position.board.withIndex()) {
            if (piece == 0) continue
            val kind = abs(piece)
            val sign = if (XiangqiRules.side(piece) == side) 1 else -1
            value += sign * (material[kind] + placement(piece, cell))
            when (kind) {
                XiangqiRules.CHARIOT, XiangqiRules.HORSE, XiangqiRules.CANNON -> attackers++
                XiangqiRules.ADVISOR, XiangqiRules.ELEPHANT -> shelter += sign * 12
                XiangqiRules.GENERAL -> shelter -= sign * 12 * advance(piece, cell)
            }
        }
        // Exposing the general matters more when there are still many attacking pieces.
        value += shelter * attackers / 12
        if (position.inCheck) value += if (position.turn == side) -40 else 40
        return value
    }

    private fun advance(piece: Int, cell: Int): Int {
        val row = cell / XiangqiRules.WIDTH
        return if (piece > 0) XiangqiRules.HEIGHT - 1 - row else row
    }

    private fun placement(piece: Int, cell: Int): Int {
        val advance = advance(piece, cell)
        val half = XiangqiRules.WIDTH / 2
        val center = half - abs(cell % XiangqiRules.WIDTH - half)
        val depth = min(advance, XiangqiRules.HEIGHT - 1 - advance)
        return when (abs(piece)) {
            XiangqiRules.GENERAL -> 3 * center
            XiangqiRules.SOLDIER -> 4 * advance + if (advance >= XiangqiRules.HEIGHT / 2) 26 + 5 * center else 0
            XiangqiRules.HORSE -> 9 * center + 5 * depth
            XiangqiRules.CHARIOT -> 4 * center + 3 * advance
            XiangqiRules.CANNON -> 7 * center + 3 * depth
            else -> 0
        }
    }
}
