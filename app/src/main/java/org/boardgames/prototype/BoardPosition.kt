package org.boardgames.prototype

import java.util.Collections

internal enum class XiangqiEnd { CHECKMATE, STALEMATE, REPETITION, PERPETUAL_CHECK, MOVE_LIMIT }

/** Placement games use stones 1 and 2; Xiangqi uses signed piece types. An empty cell is 0. */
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
) {
    private data class XiangqiPly(val board: List<Int>, val turn: Int, val inCheck: Boolean, val previous: XiangqiPly?)

    val revision: Int get() = moves.size + if (resigned != null) 1 else 0
    val inCheck get() = xiangqiHistory?.inCheck == true

    val legalMoves: Set<Int> by lazy {
        if (winner != null) emptySet() else Collections.unmodifiableSet(when (game) {
            BoardGame.XIANGQI -> XiangqiRules.legalMoves(board, turn)
            BoardGame.CONNECT_FOUR -> (0 until game.width).mapNotNullTo(linkedSetOf(), ::dropIn)
            else -> board.indices.filterTo(linkedSetOf()) {
                board[it] == 0 && (game != BoardGame.REVERSI || reversiFlips(board, game.width, turn, it).isNotEmpty())
            }
        })
    }

    private fun dropIn(column: Int): Int? = (game.height - 1 downTo 0)
        .firstOrNull { board[it * game.width + column] == 0 }?.let { it * game.width + column }

    fun play(stone: Int, index: Int): BoardPosition? {
        if (winner != null || stone != turn) return null
        if (game == BoardGame.XIANGQI) return playXiangqi(index)
        if (index !in board.indices || board[index] != 0) return null
        if (game == BoardGame.CONNECT_FOUR && dropIn(index % game.width) != index) return null
        val nextBoard = board.toMutableList()
        nextBoard[index] = stone
        val nextMoves = Collections.unmodifiableList(moves + index)
        val opponent = 3 - stone
        val size = game.width

        if (game != BoardGame.REVERSI) {
            val target = when (game) {
                BoardGame.GOMOKU -> 5
                BoardGame.CONNECT_FOUR -> 4
                else -> 3
            }
            val line = lineThrough(nextBoard, game.width, game.height, index, stone, target)
            return copy(
                board = Collections.unmodifiableList(nextBoard), moves = nextMoves, turn = opponent,
                winner = if (line.isNotEmpty()) stone else if (nextMoves.size == game.maxMoves) 0 else null,
                winning = Collections.unmodifiableList(line),
            )
        }

        val flips = reversiFlips(board, size, stone, index)
        if (flips.isEmpty()) return null
        for (cell in flips) nextBoard[cell] = stone
        val snapshot = Collections.unmodifiableList(nextBoard)
        if (hasReversiMove(snapshot, size, opponent)) {
            return copy(board = snapshot, moves = nextMoves, turn = opponent, passed = null)
        }
        if (hasReversiMove(snapshot, size, stone)) {
            return copy(board = snapshot, moves = nextMoves, turn = stone, passed = opponent)
        }
        val black = snapshot.count { it == 1 }
        val white = snapshot.count { it == 2 }
        val winningSide = when {
            black > white -> 1
            white > black -> 2
            else -> 0
        }
        return copy(board = snapshot, moves = nextMoves, turn = opponent, winner = winningSide, passed = null)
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
        private val reversiDirections = lineDirections + lineDirections.map { (dx, dy) -> -dx to -dy }

        fun initial(game: BoardGame): BoardPosition {
            if (game == BoardGame.XIANGQI) {
                val board = Collections.unmodifiableList(XiangqiRules.initial())
                return BoardPosition(game, board, emptyList(), 1, xiangqiHistory = XiangqiPly(board, 1, false, null))
            }
            val size = game.width
            val board = MutableList(game.cells) { 0 }
            if (game == BoardGame.REVERSI) {
                val high = size / 2
                val low = high - 1
                board[low * size + low] = 2
                board[high * size + high] = 2
                board[high * size + low] = 1
                board[low * size + high] = 1
            }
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

        private fun hasReversiMove(board: List<Int>, size: Int, stone: Int): Boolean =
            board.indices.any { board[it] == 0 && reversiFlips(board, size, stone, it).isNotEmpty() }

        private fun reversiFlips(board: List<Int>, size: Int, stone: Int, index: Int): List<Int> = buildList {
            val opponent = 3 - stone
            for ((dx, dy) in reversiDirections) {
                var x = index % size + dx
                var y = index / size + dy
                val ray = mutableListOf<Int>()
                while (x in 0 until size && y in 0 until size) {
                    val cell = y * size + x
                    if (board[cell] != opponent) {
                        if (board[cell] == stone) addAll(ray)
                        break
                    }
                    ray += cell
                    x += dx
                    y += dy
                }
            }
        }
    }
}
