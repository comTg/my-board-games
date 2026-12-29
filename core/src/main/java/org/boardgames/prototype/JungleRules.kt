package org.boardgames.prototype

import java.util.Collections
import kotlin.math.abs

internal object JungleRules {
    const val WIDTH = 7
    const val HEIGHT = 9
    const val CELLS = WIDTH * HEIGHT
    const val MOVE_LIMIT = 256

    fun encode(from: Int, to: Int): Int = from * CELLS + to
    fun from(move: Int): Int = move / CELLS
    fun to(move: Int): Int = move % CELLS
    fun isEncoded(move: Int): Boolean = move in 0 until CELLS * CELLS

    fun side(piece: Int): Int = when {
        piece > 0 -> 1
        piece < 0 -> 2
        else -> 0
    }

    fun den(side: Int): Int = if (side == 1) 59 else 3
    fun denOwner(cell: Int): Int = when (cell) {
        59 -> 1
        3 -> 2
        else -> 0
    }

    fun trapOwner(cell: Int): Int = when (cell) {
        52, 58, 60 -> 1
        2, 4, 10 -> 2
        else -> 0
    }

    fun isWater(cell: Int): Boolean = cell in 21..41 && when (cell % WIDTH) {
        1, 2, 4, 5 -> true
        else -> false
    }

    fun viewCell(cell: Int, flipped: Boolean): Int = if (flipped) CELLS - 1 - cell else cell
    fun coord(cell: Int): String = "${'A' + cell % WIDTH}${cell / WIDTH + 1}"

    private val neighbors = Array(CELLS) { cell ->
        intArrayOf(
            if (cell >= WIDTH) cell - WIDTH else -1,
            if (cell < CELLS - WIDTH) cell + WIDTH else -1,
            if (cell % WIDTH > 0) cell - 1 else -1,
            if (cell % WIDTH < WIDTH - 1) cell + 1 else -1,
        )
    }

    fun trapped(cell: Int, piece: Int) = trapOwner(cell) == 3 - side(piece)

    private fun landingError(board: List<Int>, from: Int, piece: Int, to: Int): String? {
        val rank = abs(piece)
        val owner = side(piece)
        val target = board[to]
        return when {
            denOwner(to) == owner -> "不能进自己的兽穴"
            isWater(to) && rank != 1 -> "只有鼠能下水"
            target == 0 -> null
            side(target) == owner -> "已有己方动物"
            trapped(from, piece) -> "陷入敌方陷阱时不能吃子"
            isWater(from) != isWater(to) -> "不能跨岸吃子"
            trapped(to, target) -> null
            rank == 8 && abs(target) == 1 -> "象不能吃鼠"
            rank == 1 && abs(target) == 8 -> null
            rank < abs(target) -> "对方等级更高"
            else -> null
        }
    }

    private fun destination(board: List<Int>, from: Int, piece: Int, direction: Int): Int {
        var to = neighbors[from][direction]
        if (abs(piece) in 6..7) {
            while (isWater(to) && board[to] == 0) to = neighbors[to][direction]
        }
        return to
    }

    fun moveError(board: List<Int>, from: Int, to: Int): String? {
        val piece = board[from]
        val direction = when {
            from % WIDTH == to % WIDTH -> if (to < from) 0 else 1
            from / WIDTH == to / WIDTH -> if (to < from) 2 else 3
            else -> return "只能横竖移动"
        }
        val end = destination(board, from, piece, direction)
        return when {
            isWater(to) && abs(piece) != 1 -> "只有鼠能下水"
            isWater(end) && abs(piece) in 6..7 -> "河里有鼠挡路，不能跳"
            end != to -> "请选择标记的落点"
            else -> landingError(board, from, piece, to)
        }
    }

    private inline fun visitFrom(board: List<Int>, from: Int, piece: Int, visit: (Int) -> Unit) {
        for (direction in 0..3) {
            val to = destination(board, from, piece, direction)
            if (to >= 0 && landingError(board, from, piece, to) == null) visit(to)
        }
    }

    private inline fun visitMoves(board: List<Int>, side: Int, visit: (Int, Int) -> Unit) {
        for (from in board.indices) {
            val piece = board[from]
            if (side(piece) == side) visitFrom(board, from, piece) { visit(from, it) }
        }
    }

    fun moves(board: List<Int>, side: Int): Set<Int> = Collections.unmodifiableSet(linkedSetOf<Int>().apply {
        visitMoves(board, side) { from, to -> add(encode(from, to)) }
    })

    fun hasMove(board: List<Int>, side: Int): Boolean {
        visitMoves(board, side) { _, _ -> return true }
        return false
    }

