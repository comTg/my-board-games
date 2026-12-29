package org.boardgames.prototype

import java.util.Collections

internal enum class XiangqiEnd { CHECKMATE, STALEMATE, REPETITION, PERPETUAL_CHECK, MOVE_LIMIT }

/** Immutable rules for games where one action need not place a stone or pass the turn. */
internal sealed interface TurnPosition {
    val board: List<Int>
    val turn: Int
    val winner: Int?
    val legalMoves: Set<Int>
    fun play(move: Int): TurnPosition?
}

/** The shared envelope owns the confirmed action history and resignation, not the next player's identity. */
@ConsistentCopyVisibility
internal data class BoardPosition private constructor(
    val game: BoardGame,
    val board: List<Int>,
    val moves: List<Int>,
    val turn: Int,
    val winner: Int? = null, // 0 is a draw, null is in progress.
    val winning: List<Int> = emptyList(),
    val resigned: Int? = null,
    val passed: Int? = null,
    val xiangqiEnd: XiangqiEnd? = null,
    private val xiangqiHistory: XiangqiPly? = null,
    private val reversi: ReversiBoard? = null,
    val rules: TurnPosition? = null,
    val quoridorLastFrom: Int? = null,
) {
    val quoridor get() = rules as? QuoridorPosition
    val jungle get() = rules as? JunglePosition
    val boxes get() = rules as? BoxesPosition
    val kalah get() = rules as? KalahPosition

    private data class XiangqiPly(val board: List<Int>, val turn: Int, val inCheck: Boolean, val previous: XiangqiPly?)

    val revision: Int get() = moves.size + if (resigned != null) 1 else 0
    val inCheck get() = xiangqiHistory?.inCheck == true

    val legalMoves: Set<Int> by lazy {
        if (winner != null) emptySet() else Collections.unmodifiableSet(rules?.legalMoves ?: when (game) {
            BoardGame.XIANGQI -> XiangqiRules.legalMoves(board, turn)
            BoardGame.CONNECT_FOUR -> (0 until game.width).mapNotNullTo(linkedSetOf(), ::dropIn)
            BoardGame.REVERSI -> linkedSetOf<Int>().apply { reversiBoard.legal(turn).forEachReversiCell { add(it) } }
            else -> board.indices.filterTo(linkedSetOf()) { board[it] == 0 }
        })
    }

    internal val reversiBoard: ReversiBoard get() = checkNotNull(reversi)

    private fun dropIn(column: Int): Int? = (game.height - 1 downTo 0)
        .firstOrNull { board[it * game.width + column] == 0 }?.let { it * game.width + column }

    fun play(stone: Int, index: Int): BoardPosition? {
        if (winner != null || stone != turn) return null
        if (game == BoardGame.XIANGQI) return playXiangqi(index)
        if (rules != null) {
            val next = rules.play(index) ?: return null
            val origin = if (rules is QuoridorPosition && !QuoridorRules.isWall(index)) board.indexOf(stone) else null
            return copy(board = next.board, moves = Collections.unmodifiableList(moves + index), turn = next.turn,
                winner = next.winner, rules = next, quoridorLastFrom = origin, passed = (next as? PasturePosition)?.passed)
        }
        if (index !in board.indices || board[index] != 0) return null
        if (game == BoardGame.REVERSI) return playReversi(stone, index)
        if (game == BoardGame.CONNECT_FOUR && dropIn(index % game.width) != index) return null
        val nextBoard = board.toMutableList()
        nextBoard[index] = stone
        val nextMoves = Collections.unmodifiableList(moves + index)
        val target = when (game) {
            BoardGame.GOMOKU -> 5
            BoardGame.CONNECT_FOUR -> 4
            else -> 3
        }
        val line = lineThrough(nextBoard, game.width, game.height, index, stone, target)
        return copy(
            board = Collections.unmodifiableList(nextBoard), moves = nextMoves, turn = 3 - stone,
            winner = if (line.isNotEmpty()) stone else if (nextMoves.size == game.maxMoves) 0 else null,
            winning = Collections.unmodifiableList(line),
        )
    }

    private fun playReversi(stone: Int, index: Int): BoardPosition? {
        val next = reversiBoard.play(stone, index) ?: return null
        val nextMoves = Collections.unmodifiableList(moves + index)
        val opponent = 3 - stone
        val snapshot = next.cells
        if (next.legal(opponent) != 0L) {
            return copy(board = snapshot, moves = nextMoves, turn = opponent, passed = null, reversi = next)
        }
        if (next.legal(stone) != 0L) {
            return copy(board = snapshot, moves = nextMoves, turn = stone, passed = opponent, reversi = next)
        }
        val black = java.lang.Long.bitCount(next.black)
        val white = java.lang.Long.bitCount(next.white)
        val winningSide = when {
            black > white -> 1
            white > black -> 2
            else -> 0
        }
        return copy(board = snapshot, moves = nextMoves, turn = opponent, winner = winningSide, passed = null, reversi = next)
    }

    private fun playXiangqi(move: Int): BoardPosition? {
        if (!XiangqiRules.isLegal(board, turn, move)) return null
        val opponent = 3 - turn
        val nextBoard = Collections.unmodifiableList(XiangqiRules.apply(board, move))
        val checked = XiangqiRules.inCheck(nextBoard, opponent)
        val history = XiangqiPly(nextBoard, opponent, checked,
            xiangqiHistory.takeIf { board[XiangqiRules.to(move)] == 0 })
        val nextMoves = Collections.unmodifiableList(moves + move)
        val (end, victor) = when {
            !XiangqiRules.hasLegalMove(nextBoard, opponent) ->
                (if (checked) XiangqiEnd.CHECKMATE else XiangqiEnd.STALEMATE) to turn
            else -> history.repetition() ?: if (nextMoves.size == game.maxMoves) XiangqiEnd.MOVE_LIMIT to 0 else null to null
        }
        return copy(board = nextBoard, turn = opponent, moves = nextMoves, winner = victor, xiangqiEnd = end, xiangqiHistory = history)
    }

    /** Third occurrence with the same side to move. Only unilateral perpetual check loses. */
    private fun XiangqiPly.repetition(): Pair<XiangqiEnd, Int>? {
        var matches = 1
        val allCheck = booleanArrayOf(false, true, true)
        var after: XiangqiPly = this
        while (true) {
            val before = after.previous ?: return null
            if (!after.inCheck) allCheck[before.turn] = false
            if (before.turn == turn && before.board == board && ++matches == 3) {
                if (allCheck[1] != allCheck[2]) return XiangqiEnd.PERPETUAL_CHECK to if (allCheck[1]) 2 else 1
                return XiangqiEnd.REPETITION to 0
            }
            after = before
        }
    }

    fun resign(stone: Int): BoardPosition? = if (winner != null || stone !in 1..2) null
        else copy(winner = 3 - stone, resigned = stone, passed = null)

    companion object {
        private val lineDirections = listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1)

        fun initial(game: BoardGame): BoardPosition {
            val rules = when (game) {
                BoardGame.QUORIDOR -> QuoridorPosition.initial()
                BoardGame.JUNGLE -> JunglePosition.initial()
                BoardGame.BOXES -> BoxesPosition.initial()
                BoardGame.KALAH -> KalahPosition.initial()
                BoardGame.PLANES -> PlanesPosition.initial()
                BoardGame.BANQI -> BanqiPosition.initial()
                BoardGame.MINES -> MinesPosition.initial()
                BoardGame.ICE -> IcePosition()
                BoardGame.DUEL -> DuelPosition()
                BoardGame.PASTURE -> PasturePosition()
                else -> null
            }
            if (rules != null) return BoardPosition(game, rules.board, emptyList(), rules.turn, rules = rules)
            if (game == BoardGame.XIANGQI) {
                val board = Collections.unmodifiableList(XiangqiRules.initial())
                return BoardPosition(game, board, emptyList(), 1, xiangqiHistory = XiangqiPly(board, 1, false, null))
            }
            if (game == BoardGame.REVERSI) {
                val size = game.width
                val high = size / 2
                val low = high - 1
                val layout = ReversiBoard(
                    black = (1L shl (high * size + low)) or (1L shl (low * size + high)),
                    white = (1L shl (low * size + low)) or (1L shl (high * size + high)),
                )
                return BoardPosition(game, layout.cells, emptyList(), 1, reversi = layout)
            }
            val board = MutableList(game.cells) { 0 }
            return BoardPosition(game, Collections.unmodifiableList(board), emptyList(), 1)
        }

        fun restore(game: BoardGame, moves: List<Int>, resigned: Int?): BoardPosition? {
            if (moves.size > game.maxMoves) return null
            var result = initial(game)
            for (move in moves) result = result.play(result.turn, move) ?: return null
            return if (resigned == null) result else result.resign(resigned)
        }

        private fun lineThrough(board: List<Int>, width: Int, height: Int, index: Int, stone: Int, target: Int): List<Int> {
            val x = index % width
            val y = index / width
            for ((dx, dy) in lineDirections) {
                fun scan(sign: Int): List<Int> {
                    val result = mutableListOf<Int>()
                    for (step in 1 until maxOf(width, height)) {
                        val nx = x + sign * step * dx
                        val ny = y + sign * step * dy
                        if (nx !in 0 until width || ny !in 0 until height) break
                        val cell = ny * width + nx
                        if (board[cell] != stone) break
                        result += cell
                    }
                    return result
                }
                val line = scan(-1).asReversed() + index + scan(1)
                if (line.size >= target) return line
            }
            return emptyList()
        }

    }
}

