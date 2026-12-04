package org.boardgames.prototype

import kotlin.math.abs

internal object XiangqiRules {
    const val WIDTH = 9
    const val HEIGHT = 10
    const val CELLS = WIDTH * HEIGHT

    const val GENERAL = 1
    const val ADVISOR = 2
    const val ELEPHANT = 3
    const val HORSE = 4
    const val CHARIOT = 5
    const val CANNON = 6
    const val SOLDIER = 7

    private val orthogonal = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
    private val diagonal = arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
    private val elephantSteps = arrayOf(-2 to -2, -2 to 2, 2 to -2, 2 to 2)
    private val horseSteps = arrayOf(
        -2 to -1, -2 to 1, 2 to -1, 2 to 1, -1 to -2, -1 to 2, 1 to -2, 1 to 2,
    )

    fun initial(): List<Int> {
        val backRank = intArrayOf(CHARIOT, HORSE, ELEPHANT, ADVISOR, GENERAL, ADVISOR, ELEPHANT, HORSE, CHARIOT)
        return MutableList(CELLS) { 0 }.apply {
            for (col in backRank.indices) {
                this[cell(0, col)] = -backRank[col]
                this[cell(9, col)] = backRank[col]
            }
            for (col in intArrayOf(1, 7)) {
                this[cell(2, col)] = -CANNON
                this[cell(7, col)] = CANNON
            }
            for (col in 0 until WIDTH step 2) {
                this[cell(3, col)] = -SOLDIER
                this[cell(6, col)] = SOLDIER
            }
        }
    }

    fun side(piece: Int): Int = when {
        piece > 0 -> 1
        piece < 0 -> 2
        else -> 0
    }

    fun encode(from: Int, to: Int): Int = from * CELLS + to
    fun from(move: Int): Int = move / CELLS
    fun to(move: Int): Int = move % CELLS

    fun legalMoves(board: List<Int>, side: Int, capturesOnly: Boolean = false): Set<Int> {
        val moves = mutableSetOf<Int>()
        visitLegalMoves(board, side, capturesOnly) { source, target -> moves.add(encode(source, target)) }
        return moves
    }

    fun hasLegalMove(board: List<Int>, side: Int): Boolean {
        visitLegalMoves(board, side) { _, _ -> return true }
        return false
    }

    fun isLegal(board: List<Int>, side: Int, move: Int): Boolean {
        if (side !in 1..2 || move !in 0 until CELLS * CELLS) return false
        val source = from(move)
        val target = to(move)
        val piece = board[source]
        if (side(piece) != side || !canLand(board[target], side)) return false
        val cells = board.toIntArray()
        if (!canReach(cells, source, target, piece)) return false
        val general = cells.indexOf(signed(GENERAL, side))
        return general >= 0 && keepsGeneralSafe(cells, side, general, source, target)
    }

    /** Move is assumed to have been validated; never modifies the input board. */
    fun apply(board: List<Int>, move: Int): List<Int> {
        val source = from(move)
        val target = to(move)
        return board.toMutableList().apply {
            this[target] = this[source]
            this[source] = 0
        }
    }

    fun inCheck(board: List<Int>, side: Int): Boolean {
        if (side !in 1..2) return false
        val cells = board.toIntArray()
        val general = cells.indexOf(signed(GENERAL, side))
        return general < 0 || attacked(cells, general, side)
    }

    private inline fun visitLegalMoves(board: List<Int>, side: Int, capturesOnly: Boolean = false, visit: (Int, Int) -> Unit) {
        if (side !in 1..2) return
        val cells = board.toIntArray()
        val general = cells.indexOf(signed(GENERAL, side))
        if (general < 0) return
        for (source in cells.indices) {
            val piece = cells[source]
            if (side(piece) != side) continue
            visitDestinations(cells, source, piece, side) { target ->
                if ((!capturesOnly || cells[target] != 0) && keepsGeneralSafe(cells, side, general, source, target)) {
                    visit(source, target)
                }
            }
        }
    }

    private inline fun visitDestinations(cells: IntArray, source: Int, piece: Int, side: Int, visit: (Int) -> Unit) {
        val row = source / WIDTH
        val col = source % WIDTH
        val kind = abs(piece)
        if (kind == CHARIOT || kind == CANNON) {
            for ((dr, dc) in orthogonal) {
                var r = row + dr
                var c = col + dc
                var screened = false
                while (onBoard(r, c)) {
                    val target = cell(r, c)
                    val occupant = cells[target]
                    if (kind == CHARIOT) {
                        if (canLand(occupant, side)) visit(target)
                        if (occupant != 0) break
                    } else if (screened) {
                        if (occupant != 0) {
                            if (canLand(occupant, side)) visit(target)
                            break
                        }
                    } else if (occupant == 0) {
                        visit(target)
                    } else {
                        screened = true
                    }
                    r += dr
                    c += dc
                }
            }
        } else {
            val steps = when (kind) {
                GENERAL, SOLDIER -> orthogonal
                ADVISOR -> diagonal
                ELEPHANT -> elephantSteps
                HORSE -> horseSteps
                else -> return
            }
            for ((dr, dc) in steps) {
                val r = row + dr
                val c = col + dc
                if (!onBoard(r, c)) continue
                val target = cell(r, c)
                if (canLand(cells[target], side) && canStep(cells, source, target, kind, side)) visit(target)
            }
        }
    }

