package org.boardgames.prototype.host

import android.content.Intent
import androidx.activity.ComponentActivity

/**
 * The boundary between the installed shell and the game core. The shell looks the core up by [ENTRY], whose
 * constructor takes the Application. Any change in this module needs a new APK; everything in :core does not.
 */
interface QijianCore {
    /** Called once from every Activity's onCreate, after its saved state is restored. The core then follows its lifecycle. */
    fun open(activity: ComponentActivity, updates: AppUpdates?)

    /** True while ending the process would lose nothing. In the background, the shell then makes room for a newer core. */
    val idle: Boolean

    companion object {
        const val ENTRY = "org.boardgames.prototype.QijianCoreEntry"
    }
}

/** How the update of the APK is going. Game content needs no steps from the player and only shows up as ready. */
enum class UpdatePhase { IDLE, CHECKING, CURRENT, AVAILABLE, DOWNLOADING, READY, ERROR }

/** Updates of game content and of the APK, backed by snapshot state so that the core's dialog can observe them. */
interface AppUpdates {
    /** Version of the game content that is running. */
    val installedVersion: String
    /** Version of downloaded game content that takes over at the next start. */
    val readyContent: String?
    /** Ends the process and opens the app again. */
    fun restart()

    /** Address of an update server that the player entered, asked before GitHub. Without one, the shell looks around by itself. */
    val server: String?
    /** Address of the update server that was found on the local network. */
    val foundServer: String?
    /** Saves the address, or clears it when blank. False if it is not one the shell may use. */
    fun setServer(address: String): Boolean

    fun check(manual: Boolean = false)
    val busy: Boolean
    val phase: UpdatePhase
    /** Tag of a release with a newer APK. */
    val newVersion: String?
    fun download()
    fun canInstall(): Boolean
    fun permissionIntent(): Intent
    fun installIntent(): Intent?
}
