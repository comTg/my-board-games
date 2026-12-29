package org.boardgames.prototype

import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

internal enum class AiDifficulty(val title: String) {
    EASY("简单"),
    NORMAL("普通"),
    HARD("困难");

    fun description(game: BoardGame): String = when (this) {
        EASY -> if (game == BoardGame.QUORIDOR) "偏向向前赶路，偶尔放墙，适合练手。"
            else "随机选择合法走法，适合练手。"
        NORMAL -> when (game) {
            BoardGame.GOMOKU -> "会看眼前的机会和威胁。"
            BoardGame.REVERSI -> "会抢角，也会尽量限制你的落点。"
            BoardGame.TIC_TAC_TOE -> "会连三和挡三，但不计算整盘。"
            BoardGame.CONNECT_FOUR -> "会拦截连四，也会避开落子后送出的连四。"
            BoardGame.XIANGQI -> "会判断吃子、应将和眼前的交换。"
            BoardGame.FOOTBALL -> "会防你眼前的射门，也会抢门前两列。"
            BoardGame.QUORIDOR -> "会比较双方的最短路，也会阻止眼前的到线机会。"
            BoardGame.JUNGLE -> "会吃子、守穴，也会抓住一步夺穴的机会。"
            BoardGame.BOXES -> "有格就收，尽量不给你留下第三条边。"
            BoardGame.KALAH -> "优先收子、进仓，争取再播一次。"
            BoardGame.PLANES -> "沿着命中的机身寻找机头。"
            BoardGame.BANQI -> "会估算吃子得失，尽量在安全处翻棋。"
            BoardGame.MINES -> "根据单个数字找出必然的雷，避开安全格。"
            BoardGame.ICE -> "会避开断路，提防被弹进冰洞。"
            BoardGame.DUEL -> "根据双方体力选择攻守。"
            BoardGame.PASTURE -> "优先扩大羊群的数量优势。"
        }
        HARD -> when (game) {
            BoardGame.GOMOKU -> "会算连续冲四，也会尝试提前拆掉你的杀法。"
            BoardGame.REVERSI -> "会多算几步，并尝试把残局算到终局。"
            BoardGame.TIC_TAC_TOE -> "会算到终局；只要还能守和，就不会输。"
            BoardGame.CONNECT_FOUR -> "会提前布局多重威胁，并尝试算清短残局。"
            BoardGame.XIANGQI -> "会多算几步，并继续检查吃子和应将后的变化。"
            BoardGame.FOOTBALL -> "会算两回合的球路，尽量不给你留空门。"
            BoardGame.QUORIDOR -> "会往后多算几手，预判你怎样绕路或反封。"
            BoardGame.JUNGLE -> "会预判反吃和陷阱，寻找争夺兽穴的路线。"
            BoardGame.BOXES -> "会算连锁围格，有时主动让格来争取下一条长链。"
            BoardGame.KALAH -> "会算连续播种和反收，提前判断清盘时机。"
            BoardGame.PLANES -> "比较所有符合战报的阵形，优先炸最可能的机头。"
            BoardGame.BANQI -> "根据未见棋子的数量估算翻子收益，预判反吃。"
            BoardGame.MINES -> "合并相邻数字的线索，优先探查最可能藏雷的格子。"
            BoardGame.ICE -> "预判双方两轮滑行，争取更大的活动空间。"
            BoardGame.DUEL -> "会记住你亮过的招式，预判下一轮攻守。"
            BoardGame.PASTURE -> "考虑反转、行动空间和边角的安全。"
        }
    }
}

/** Uses the same legal moves, terminal results and automatic passes as normal play. */
internal object BoardAi {
    private const val FIVE = 20_000
    private val gomokuWeights = intArrayOf(0, 3, 18, 150, FIVE)
    private val gomokuWindows = GomokuThreatSearch.windowsThrough