    private fun canReach(cells: IntArray, source: Int, target: Int, piece: Int): Boolean {
        val kind = abs(piece)
        if (kind != CHARIOT && kind != CANNON) return canStep(cells, source, target, kind, side(piece))
        val row = source / WIDTH
        val col = source % WIDTH
        val targetRow = target / WIDTH
        val targetCol = target % WIDTH
        if (source == target || (row != targetRow && col != targetCol)) return false
        val step = (targetRow.compareTo(row) * WIDTH) + targetCol.compareTo(col)
        val requiredScreens = if (kind == CANNON && cells[target] != 0) 1 else 0
        var screens = 0
        var cursor = source + step
        while (cursor != target) {
            if (cells[cursor] != 0 && ++screens > requiredScreens) return false
            cursor += step
        }
        return screens == requiredScreens
    }

    private fun canStep(cells: IntArray, source: Int, target: Int, kind: Int, side: Int): Boolean {
        val row = source / WIDTH
        val col = source % WIDTH
        val targetRow = target / WIDTH
        val targetCol = target % WIDTH
        val dr = targetRow - row
        val dc = targetCol - col
        return when (kind) {
            GENERAL -> abs(dr) + abs(dc) == 1 && inPalace(targetRow, targetCol, side)
            ADVISOR -> abs(dr) == 1 && abs(dc) == 1 && inPalace(targetRow, targetCol, side)
            ELEPHANT -> abs(dr) == 2 && abs(dc) == 2 && !acrossRiver(targetRow, side) &&
                cells[cell(row + dr / 2, col + dc / 2)] == 0
            HORSE -> ((abs(dr) == 2 && abs(dc) == 1) || (abs(dr) == 1 && abs(dc) == 2)) &&
                cells[cell(row + dr / 2, col + dc / 2)] == 0
            SOLDIER -> (dc == 0 && dr == if (side == 1) -1 else 1) ||
                (dr == 0 && abs(dc) == 1 && acrossRiver(row, side))
            else -> false
        }
    }

    private fun keepsGeneralSafe(cells: IntArray, side: Int, general: Int, source: Int, target: Int): Boolean {
        val piece = cells[source]
        val captured = cells[target]
        cells[source] = 0
        cells[target] = piece
        val safe = !attacked(cells, if (source == general) target else general, side)
        cells[source] = piece
        cells[target] = captured
        return safe
    }

    // Reverse the possible attacks from the general's square, rather than generating enemy moves.
    private fun attacked(cells: IntArray, general: Int, side: Int): Boolean {
        val enemy = 3 - side
        val row = general / WIDTH
        val col = general % WIDTH
        val enemyChariot = signed(CHARIOT, enemy)
        val enemyCannon = signed(CANNON, enemy)
        val enemyGeneral = signed(GENERAL, enemy)
        for ((dr, dc) in orthogonal) {
            var r = row + dr
            var c = col + dc
            var screened = false
            while (onBoard(r, c)) {
                val occupant = cells[cell(r, c)]
                if (occupant != 0) {
                    if (screened) {
                        if (occupant == enemyCannon) return true
                        break
                    }
                    if (occupant == enemyChariot || (dc == 0 && occupant == enemyGeneral)) return true
                    screened = true
                }
                r += dr
                c += dc
            }
        }
        return attackedByStep(cells, general, enemy, SOLDIER, orthogonal) ||
            attackedByStep(cells, general, enemy, HORSE, horseSteps) ||
            attackedByStep(cells, general, enemy, GENERAL, orthogonal) ||
            attackedByStep(cells, general, enemy, ADVISOR, diagonal) ||
            attackedByStep(cells, general, enemy, ELEPHANT, elephantSteps)
    }

    private fun attackedByStep(cells: IntArray, target: Int, enemy: Int, kind: Int, steps: Array<Pair<Int, Int>>): Boolean {
        val piece = signed(kind, enemy)
        val row = target / WIDTH
        val col = target % WIDTH
        for ((dr, dc) in steps) {
            val r = row + dr
            val c = col + dc
            if (!onBoard(r, c)) continue
            val source = cell(r, c)
            if (cells[source] == piece && canStep(cells, source, target, kind, enemy)) return true
        }
        return false
    }

    // The opposing general is an attack target for check detection, never a legal capture.
    // A player with no legal response loses with their general still on the board.
    private fun canLand(piece: Int, side: Int): Boolean = side(piece) != side && abs(piece) != GENERAL
    private fun signed(kind: Int, side: Int): Int = if (side == 1) kind else -kind
    private fun cell(row: Int, col: Int): Int = row * WIDTH + col
    private fun onBoard(row: Int, col: Int): Boolean = row in 0 until HEIGHT && col in 0 until WIDTH
    private fun acrossRiver(row: Int, side: Int): Boolean = if (side == 1) row < HEIGHT / 2 else row >= HEIGHT / 2
    private fun inPalace(row: Int, col: Int, side: Int): Boolean =
        col in 3..5 && (if (side == 1) row in 7..9 else row in 0..2)
}
