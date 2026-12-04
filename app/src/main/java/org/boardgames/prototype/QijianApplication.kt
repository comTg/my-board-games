package org.boardgames.prototype

import android.app.Application
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore

/** The in-memory game survives an Activity recreation, but not process death. */
class QijianApplication : Application() {
    private val playerModels = ViewModelStore()

    internal val player: QijianModel by lazy {
        ViewModelProvider(playerModels, ViewModelProvider.AndroidViewModelFactory.getInstance(this))[QijianModel::class.java]
    }
}
