package org.boardgames.prototype

internal data class QijianFriend(val id: String, val reachable: Boolean?) {
    val label get() = friendLabel(id)
}

internal fun friendLabel(peer: String) = "好友 · ${peer.takeLast(8)}"

/** A saved empty list (or the old empty marker) must not reimport a removed diagnostic pairing. */
internal fun friendIds(saved: Set<String>?, previous: String?, diagnostic: String?): Set<String> =
    (saved ?: setOfNotNull(previous ?: diagnostic)).filterTo(mutableSetOf(), QijianCode.PEER::matches)

/** Presence is transient and tracked independently from the saved identities. */
internal class QijianFriends(initial: Set<String>) {
    class Probe(val peer: String)
    private class Entry(var reachable: Boolean? = null, var nextCheck: Long = 0, var probe: Probe? = null)
    private val entries = initial.associateWithTo(mutableMapOf()) { Entry() }

    val ids get() = entries.keys.toSet()
    val list get() = entries.map { (id, entry) -> QijianFriend(id, entry.reachable) }.sortedBy { it.label }
    operator fun contains(peer: String) = peer in entries
    fun reachable(peer: String) = entries[peer]?.reachable == true
    fun add(peer: String) = entries.putIfAbsent(peer, Entry()) == null
    fun remove(peer: String) = entries.remove(peer) != null

    fun resetPresence() {
        entries.values.forEach { it.reachable = null; it.nextCheck = 0; it.probe = null }
    }

    fun nextProbes(now: Long, maxInFlight: Int): List<Probe> {
        val available = (maxInFlight - entries.values.count { it.probe != null }).coerceAtLeast(0)
        if (available == 0) return emptyList()
        return entries.entries.filter { it.value.probe == null && it.value.nextCheck <= now }
            .sortedBy { it.value.nextCheck }.take(available).map { (peer, entry) ->
                Probe(peer).also { entry.probe = it; entry.nextCheck = now + 4_000 }
            }
    }

    fun finish(probe: Probe, reachable: Boolean) {
        val entry = entries[probe.peer]?.takeIf { it.probe === probe } ?: return
        entry.reachable = reachable
        entry.probe = null
    }
}
