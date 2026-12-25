package org.boardgames.prototype

import kotlin.math.abs

internal object ConnectFourAi {
    private const val HARD_NODE_BUDGET = 20_000
    private const val HARD_DEPTH = 10
    private const val ENDGAME_CELLS = 12
    private const val NORMAL_DEPTH = 3
    private const val NORMAL_NODE_BUDGET = 1_600

    private val game = BoardGame.CONNECT_FOUR
    private val width = game.width
    private val cellBits = LongArray(game.cells) { 1L shl it }
    private val center = IntArray(game.cells) { width / 2 - abs(it % width - width / 2) }
    private val lines = buildList {
        val directions = listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1)
        for (y in 0 until game.height) for (x in 0 until width) {
            for ((dx, dy) in directions) {
                if (x + 3 * dx !in 0 until width || y + 3 * dy !in 0 until game.height) continue
                var mask = 0L
                for (step in 0..3) mask = mask or cellBits[(y + step * dy) * width + x + step * dx]
                add(mask)
            }
        }
    }.toLongArray()
    private val linesThrough = Array(game.cells) { cell ->
        lines.filter { it and cellBits[cell] != 0L }.toLongArray()
    }
    private val openLineValue = intArrayOf(0, 2, 10, 0, 0)
    private val disruptionValue = intArrayOf(0, 1, 6, 0, 0)

    fun chooseMove(position: BoardPosition, hard: Boolean, checkCancelled: () -> Unit): Int? {
        checkCancelled()
        if (position.winner != null) return null
        val moves = orderedMoves(position)
        // A single winning, forced defensive, or otherwise safe move needs no search.
        if (moves.size <= 1) return moves.firstOrNull()
        val remaining = game.maxMoves - position.moves.size
        val maxDepth = when {
            !hard -> minOf(NORMAL_DEPTH, remaining)
            remaining <= ENDGAME_CELLS -> remaining // Aim to solve short endings within the same budget.
            else -> HARD_DEPTH
        }
        val side = position.turn
        return BoardSearch(
            side = side,
            checkCancelled = checkCancelled,
            orderedMoves = ::orderedMoves,
            evaluate = { evaluate(it, side) },
            nodeBudget = if (hard) HARD_NODE_BUDGET else NORMAL_NODE_BUDGET,
            cachePositions = hard,
        ).choose(position, maxDepth, moves)
    }

    // Use masks only for AI analysis; BoardPosition supplies legal drops and executes every move.
    private class Threats(position: BoardPosition) {
        var own = 0L
            private set
        var foe = 0L
            private set
        var playable = 0L
            private set
        var ownWins = 0L
            private set
        var foeWins = 0L
            private set
        var value = 0
            private set

        init {
            for (cell in position.board.indices) {
                val stone = position.board[cell]
                if (stone == position.turn) {
                    own = own or cellBits[cell]
                    value += 3 * center[cell]
                } else if (stone != 0) {
                    foe = foe or cellBits[cell]
                    value -= 3 * center[cell]
                }
            }
            for (move in position.legalMoves) playable = playable or cellBits[move]
            for (line in lines) {
                val friendly = own and line
                val enemy = foe and line
                if (friendly != 0L && enemy != 0L) continue
                val count = (friendly or enemy).countOneBits()
                if (count == 3) {
                    // Count a winning cell once, even if two lines cross there.
                    if (friendly != 0L) ownWins = ownWins or (line xor friendly)
                    else foeWins = foeWins or (line xor enemy)
                } else if (friendly != 0L) {
                    value += openLineValue[count]
                } else {
                    value -= openLineValue[count]
                }
            }
        }
    }

    private fun orderedMoves(position: BoardPosition): List<Int> {
        val threats = Threats(position)
        val winning = threats.ownWins and threats.playable
        if (winning != 0L) {
            return listOf(position.legalMoves.filter { cellBits[it] and winning != 0L }.maxBy { center[it] })
        }
        val enemyPlayable = threats.foeWins and threats.playable
        // Indices increase downward: a drop one row below a winning cell unlocks it.
        val notUnderEnemyWin = threats.playable and (threats.foeWins shl width).inv()
        val safe = when (enemyPlayable.countOneBits()) {
            0 -> notUnderEnemyWin
            1 -> notUnderEnemyWin and enemyPlayable
            else -> 0L
        }
        // If even blocking loses (or there are two winning replies), keep legal moves so
        // search can reach the terminal result rather than mistake this for a no-move node.
        val candidates = if (safe != 0L) safe else threats.playable
        return position.legalMoves.filter { cellBits[it] and candidates != 0L }
            .map { it to moveValue(it, threats) }.sortedByDescending { it.second }.map { it.first }
    }

    private fun moveValue(move: Int, threats: Threats): Int {
        val bit = cellBits[move]
        val above = bit ushr width
        val nextPlayable = (threats.playable xor bit) or above
        var value = 2 * center[move]
        var newWins = 0L
        for (line in linesThrough[move]) {
            val friendly = threats.own and line
            val enemy = threats.foe and line
            if (enemy == 0L) {
                when (friendly.countOneBits()) {
                    2 -> newWins = newWins or (line xor (friendly or bit))
                    1 -> value += 3
                    0 -> value++
                }
            } else if (friendly == 0L) {
                value += disruptionValue[enemy.countOneBits()]
            }
        }
        return value + threatValue(newWins, nextPlayable, playableValue = 32, nearValue = 12, distantValue = 4)
    }

    private fun evaluate(position: BoardPosition, side: Int): Int {
        val threats = Threats(position)
        val ownPlayable = (threats.ownWins and threats.playable).countOneBits()
        val foePlayable = (threats.foeWins and threats.playable).countOneBits()
        // The mover can use a playable win immediately; the defender needs two distinct
        // playable wins to make blocking impossible. Search, not the heuristic, proves mates.
        val urgency = (if (ownPlayable > 0) 700 + 70 * ownPlayable else 0) - when (foePlayable) {
            0 -> 0
            1 -> 120
            else -> 700
        }
        val value = threats.value + urgency +
            threatValue(threats.ownWins, threats.playable, 0, 36, 12) -
            threatValue(threats.foeWins, threats.playable, 0, 36, 12)
        return if (position.turn == side) value else -value
    }

    private fun threatValue(wins: Long, playable: Long, playableValue: Int, nearValue: Int, distantValue: Int): Int {
        val oneSupportAway = playable ushr width
        return playableValue * (wins and playable).countOneBits() +
            nearValue * (wins and oneSupportAway).countOneBits() +
            distantValue * (wins and (playable or oneSupportAway).inv()).countOneBits()
    }
}
