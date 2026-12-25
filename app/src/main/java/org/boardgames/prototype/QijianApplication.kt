package org.boardgames.prototype

import android.app.Application

class QijianApplication : Application() {
    // Created with the first Activity, so RestartActivity's own process never loads a core.
    internal val coreHost by lazy { CoreHost(this) }
}