    fun hasDenMove(board: List<Int>, side: Int): Boolean {
        val goal = den(3 - side)
        // Dens have no adjacent water: only the three neighboring squares can reach one.
        for (from in neighbors[goal]) {
            if (from >= 0 && side(board[from]) == side) {
                visitFrom(board, from, board[from]) { if (it == goal) return true }
            }
        }
        return false
    }

    /** Empty-board route lengths, including river travel by mice and long jumps by lions/tigers. */
    private val distances by lazy {
        val empty = List(CELLS) { 0 }
        Array(2) { index ->
            Array(3) { movement ->
                val side = index + 1
                val rank = when (movement) { 0 -> 1; 1 -> 6; else -> 2 }
                val piece = if (side == 1) rank else -rank
                val goal = den(3 - side)
                val result = IntArray(CELLS) { CELLS }
                val queue = IntArray(CELLS)
                var head = 0
                var tail = 0
                result[goal] = 0
                queue[tail++] = goal
                // Terrain steps are reversible on an empty board, with one's own den excluded.
                while (head < tail) {
                    val cell = queue[head++]
                    visitFrom(empty, cell, piece) { to ->
                        if (result[to] == CELLS) {
                            result[to] = result[cell] + 1
                            queue[tail++] = to
                        }
                    }
                }
                result
            }
        }
    }

    fun distanceToDen(cell: Int, piece: Int): Int = distances[side(piece) - 1][when (abs(piece)) {
        1 -> 0
        6, 7 -> 1
        else -> 2
    }][cell]
}

@ConsistentCopyVisibility
internal data class JunglePosition private constructor(
    override val board: List<Int>,
    override val turn: Int,
    override val winner: Int? = null,
    val reason: String? = null,
    private val ply: Int = 0,
    private val previous: JunglePosition? = null,
) : TurnPosition {
    private val boardHash = board.hashCode()
    override val legalMoves: Set<Int> by lazy {
        if (winner == null) JungleRules.moves(board, turn) else emptySet()
    }

    override fun play(move: Int): JunglePosition? {
        if (!JungleRules.isEncoded(move) || move !in legalMoves) return null
        val from = JungleRules.from(move)
        val to = JungleRules.to(move)
        val nextTurn = 3 - turn
        val next = Collections.unmodifiableList(board.toMutableList().apply {
            this[to] = this[from]
            this[from] = 0
        })
        // A capture is irreversible. No pre-capture board can repeat after it.
        val history = if (board[to] == 0) this else null
        val win = when {
            to == JungleRules.den(nextTurn) -> "占领兽穴"
            next.none { JungleRules.side(it) == nextTurn } -> "吃光敌子"
            !JungleRules.hasMove(next, nextTurn) -> "对方无路可走"
            else -> null
        }
        if (win != null) return JunglePosition(next, nextTurn, turn, win, ply + 1, history)

        val draw = when {
            countEarlier(next, nextTurn, history) >= 2 -> "三次重复"
            ply + 1 >= JungleRules.MOVE_LIMIT -> "256 手"
            else -> null
        }
        return JunglePosition(next, nextTurn, if (draw == null) null else 0, draw, ply + 1, history)
    }

    fun isRepeated(): Boolean = countEarlier(board, turn, previous, boardHash) > 0

    companion object {
        fun initial(): JunglePosition {
            val blue = mapOf(0 to -7, 6 to -6, 8 to -3, 12 to -2, 14 to -1, 16 to -5, 18 to -4, 20 to -8)
            return JunglePosition(Collections.unmodifiableList(List(JungleRules.CELLS) { cell ->
                blue[cell] ?: -(blue[JungleRules.CELLS - 1 - cell] ?: 0)
            }), turn = 1)
        }

        /** Creates an isolated rule/AI exercise; online and local matches always use initial(). */
        internal fun exercise(board: List<Int>, turn: Int, ply: Int = 0): JunglePosition {
            require(board.size == JungleRules.CELLS && board.all { it in -8..8 })
            require(turn in 1..2 && ply in 0 until JungleRules.MOVE_LIMIT)
            return JunglePosition(Collections.unmodifiableList(board.toList()), turn, ply = ply)
        }

        private fun countEarlier(next: List<Int>, turn: Int, history: JunglePosition?, hash: Int = next.hashCode()): Int {
            var matches = 0
            var past = history
            while (past != null) {
                if (past.turn == turn && past.boardHash == hash && past.board == next && ++matches == 2) break
                past = past.previous
            }
            return matches
        }
    }
}
