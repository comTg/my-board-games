package org.boardgames.prototype

internal object NativeTransport {
    init { System.loadLibrary("board_games_native") }

    @JvmStatic external fun startHost(key: ByteArray, relay: String, relayOnly: Boolean): Long
    @JvmStatic external fun startJoin(key: ByteArray, invitation: String, relayOnly: Boolean, message: String): Long
    @JvmStatic external fun startFriends(key: ByteArray, relay: String, friend: String, relayOnly: Boolean): Long
    @JvmStatic external fun inviteFriend(handle: Long): Boolean
    @JvmStatic external fun cancelSession(handle: Long)
    @JvmStatic external fun nextEvent(handle: Long): String?
    @JvmStatic external fun closeSession(handle: Long)
}
