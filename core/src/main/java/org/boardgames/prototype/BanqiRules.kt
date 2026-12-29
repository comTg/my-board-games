package org.boardgames.prototype

import java.util.Collections
import kotlin.math.abs

internal object BanqiRules {
    const val BACK = 8
    const val MOVE_BASE = 2000 // Higher than any flip event (100..1431).
    const val MOVE_LIMIT = 1024 // A full JSON history must fit even the 8 KiB transport frame.
    val bag = XiangqiRules.initial().filter { it != 0 }
    private val ranks = intArrayOf(0, 7, 6, 5, 3, 4, 2, 1)
    fun code(piece: Int) = if (piece > 0) piece - 1 else 6 - piece
    fun rank(piece: Int) = ranks[abs(piece)]
    fun color(piece: Int) = if (piece == BACK) 0 else XiangqiRules.side(piece)
    fun encode(from: Int, to: Int) = MOVE_BASE + from * 32 + to
    fun from(move: Int) = (move - MOVE_BASE) / 32
    fun to(move: Int) = if (move >= MOVE_BASE) (move - MOVE_BASE) % 32 else Reveal.cell(move)

    private fun beats(piece: Int, enemy: Int) = when (abs(piece)) {
        XiangqiRules.SOLDIER -> abs(enemy) == XiangqiRules.GENERAL || abs(enemy) == XiangqiRules.SOLDIER
        XiangqiRules.GENERAL -> abs(enemy) != XiangqiRules.SOLDIER
        else -> rank(piece) >= rank(enemy)
    }

    fun actions(board: List<Int>, side: Int): Set<Int> = buildSet {
        for (i in board.indices) {
            val piece = board[i]
            if (piece == BACK) add(i)
            if (side == 0 || color(piece) != side) continue
            val cannon = abs(piece) == XiangqiRules.CANNON
            for (step in intArrayOf(-4, 4, -1, 1)) {
                var screen = false
                var j = i + step
                while (j in board.indices && (abs(step) == 4 || j / 4 == i / 4)) {
                    val other = board[j]
                    if (j == i + step && other == 0) add(encode(i, j))
                    if (!cannon) {
                        if (color(other) == 3 - side && beats(piece, other)) add(encode(i, j))
                        break
                    }
                    if (other != 0) {
                        if (screen) {
                            if (color(other) == 3 - side) add(encode(i, j))
                            break
                        }
                        screen = true
                    }
                    j += step
                }
            }
        }
    }
}

/** Only revealed identities leave the bag. Moving/capturing a face-up man never puts it back. */
internal class BanqiPosition private constructor(
    override val board: List<Int>, override val turn: Int, val redSeat: Int,
    val unseen: List<Int>, private val quiet: Int, private val ply: Int,
    private val previous: BanqiPosition?,
) : TurnPosition {
    fun color(seat: Int) = if (redSeat == 0) 0 else if (seat == redSeat) 1 else 2
    private val actions by lazy { BanqiRules.actions(board, color(turn)) }
    private fun repeated(): Boolean {
        var times = 1
        var p = previous
        while (p != null) {
            if (turn == p.turn && board == p.board && ++times == 3) return true
            p = p.previous
        }
        return false
    }
    val reason by lazy { when {
        actions.isEmpty() -> "无合法走法，不能行动的一方判负。"
        repeated() -> "同一局面第三次出现，判和。"
        quiet >= 60 -> "连续 60 手未翻未吃，判和。"
        ply >= BanqiRules.MOVE_LIMIT -> "达到 ${BanqiRules.MOVE_LIMIT} 手上限，判和。"
        else -> null
    } }
    override val winner get() = if (reason == null) null else if (actions.isEmpty()) 3 - turn else 0
    override val legalMoves get() = if (winner == null) actions else emptySet()

    override fun play(move: Int): BanqiPosition? {
        val to = BanqiRules.to(move)
        val next = board.toMutableList()
        var red = redSeat
        var bag = unseen
        val advance = if (move >= BanqiRules.MOVE_BASE) {
            if (move !in legalMoves) return null
            val from = BanqiRules.from(move)
            next[to] = board[from]
            next[from] = 0
            board[to] != 0
        } else {
            if (to !in legalMoves) return null
            val piece = unseen.firstOrNull { BanqiRules.code(it) == Reveal.value(move) } ?: return null
            next[to] = piece
            bag = unseen - piece
            if (red == 0) red = if (piece > 0) turn else 3 - turn
            true
        }
        return BanqiPosition(Collections.unmodifiableList(next), 3 - turn, red, bag,
            if (advance) 0 else quiet + 1, ply + 1, if (advance) null else this)
    }
    companion object {
        fun initial() = BanqiPosition(List(32) { BanqiRules.BACK }, 1, 0, BanqiRules.bag, 0, 0, null)
    }
}
