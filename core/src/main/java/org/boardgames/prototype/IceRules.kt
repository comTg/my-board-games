package org.boardgames.prototype

import kotlin.math.abs

internal enum class IceEvent(val label: String) {
    GLIDE("滑行"), STAY("双方站稳"), CLASH("抢同一格，原地不动"), SWAP("迎面相撞，原地不动"),
    RED_BOUNCE("红方被弹开"), BLUE_BOUNCE("蓝方被弹开")
}

/** Empty ice is 0, water is -1. Commands are destinations on the original board, including self. */
internal data class IcePosition(
    override val board: List<Int> = List(49) { when (it) { 31 -> 1; 17 -> 2; else -> 0 } },
    override val round: Int = 0,
    override val winner: Int? = null,
    val event: IceEvent? = null,
    val origins: Pair<Int, Int>? = null,
) : RoundPosition {
    val red = board.indexOf(1)
    val blue = board.indexOf(2)
    fun cell(seat: Int) = if (seat == 1) red else blue
    private fun ice(from: Int, to: Int) = to in adjacent[from] && board[to] >= 0
    fun exits(seat: Int) = adjacent.getOrNull(cell(seat))?.count { board[it] >= 0 } ?: 0

    override fun choices(seat: Int): Set<Int> = buildSet {
        if (winner != null || seat !in 1..2) return@buildSet
        val from = cell(seat)
        add(from)
        for (to in adjacent[from]) if (board[to] >= 0) add(to)
    }

    override fun resolve(red: Int, blue: Int): IcePosition {
        val r = this.red
        val b = this.blue
        var nextRed = red
        var nextBlue = blue
        val event = when {
            red == r && blue == b -> IceEvent.STAY
            red == blue && blue == b -> { nextRed = 2 * r - b; IceEvent.RED_BOUNCE }
            red == blue && red == r -> { nextBlue = 2 * b - r; IceEvent.BLUE_BOUNCE }
            red == blue -> { nextRed = r; nextBlue = b; IceEvent.CLASH }
            red == b && blue == r -> { nextRed = r; nextBlue = b; IceEvent.SWAP }
            else -> IceEvent.GLIDE
        }
        // Reflection can leave a row even when the resulting linear index is in bounds.
        val fallRed = nextRed != r && !ice(r, nextRed)
        val fallBlue = nextBlue != b && !ice(b, nextBlue)
        val next = board.toMutableList()
        next[r] = -1
        next[b] = -1
        if (!fallRed) next[nextRed] = 1
        if (!fallBlue) next[nextBlue] = 2
        val after = IcePosition(next, round + 1, event = event, origins = r to b)
        val outcome = when {
            fallRed -> 2
            fallBlue -> 1
            after.round == LIMIT -> higherScore(after.exits(1), after.exits(2))
            else -> return after
        }
        return after.copy(winner = outcome)
    }

    override val reason get() = when {
        winner == null -> null
        red < 0 -> "红方撞上站稳的蓝方，反弹落水。"
        blue < 0 -> "蓝方撞上站稳的红方，反弹落水。"
        else -> "满 $LIMIT 回合，邻冰红方 ${exits(1)} 格，蓝方 ${exits(2)} 格。"
    }

    companion object {
        const val LIMIT = 30
        val adjacent = Array(49) { from ->
            (0..48).filter { to -> abs(from % 7 - to % 7) + abs(from / 7 - to / 7) == 1 }
        }
    }
}
