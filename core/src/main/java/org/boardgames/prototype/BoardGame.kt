package org.boardgames.prototype

internal enum class BoardGame(val wireId: String, val title: String, val width: Int, val height: Int, val maxMoves: Int) {
    GOMOKU("gomoku", "五子棋", 15, 15, 225),
    REVERSI("reversi", "黑白棋", 8, 8, 60),
    TIC_TAC_TOE("tic-tac-toe", "井字棋", 3, 3, 9),
    CONNECT_FOUR("connect-four", "四子棋", 7, 6, 42),
    XIANGQI("xiangqi", "中国象棋", 9, 10, 512),
    FOOTBALL("instruction-football", "指令足球", 7, 5, 48),
    QUORIDOR("quoridor", "步步为营", 9, 9, QuoridorRules.MOVE_LIMIT),
    JUNGLE("jungle", "斗兽棋", JungleRules.WIDTH, JungleRules.HEIGHT, JungleRules.MOVE_LIMIT),
    BOXES("boxes", "点格棋", BoxesRules.DOTS, BoxesRules.DOTS, BoxesRules.EDGES),
    KALAH("kalah", "播棋", 7, 2, KalahRules.MOVE_LIMIT),
    PLANES("planes", "炸飞机", 10, 10, 199),
    BANQI("banqi", "翻翻棋", 4, 8, BanqiRules.MOVE_LIMIT),
    MINES("mines", "双人扫雷", 8, 8, 64),
    ICE("ice", "冰湖对决", 7, 7, IcePosition.LIMIT),
    DUEL("duel", "像素决斗", 2, 2, DuelPosition.LIMIT),
    PASTURE("pasture", "草地争夺战", 7, 7, PastureRules.LIMIT);

    val pairedRounds get() = this == ICE || this == DUEL

    val hidden get() = this == PLANES || this == BANQI || this == MINES

    val size get() = width // Legacy square-board callers.
    val cells get() = width * height

    fun destination(move: Int) = when (this) {
        XIANGQI -> XiangqiRules.to(move)
        JUNGLE -> JungleRules.to(move)
        PASTURE -> PastureRules.to(move)
        else -> move
    }

    companion object {
        fun fromWire(id: String): BoardGame? = entries.firstOrNull { it.wireId == id }
    }
}
