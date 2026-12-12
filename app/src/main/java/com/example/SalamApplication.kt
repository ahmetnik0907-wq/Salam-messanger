package com.example

import android.app.Application
import android.content.Context
import com.example.data.local.SalamDatabase
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.repository.SalamRepository
import com.example.nearby.NearbyConnectionsManager
import com.example.nearby.NotificationHelper

class AppContainer(context: Context) {
    private val database: SalamDatabase = SalamDatabase.getInstance(context)
    val preferencesRepository = UserPreferencesRepository(context)
    val salamRepository = SalamRepository(
        peerDao = database.peerDao(),
        chatDao = database.chatDao(),
        messageDao = database.messageDao(),
        seenMessageDao = database.seenMessageDao()
    )
    val nearbyManager = NearbyConnectionsManager(
        context = context,
        repository = salamRepository,
        preferencesRepository = preferencesRepository
    )
}

class SalamApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannels(this)
        container = AppContainer(this)
    }
}
