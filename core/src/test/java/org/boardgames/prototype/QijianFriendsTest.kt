package org.boardgames.prototype

import org.junit.Assert.*
import org.junit.Test

class QijianFriendsTest {
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)
    private val c = "c".repeat(64)

    @Test fun migratedPairAndNewPairAreKeptWithoutDuplicates() {
        val friends = QijianFriends(friendIds(null, a, c))
        assertTrue(friends.add(b))
        assertFalse(friends.add(b))
        val reopened = QijianFriends(friendIds(friends.ids, a, c))
        assertEquals(setOf(a, b), reopened.ids)
        assertTrue(reopened.remove(a))
        assertEquals(setOf(b), reopened.ids)
    }

    @Test fun migrationNeverRestoresRemovedOrInvalidDevices() {
        assertEquals(setOf(c), friendIds(null, null, c))
        assertTrue(friendIds(null, "", c).isEmpty())
        assertTrue(friendIds(emptySet(), a, c).isEmpty())
        assertEquals(setOf(b), friendIds(setOf("invalid", b), a, c))
    }

    @Test fun presenceIsPerFriendAndChecksUnprobedFriendsFirst() {
        val friends = QijianFriends(setOf(a, b, c))
        val first = friends.nextProbes(10_000, maxInFlight = 2).associateBy { it.peer }
        assertEquals(setOf(a, b), first.keys)
        friends.finish(first.getValue(b), reachable = false)
        val next = friends.nextProbes(10_500, maxInFlight = 2).single()
        assertEquals(c, next.peer)
        friends.finish(first.getValue(a), reachable = true)
        assertEquals(mapOf(a to true, b to false, c to null), friends.list.associate { it.id to it.reachable })
    }

    @Test fun oldPresenceRepliesCannotUpdateRemovedOrReconnectedFriends() {
        val friends = QijianFriends(setOf(a))
        val old = friends.nextProbes(10_000, maxInFlight = 1).single()
        friends.remove(a)
        friends.add(a)
        val fresh = friends.nextProbes(10_500, maxInFlight = 1).single()
        friends.finish(old, reachable = true)
        assertNull(friends.list.single().reachable)
        friends.resetPresence()
        friends.finish(fresh, reachable = true)
        assertNull(friends.list.single().reachable)
        assertEquals(a, friends.nextProbes(11_000, maxInFlight = 1).single().peer)
    }
}