/** 8x8 Reversi rules shared by play, replay and AI, with each cell at its board index. */
internal data class ReversiBoard(val black: Long, val white: Long) {
    val occupied: Long get() = black or white
    val empty: Long get() = occupied.inv()
    fun disks(side: Int): Long = if (side == 1) black else white

    val cells: List<Int> get() = object : AbstractList<Int>(), java.util.RandomAccess {
        override val size get() = 64
        override fun get(index: Int): Int {
            if (index !in 0 until size) throw IndexOutOfBoundsException(index.toString())
            val bit = 1L shl index
            return when {
                black and bit != 0L -> 1
                white and bit != 0L -> 2
                else -> 0
            }
        }
    }

    private val blackMoves by lazy(LazyThreadSafetyMode.PUBLICATION) { legal(black, white) }
    private val whiteMoves by lazy(LazyThreadSafetyMode.PUBLICATION) { legal(white, black) }
    fun legal(side: Int): Long = if (side == 1) blackMoves else whiteMoves

    private fun legal(own: Long, foe: Long): Long {
        var destinations = 0L
        for (direction in 0..7) {
            var ray = shift(own, direction) and foe
            // At most six opposing disks fit between the two ends of a bracket.
            repeat(5) { ray = ray or (shift(ray, direction) and foe) }
            destinations = destinations or shift(ray, direction)
        }
        return destinations and empty
    }

