package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QijianCodeTest {
    private val peer = "a".repeat(64)
    private val token = "b".repeat(32)

    @Test fun preservesExistingPairingAndGomokuCodes() {
        val pairing = QijianCode(peer, token)
        val gomoku = QijianCode(peer, token, BoardGame.GOMOKU)
        assertEquals("QJ-P1.$peer.$token", pairing.toString())
        assertEquals("QJ-G1.$peer.$token", gomoku.toString())
        assertEquals(pairing, QijianCode.parse(" ${pairing}\n"))
        assertEquals(gomoku, QijianCode.parse(gomoku.toString()))
    }

    @Test fun newRoomsRoundTripWithTheirOwnGameTypes() {
        for ((game, wireId) in listOf(
            BoardGame.REVERSI to "reversi", BoardGame.TIC_TAC_TOE to "tic-tac-toe",
            BoardGame.CONNECT_FOUR to "connect-four", BoardGame.XIANGQI to "xiangqi",
            BoardGame.FOOTBALL to "instruction-football", BoardGame.QUORIDOR to "quoridor",
            BoardGame.JUNGLE to "jungle", BoardGame.BOXES to "boxes", BoardGame.KALAH to "kalah",
            BoardGame.PLANES to "planes", BoardGame.BANQI to "banqi", BoardGame.MINES to "mines",
            BoardGame.ICE to "ice", BoardGame.DUEL to "duel", BoardGame.PASTURE to "pasture",
        )) {
            val code = QijianCode(peer, token, game)
            assertEquals("QJ-G2.$wireId.$peer.$token", code.toString())
            assertEquals(code, QijianCode.parse(code.toString()))
        }
    }

    @Test fun rejectsMissingUnknownOrMisplacedGameTypesAndInvalidCredentials() {
        for (text in listOf(
            "QJ-G2.$peer.$token",
            "QJ-G2.unknown.$peer.$token",
            "QJ-G2.gomoku.$peer.$token",
            "QJ-G1.reversi.$peer.$token",
            "QJ-P1.tic-tac-toe.$peer.$token",
            "QJ-G2.reversi.${peer.drop(1)}.$token",
            "QJ-G2.tic-tac-toe.$peer.${token.uppercase()}",
        )) {
            assertNull(text, QijianCode.parse(text))
        }
    }
}
