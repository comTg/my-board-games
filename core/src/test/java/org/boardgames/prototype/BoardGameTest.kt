package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoardGameTest {
    @Test fun wireIdsAreExactAndGameMetadataMatchesTheRules() {
        val games = mapOf(
            "gomoku" to BoardGame.GOMOKU,
            "reversi" to BoardGame.REVERSI,
            "tic-tac-toe" to BoardGame.TIC_TAC_TOE,
            "connect-four" to BoardGame.CONNECT_FOUR,
            "xiangqi" to BoardGame.XIANGQI,
            "instruction-football" to BoardGame.FOOTBALL,
            "quoridor" to BoardGame.QUORIDOR,
            "jungle" to BoardGame.JUNGLE,
            "boxes" to BoardGame.BOXES,
            "kalah" to BoardGame.KALAH,
            "planes" to BoardGame.PLANES,
            "banqi" to BoardGame.BANQI,
            "mines" to BoardGame.MINES,
            "ice" to BoardGame.ICE,
            "duel" to BoardGame.DUEL,
            "pasture" to BoardGame.PASTURE,
        )
        assertEquals(BoardGame.entries.toSet(), games.values.toSet())
        for ((id, game) in games) {
            assertEquals(game, BoardGame.fromWire(id))
            assertEquals(id, game.wireId)
            assertNull(BoardGame.fromWire(id.uppercase()))
            assertNull(BoardGame.fromWire("$id "))
        }
        assertNull(BoardGame.fromWire(""))
        assertEquals(listOf("五子棋", "黑白棋", "井字棋", "四子棋", "中国象棋", "指令足球", "步步为营", "斗兽棋", "点格棋", "播棋", "炸飞机", "翻翻棋", "双人扫雷",
            "冰湖对决", "像素决斗", "草地争夺战"),
            games.values.map { it.title })
        assertEquals(listOf(15 to 15, 8 to 8, 3 to 3, 7 to 6, 9 to 10, 7 to 5, 9 to 9, 7 to 9, 5 to 5, 7 to 2, 10 to 10, 4 to 8, 8 to 8,
            7 to 7, 2 to 2, 7 to 7),
            games.values.map { it.width to it.height })
        assertEquals(listOf(225, 60, 9, 42, 512, 48, 256, 256, 40, 512, 199, 1024, 64, 30, 20, 200), games.values.map { it.maxMoves })
    }
}
