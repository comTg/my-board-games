package org.boardgames.prototype.host

import android.content.Intent
import androidx.activity.ComponentActivity

/**
 * The boundary between the installed shell and the game core. The shell looks the core up by [ENTRY], whose
 * constructor takes the Application. Any change in this module needs a new APK; everything in :core does not have to.
 */
interface QijianCore {
    /** Called once from every Activity's onCreate, after its saved state is restored. The core then follows its lifecycle. */
    fun open(activity: ComponentActivity, updates: AppUpdates?)

    companion object {
        const val ENTRY = "org.boardgames.prototype.QijianCoreEntry"
    }
}

enum class UpdatePhase { IDLE, CHECKING, CURRENT, AVAILABLE, DOWNLOADING, READY, ERROR }

/** Updates of the APK itself, backed by snapshot state so that the core's dialog can observe them. */
interface AppUpdates {
    val installedVersion: String
    val phase: UpdatePhase
    /** Tag of a release newer than this APK. */
    val newVersion: String?
    val busy: Boolean
    fun check(manual: Boolean = false)
    fun download()
    fun canInstall(): Boolean
    fun permissionIntent(): Intent
    fun installIntent(): Intent?
}
