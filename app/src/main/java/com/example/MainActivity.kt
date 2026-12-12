package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.nearby.NotificationHelper
import com.example.ui.SalamAppRoot

class MainActivity : ComponentActivity() {

    private var pendingChatId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingChatId = intent?.getStringExtra(NotificationHelper.EXTRA_CHAT_ID)

        val appContainer = (application as SalamApplication).container

        setContent {
            SalamAppRoot(
                container = appContainer,
                initialChatId = pendingChatId,
                onConsumedInitialChatId = { pendingChatId = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingChatId = intent.getStringExtra(NotificationHelper.EXTRA_CHAT_ID)
    }
}
