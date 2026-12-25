package org.boardgames.prototype

import android.app.Application
import org.boardgames.prototype.host.QijianCore

class QijianApplication : Application() {
    internal val core: QijianCore by lazy {
        classLoader.loadClass(QijianCore.ENTRY).getConstructor(Application::class.java).newInstance(this) as QijianCore
    }
}
