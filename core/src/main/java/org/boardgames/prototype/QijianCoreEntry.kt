package org.boardgames.prototype

import android.app.Application
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.boardgames.prototype.host.AppUpdates
import org.boardgames.prototype.host.QijianCore

/** Created by the shell through [QijianCore.ENTRY], so its name and constructor must not change. */
class QijianCoreEntry(app: Application) : QijianCore {
    // The in-memory game survives an Activity recreation, but not process death.
    private val player = ViewModelProvider(ViewModelStore(),
        ViewModelProvider.AndroidViewModelFactory.getInstance(app))[QijianModel::class.java]
    private var screen: QijianScreen? = null

    override val idle get() = player.idle && screen?.diagnostics != true

    override fun open(activity: ComponentActivity, updates: AppUpdates?) {
        val clear = Color.TRANSPARENT
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(clear),
            navigationBarStyle = SystemBarStyle.dark(clear),
        )
        val screen = QijianScreen(activity, player, updates)
        this.screen = screen
        activity.lifecycle.addObserver(screen)
        activity.setContent { screen.Content() }
    }
}

private class QijianScreen(
    private val activity: ComponentActivity,
    private val player: QijianModel,
    private val updates: AppUpdates?,
) : DefaultLifecycleObserver {
    private val model = ViewModelProvider(activity)[LobbyModel::class.java]
    var diagnostics by mutableStateOf(
        activity.savedStateRegistry.consumeRestoredStateForKey(DIAGNOSTICS)?.getBoolean(DIAGNOSTICS) == true)
        private set
    private var started by mutableStateOf(false)
    private var startGeneration by mutableStateOf(0)
    private var resumed by mutableStateOf(false)

    init {
        activity.savedStateRegistry.registerSavedStateProvider(DIAGNOSTICS) {
            Bundle().apply { putBoolean(DIAGNOSTICS, diagnostics) }
        }
    }

    @Composable
    fun Content() {
        val state by player.state.collectAsState()
        // Both modes share the same device identity. Stop one endpoint before opening the other.
        LaunchedEffect(started, startGeneration, diagnostics) {
            if (started && diagnostics) {
                player.setForeground(false)
                player.awaitStopped()
                delay(350)
                model.setForeground(true, state.relayAddress)
            } else if (started) {
                model.setForeground(false)
                model.stop()
                model.state.first { !it.busy }
                player.setForeground(true)
            }
        }
        if (diagnostics) {
            BackHandler { diagnostics = false }
            QijianTheme {
                val panel by model.friends.collectAsState()
                val hasFriend = state.relayAddress != null && panel.friend?.relay?.let(::parseRelayAddress) == state.relayAddress
                if (panel.visible && hasFriend) Friends(model, panel) else Lobby(model, hasFriend, state.relayAddress)
            }
        } else if (updates == null) {
            QijianApp(state, player::dispatch, openDiagnostics = { diagnostics = true })
        } else {
            var showUpdates by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(resumed) { if (resumed) updates.check() }
            QijianApp(state, player::dispatch, openDiagnostics = { diagnostics = true },
                openUpdates = { showUpdates = true; updates.check() }, hasUpdate = updates.newVersion != null || updates.readyContent != null)
            if (showUpdates) QijianTheme {
                ReleaseUpdateDialog(updates, resumed, state.match?.let { it.result == null } == true) { showUpdates = false }
            }
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        started = true
        startGeneration++
    }

    override fun onResume(owner: LifecycleOwner) { resumed = true }

    override fun onPause(owner: LifecycleOwner) { resumed = false }

    override fun onStop(owner: LifecycleOwner) {
        started = false
        if (!activity.isChangingConfigurations) {
            player.setForeground(false, keepMatchTransport = !diagnostics)
            model.setForeground(false)
            model.stop()
        }
    }

    private companion object { const val DIAGNOSTICS = "diagnostics" }
}