    fun play(side: Int, index: Int): ReversiBoard? {
        val move = 1L shl index
        // Use the same stepping as legal() to collect only the bracketed disks.
        val own = disks(side)
        val foe = disks(3 - side)
        var flips = 0L
        for (direction in 0..7) {
            var next = shift(move, direction)
            var ray = 0L
            while (next and foe != 0L) {
                ray = ray or next
                next = shift(next, direction)
            }
            if (next and own != 0L) flips = flips or ray
        }
        if (flips == 0L) return null
        val nextOwn = own or move or flips
        val nextFoe = foe xor flips
        return if (side == 1) ReversiBoard(nextOwn, nextFoe) else ReversiBoard(nextFoe, nextOwn)
    }

    companion object {
        internal const val LEFT_FILE = 0x0101010101010101L
        internal const val RIGHT_FILE = LEFT_FILE shl 7

        private fun shift(bits: Long, direction: Int): Long = when (direction) {
            0 -> (bits and RIGHT_FILE.inv()) shl 1
            1 -> (bits and LEFT_FILE.inv()) ushr 1
            2 -> bits shl 8
            3 -> bits ushr 8
            4 -> (bits and RIGHT_FILE.inv()) shl 9
            5 -> (bits and LEFT_FILE.inv()) ushr 9
            6 -> (bits and LEFT_FILE.inv()) shl 7
            else -> (bits and RIGHT_FILE.inv()) ushr 7
        }

        internal fun neighbors(bits: Long, diagonals: Boolean = true): Long {
            val westEast = shift(bits, 0) or shift(bits, 1)
            val verticalSource = if (diagonals) bits or westEast else bits
            return westEast or shift(verticalSource, 2) or shift(verticalSource, 3)
        }
    }
}

internal inline fun Long.forEachReversiCell(visit: (Int) -> Unit) {
    var rest = this
    while (rest != 0L) {
        visit(java.lang.Long.numberOfTrailingZeros(rest))
        rest = rest and (rest - 1)
    }
}
