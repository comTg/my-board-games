package org.boardgames.prototype

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class BoardSidesTest {
    private val id = "a".repeat(32)
    private val accept = BoardSnapshot.askSide(JSONObject().put("kind", "accept").put("id", id))

    @Test fun aGuestThatAsksIsDealtEitherSideAboutEqually() {
        val random = Random(1)
        val dealt = List(1_000) { BoardSnapshot.dealGuest(JSONObject(accept.toString()), random) }.groupingBy { it }.eachCount()
        assertEquals(setOf(1, 2), dealt.keys)
        assertEquals(500.0, dealt.getValue(1).toDouble(), 80.0)
    }

    @Test fun theDealtSideReachesTheGuestWithEverySnapshotOfAnyGame() {
        for (game in BoardGame.entries - BoardGame.FOOTBALL) for (guest in 1..2) {
            val start = BoardPosition.initial(game)
            val table = BoardTable(start, 1, host = true, solo = true, random = Random(5))
            table.hangar?.apply { shuffle(); lock() }
            val rounds = start.rules as? RoundPosition
            check(table.play(1, (rounds?.choices(1) ?: start.legalMoves).first()))
            if (rounds != null) check(table.play(2, rounds.choices(2).first()))
            for (position in listOf(start, table.position)) {
                val packet = JSONObject().put("kind", "position").put("id", id).put("game", game.wireId)
                val body = JSONObject(BoardSnapshot.write(packet, position, guest).toString())
                assertEquals(guest, BoardSnapshot.readGuest(body))
                assertEquals(position.moves, BoardSnapshot.read(body, id, game)?.moves)
            }
        }
    }

    @Test fun olderBuildsOnEitherEndKeepTheHostMovingFirst() {
        val olderGuest = JSONObject().put("kind", "accept").put("id", id)
        repeat(50) { assertEquals(2, BoardSnapshot.dealGuest(olderGuest)) }
        val olderHost = JSONObject().put("kind", "position").put("id", id)
        assertEquals(2, BoardSnapshot.readGuest(olderHost))
    }

    @Test fun rejectsASideThatDoesNotExist() {
        for (side in listOf(0, 3, "1", JSONObject.NULL)) assertNull(BoardSnapshot.readGuest(JSONObject().put("guest", side)))
    }
}