    fun chooseMove(
        position: BoardPosition,
        difficulty: AiDifficulty,
        random: Random = Random.Default,
        checkCancelled: () -> Unit = {},
    ): Int? {
        checkCancelled()
        if (position.winner != null) return null
        if (difficulty == AiDifficulty.EASY && (position.rules == null || position.game.hidden)) {
            val moves = if (position.game == BoardGame.GOMOKU) gomokuCandidates(position) else position.legalMoves
            return moves.randomOrNull(random)
        }
        val hard = difficulty == AiDifficulty.HARD
        return when (position.game) {
            BoardGame.GOMOKU -> chooseGomoku(position, hard, checkCancelled)
            BoardGame.REVERSI -> ReversiAi.chooseMove(position, hard, checkCancelled)
            BoardGame.TIC_TAC_TOE -> TicTacToeAi.chooseMove(position, hard, checkCancelled)
            BoardGame.CONNECT_FOUR -> ConnectFourAi.chooseMove(position, hard, checkCancelled)
            BoardGame.XIANGQI -> XiangqiAi.chooseMove(position, hard, checkCancelled)
            BoardGame.FOOTBALL -> null
            BoardGame.ICE, BoardGame.DUEL -> RoundAi.choose(position, 2, difficulty, random, checkCancelled)
            BoardGame.PASTURE -> PastureAi.choose(position.rules as PasturePosition, difficulty, random, checkCancelled)
            BoardGame.PLANES -> HiddenAi.planes(position.rules as PlanesPosition, random, hard, checkCancelled)
            BoardGame.BANQI -> HiddenAi.banqi(position.rules as BanqiPosition, random, hard, checkCancelled)
            BoardGame.MINES -> HiddenAi.mines(position.rules as MinesPosition, random, hard)
            BoardGame.QUORIDOR -> QuoridorAi.choose(checkNotNull(position.quoridor), difficulty, random, checkCancelled)
            BoardGame.JUNGLE -> JungleAi.choose(checkNotNull(position.jungle), difficulty, random, checkCancelled)
            BoardGame.BOXES -> BoxesAi.choose(checkNotNull(position.boxes), difficulty, random, checkCancelled)
            BoardGame.KALAH -> KalahAi.choose(checkNotNull(position.kalah), difficulty, random, checkCancelled)
        }
    }

    private fun chooseGomoku(position: BoardPosition, hard: Boolean, checkCancelled: () -> Unit): Int? {
        val side = position.turn
        val depth = if (hard) 3 else 2
        val width = if (hard) 10 else 6
        val search = BoardSearch(side, checkCancelled, { orderedGomokuMoves(it, width) }, { evaluateGomoku(it, side) })
        if (hard && position.moves.size >= 5) {
            val tactics = GomokuThreatSearch(position.board, checkCancelled)
            tactics.win(side)?.let { return it }
            tactics.defenses(side, width) {
                // Defensive points are not limited to the ordinary top-ten shortlist.
                gomokuScores(position, side).sortedByDescending { it.attack + it.defense }.map { it.cell }
            }?.let { return search.choose(position, depth, it) }
        }
        return search.choose(position, depth)
    }

    private fun orderedGomokuMoves(position: BoardPosition, width: Int): List<Int> {
        val choices = gomokuScores(position, position.turn)
        val wins = choices.filter { it.attack >= FIVE }
        val blocks = choices.filter { it.defense >= FIVE }
        // Never trim an immediate win or a move that blocks an immediate loss.
        return (when {
            wins.isNotEmpty() -> wins
            blocks.isNotEmpty() -> blocks
            else -> choices.sortedByDescending { it.attack + it.defense }.take(width)
        }).map { it.cell }
    }

    private fun evaluateGomoku(position: BoardPosition, side: Int): Int {
        val choices = gomokuScores(position, position.turn)
        val own = choices.maxOfOrNull { it.attack } ?: 0
        val foe = choices.maxOfOrNull { it.defense } ?: 0
        val score = 2 * own - foe
        return if (position.turn == side) score else -score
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
