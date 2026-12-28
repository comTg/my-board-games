package org.boardgames.prototype

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import kotlin.system.exitProcess

/** Android's way in. Everything on screen comes from the game core. */
class MainActivity : ComponentActivity() {
    private val updater: ReleaseUpdater by viewModels()
    private val coreHost get() = (application as QijianApplication).coreHost
    private val handler = Handler(Looper.getMainLooper())
    private val settle = Runnable { coreHost.settle() }
    private val makeRoom = Runnable {
        if (coreHost.ready != null && !updater.installing && coreHost.core.idle) exitProcess(0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Saved state holds classes that only the core knows. Set its loader before anything reads the bundle.
        savedInstanceState?.classLoader = coreHost.core.javaClass.classLoader
        super.onCreate(savedInstanceState?.takeIf { it.getInt(CORE) == coreHost.versionCode })
        coreHost.core.open(this, if (BuildConfig.DEBUG) null else updater)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(CORE, coreHost.versionCode)
    }

    override fun onStart() {
        super.onStart()
        handler.removeCallbacks(makeRoom)
        coreHost.shown()
        // By then the first screen has been composed and drawn, or the process has died trying.
        handler.postDelayed(settle, 3_000)
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(settle)
        if (isChangingConfigurations) return
        coreHost.hidden()
        handler.postDelayed(makeRoom, 5_000)
    }

    private companion object { const val CORE = "qijian.core" }
}
