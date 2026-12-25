package org.boardgames.prototype

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.viewModels

/** Android's way in. Everything on screen comes from the game core. */
class MainActivity : ComponentActivity() {
    private val updater: ReleaseUpdater by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        (application as QijianApplication).core.open(this, if (BuildConfig.DEBUG) null else updater)
    }
}
