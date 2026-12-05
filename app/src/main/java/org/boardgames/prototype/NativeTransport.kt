package org.boardgames.prototype

internal object NativeTransport {
    init { System.loadLibrary("board_games_native") }

    @JvmStatic external fun startHost(key: ByteArray, relay: String, relayOnly: Boolean): Long
    @JvmStatic external fun startJoin(key: ByteArray, relay: String, invitation: String, relayOnly: Boolean, message: String): Long
    @JvmStatic external fun startFriends(key: ByteArray, relay: String, friend: String, relayOnly: Boolean): Long
    @JvmStatic external fun inviteFriend(handle: Long): Boolean
    @JvmStatic external fun cancelSession(handle: Long)
    @JvmStatic external fun nextEvent(handle: Long): String?
    @JvmStatic external fun closeSession(handle: Long)

    @JvmStatic external fun startPlay(key: ByteArray, relay: String, relayOnly: Boolean): Long
    @JvmStatic external fun playRequest(handle: Long, peer: String, id: String, body: String): Boolean
    @JvmStatic external fun playReply(handle: Long, inbound: Long, body: String): Boolean
    @JvmStatic external fun nextPlayEvent(handle: Long): String?
    @JvmStatic external fun closePlay(handle: Long)
}
