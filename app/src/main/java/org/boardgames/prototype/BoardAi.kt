package org.boardgames.prototype

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

internal enum class AiDifficulty(val title: String, val description: String) {
    EASY("简单", "随机选择落点，适合练手。"),
    NORMAL("普通", "会看眼前的机会和威胁。"),
    HARD("困难", "会多算几步，井字棋不放水。"),
}

/** Uses the same legal moves, terminal results and automatic passes as normal play. */
internal object BoardAi {
    private const val MATE = 1_000_000
    private const val FIVE = 20_000
    private val ticLines = arrayOf(
        intArrayOf(0, 1, 2), intArrayOf(3, 4, 5), intArrayOf(6, 7, 8),
        intArrayOf(0, 3, 6), intArrayOf(1, 4, 7), intArrayOf(2, 5, 8),
        intArrayOf(0, 4, 8), intArrayOf(2, 4, 6),
    )
    private val ticOrder = listOf(4, 0, 2, 6, 8, 1, 3, 5, 7)
    private val ticWeights = intArrayOf(0, 1, 6, 0)
    private val gomokuWeights = intArrayOf(0, 3, 18, 150, FIVE)
    private val gomokuWindows = GomokuThreatSearch.windowsThrough

    // Connect Four lines are shared by the leaf evaluation and tactical move ordering.
    private val connectLines = BoardGame.CONNECT_FOUR.let { game ->
        buildList {
            for (y in 0 until game.height) for (x in 0 until game.width) {
                for ((dx, dy) in listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1)) {
                    if (x + 3 * dx !in 0 until game.width || y + 3 * dy !in 0 until game.height) continue
                    add(IntArray(4) { (y + it * dy) * game.width + x + it * dx })
                }
            }
        }
    }
    private val connectLinesThrough = BoardGame.CONNECT_FOUR.let { game ->
        Array(game.width * game.height) { cell -> connectLines.filter { cell in it } }
    }
    private val connectWeights = intArrayOf(0, 2, 12, 60, 0)

    fun chooseMove(
        position: BoardPosition,
        difficulty: AiDifficulty,
        random: Random = Random.Default,
        checkCancelled: () -> Unit = {},
    ): Int? {
        checkCancelled()
        if (position.winner != null) return null
        if (difficulty == AiDifficulty.EASY) {
            val moves = if (position.game == BoardGame.GOMOKU) gomokuCandidates(position) else position.legalMoves
            return moves.randomOrNull(random)
        }
        val hard = difficulty == AiDifficulty.HARD
        val (depth, nodeBudget) = when (position.game) {
            BoardGame.CONNECT_FOUR -> if (hard) 7 to 12_000 else 3 to 1_600
            BoardGame.XIANGQI -> if (hard) 4 to 3_500 else 2 to 450
            BoardGame.GOMOKU -> (if (hard) 3 else 2) to null
            BoardGame.REVERSI -> (if (!hard) 2 else if (position.game.maxMoves - position.moves.size <= 6) 6 else 4) to null
            BoardGame.TIC_TAC_TOE -> (if (hard) position.legalMoves.size else 2) to null
        }
        val width = if (hard) 10 else 6
        val search = Search(position.turn, width, checkCancelled, nodeBudget)
        if (hard && position.game == BoardGame.GOMOKU && position.moves.size >= 5) {
            val tactics = GomokuThreatSearch(position.board, checkCancelled)
            tactics.win(position.turn)?.let { return it }
            tactics.defenses(position.turn, width) {
                // Defensive points are not limited to the ordinary top-ten shortlist.
                gomokuScores(position, position.turn).sortedByDescending { it.attack + it.defense }.map { it.cell }
            }?.let { return search.choose(position, depth, it) }
        }
        return search.choose(position, depth)
    }

    private object SearchLimit : RuntimeException(null, null, false, false)

    private class Search(
        val ai: Int,
        val gomokuWidth: Int,
        val checkCancelled: () -> Unit,
        private var remaining: Int?,
    ) {
        fun choose(position: BoardPosition, depth: Int, moves: List<Int> = orderedMoves(position)): Int? {
            var choice = moves.firstOrNull() ?: return null
            // A partially searched iteration cannot fairly compare all root moves.
            val depths = if (remaining == null) depth..depth else 1..depth
            for (ply in depths) {
                val ordered = if (choice == moves.first()) moves else listOf(choice) + moves.filter { it != choice }
                var best = -Int.MAX_VALUE
                var candidate = choice
                try {
                    for (move in ordered) {
                        val score = scoreMove(position, move, ply - 1, best, Int.MAX_VALUE)
                        if (score > best) {
                            best = score
                            candidate = move
                        }
                    }
                } catch (_: SearchLimit) {
                    break
                }
                choice = candidate
                // A proven win or unavoidable loss cannot change with a deeper search.
                if (abs(best) >= MATE) break
            }
            return choice
        }

        private fun scoreMove(position: BoardPosition, move: Int, depth: Int, alpha: Int, beta: Int): Int {
            checkCancelled()
            remaining?.let {
                if (it == 0) throw SearchLimit
                remaining = it - 1
            }
            val next = checkNotNull(position.play(position.turn, move))
            return score(next, depth, alpha, beta)
        }

        private fun score(position: BoardPosition, depth: Int, alpha: Int, beta: Int): Int {
            position.winner?.let { return if (it == 0) 0 else if (it == ai) MATE + depth else -MATE - depth }
            if (depth == 0) return evaluate(position)
            // Reversi can leave the same side to move when the opponent has to pass.
            val maximizing = position.turn == ai
            var low = alpha
            var high = beta
            var best = if (maximizing) -Int.MAX_VALUE else Int.MAX_VALUE
            for (move in orderedMoves(position)) {
                val score = scoreMove(position, move, depth - 1, low, high)
                if (maximizing) {
                    best = max(best, score)
                    low = max(low, best)
                } else {
                    best = min(best, score)
                    high = min(high, best)
                }
                if (low >= high) break
            }
            return best
        }

        private fun orderedMoves(position: BoardPosition): List<Int> = when (position.game) {
            BoardGame.CONNECT_FOUR -> rankMoves(position.legalMoves) { connectMoveValue(position, it) }
            BoardGame.XIANGQI -> rankMoves(position.legalMoves) { xiangqiMoveValue(position.board, it) }
            BoardGame.TIC_TAC_TOE -> ticOrder.filter { it in position.legalMoves }
            BoardGame.REVERSI -> position.legalMoves.sortedByDescending { reversiValue(position.board, it, position.turn) }
            BoardGame.GOMOKU -> {
                val choices = gomokuScores(position, position.turn)
                val wins = choices.filter { it.attack >= FIVE }
                val blocks = choices.filter { it.defense >= FIVE }
                // Never trim an immediate win or a move that blocks an immediate loss.
                (when {
                    wins.isNotEmpty() -> wins
                    blocks.isNotEmpty() -> blocks
                    else -> choices.sortedByDescending { it.attack + it.defense }.take(gomokuWidth)
                }).map { it.cell }
            }
        }

        private fun evaluate(position: BoardPosition): Int = when (position.game) {
            BoardGame.CONNECT_FOUR -> evaluateConnect(position, ai)
            BoardGame.XIANGQI -> evaluateXiangqi(position, ai)
            BoardGame.TIC_TAC_TOE -> ticLines.sumOf { line ->
                val own = line.count { position.board[it] == ai }
                val foe = line.count { position.board[it] == 3 - ai }
                when {
                    foe == 0 -> ticWeights[own]
                    own == 0 -> -ticWeights[foe]
                    else -> 0
                }
            }
            BoardGame.REVERSI -> {
                val board = position.board
                val disks = board.indices.sumOf { cell ->
                    val stone = board[cell]
                    if (stone == 0) 0 else reversiValue(board, cell, stone) * if (stone == ai) 1 else -1
                }
                disks + 2 * position.legalMoves.size * if (position.turn == ai) 1 else -1
            }
            BoardGame.GOMOKU -> {
                val choices = gomokuScores(position, position.turn)
                val own = choices.maxOfOrNull { it.attack } ?: 0
                val foe = choices.maxOfOrNull { it.defense } ?: 0
                val score = 2 * own - foe
                if (position.turn == ai) score else -score
            }
        }
    }

    private fun rankMoves(moves: Set<Int>, value: (Int) -> Int): List<Int> =
        moves.map { it to value(it) }.sortedByDescending { it.second }.map { it.first }

    private fun connectMoveValue(position: BoardPosition, move: Int): Int {
        val board = position.board
        val own = position.turn
        var value = connectCenter(position.game.width, move)
        for (line in connectLinesThrough[move]) {
            var friendly = 0
            var opposing = 0
            for (cell in line) {
                val stone = board[cell]
                if (stone == own) friendly++ else if (stone != 0) opposing++
            }
            if (friendly == 3) return 100_000
            if (opposing == 3) value += 10_000
            if (opposing == 0) value += connectWeights[friendly + 1]
            if (friendly == 0) value += connectWeights[opposing]
        }
        return value
    }

    private fun connectCenter(width: Int, cell: Int): Int = width / 2 - abs(cell % width - width / 2)

    private fun evaluateConnect(position: BoardPosition, ai: Int): Int {
        val board = position.board
        var value = 0
        for (cell in board.indices) {
            if (board[cell] == ai) value += 3 * connectCenter(position.game.width, cell)
            else if (board[cell] != 0) value -= 3 * connectCenter(position.game.width, cell)
        }
        for (line in connectLines) {
            var own = 0
            var foe = 0
            var gap = -1
            for (cell in line) {
                val stone = board[cell]
                if (stone == ai) own++ else if (stone != 0) foe++ else gap = cell
            }
            if (own != 0 && foe != 0) continue
            value += connectWeights[own] - connectWeights[foe]
            // A three with a supported gap matters more than a floating threat. Give the
            // side to move extra weight so a horizon cutoff does not discount its win.
            if (gap >= 0 && (own == 3 || foe == 3) &&
                (gap + position.game.width >= board.size || board[gap + position.game.width] != 0)
            ) {
                val threatSide = if (own == 3) ai else 3 - ai
                val threat = if (position.turn == threatSide) 450 else 120
                value += if (own == 3) threat else -threat
            }
        }
        return value
    }

    // Indexed by absolute piece type; the general is never traded for another piece.
    private val xiangqiMaterial = intArrayOf(0, 10_000, 120, 120, 410, 900, 450, 100)

    private fun xiangqiMoveValue(board: List<Int>, move: Int): Int {
        val from = XiangqiRules.from(move)
        val to = XiangqiRules.to(move)
        val piece = board[from]
        val capture = if (board[to] == 0) 0 else 10 * xiangqiMaterial[abs(board[to])] - xiangqiMaterial[abs(piece)]
        // Consider high-value captures first and cheaper attackers first for equal victims.
        return capture + xiangqiPlacement(piece, to) - xiangqiPlacement(piece, from)
    }

    private fun evaluateXiangqi(position: BoardPosition, ai: Int): Int {
        val board = position.board
        var value = 0
        for (cell in board.indices) {
            val piece = board[cell]
            if (piece == 0) continue
            val score = xiangqiMaterial[abs(piece)] + xiangqiPlacement(piece, cell)
            value += if (XiangqiRules.side(piece) == ai) score else -score
        }
        if (position.inCheck) value += if (position.turn == ai) -40 else 40
        return value
    }

    private fun xiangqiPlacement(piece: Int, cell: Int): Int {
        val width = XiangqiRules.WIDTH
        val height = XiangqiRules.HEIGHT
        val y = cell / width
        val advance = if (XiangqiRules.side(piece) == 1) height - 1 - y else y
        val center = width / 2 - abs(cell % width - width / 2)
        return when (abs(piece)) {
            XiangqiRules.GENERAL -> 3 * center - 8 * advance
            XiangqiRules.SOLDIER -> 4 * advance + if (advance >= height / 2) 26 + 5 * center else 0
            XiangqiRules.HORSE -> 9 * center + 5 * min(advance, height - 1 - advance)
            XiangqiRules.CHARIOT -> 4 * center + 3 * advance
            XiangqiRules.CANNON -> 7 * center + 3 * min(advance, height - 1 - advance)
            else -> 0
        }
    }

    private fun reversiValue(board: List<Int>, cell: Int, stone: Int): Int {
        val edge = BoardGame.REVERSI.size - 1
        val x = cell % (edge + 1)
        val y = cell / (edge + 1)
        val dx = min(x, edge - x)
        val dy = min(y, edge - y)
        if (dx == 0 && dy == 0) return 80
        if (dx <= 1 && dy <= 1) {
            val corner = (if (y <= 1) 0 else edge) * (edge + 1) + if (x <= 1) 0 else edge
            return if (board[corner] == stone) 9 else if (dx == dy) -24 else -12
        }
        return if (dx == 0 || dy == 0) 9 else 1
    }

    private data class GomokuScore(val cell: Int, val attack: Int, val defense: Int)

    private fun gomokuScores(position: BoardPosition, stone: Int): List<GomokuScore> =
        gomokuCandidates(position).map { cell ->
            var attack = 0
            var defense = 0
            for (line in gomokuWindows[cell]) {
                var own = 0
                var foe = 0
                for (index in line) {
                    val occupant = position.board[index]
                    if (occupant == stone) own++ else if (occupant != 0) foe++
                }
                if (foe == 0) attack += gomokuWeights[own]
                if (own == 0) defense += gomokuWeights[foe]
            }
            GomokuScore(cell, attack, defense)
        }

    private fun gomokuCandidates(position: BoardPosition): List<Int> {
        val board = position.board
        val size = position.game.size
        if (position.moves.isEmpty()) return listOf(board.size / 2)
        val nearStone = BooleanArray(board.size)
        for (cell in position.moves) {
            val x = cell % size
            val y = cell / size
            for (ny in max(0, y - 2)..min(size - 1, y + 2)) {
                for (nx in max(0, x - 2)..min(size - 1, x + 2)) nearStone[ny * size + nx] = true
            }
        }
        return board.indices.filter { nearStone[it] && board[it] == 0 }
    }
}
