package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AvatarColors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "salam_user_prefs")

enum class ThemeMode {
    LIGHT,
    DARK
}

data class UserProfile(
    val userId: String = "",
    val userName: String = "",
    val avatarColorHex: Long = AvatarColors.DEFAULT_GREEN,
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val isOnboarded: Boolean = false
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val USER_ID = stringPreferencesKey("user_id")
        val USER_NAME = stringPreferencesKey("user_name")
        val AVATAR_COLOR = longPreferencesKey("avatar_color")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val IS_ONBOARDED = booleanPreferencesKey("is_onboarded")
    }

    val userProfileFlow: Flow<UserProfile> = context.dataStore.data.map { prefs ->
        UserProfile(
            userId = prefs[Keys.USER_ID] ?: "",
            userName = prefs[Keys.USER_NAME] ?: "",
            avatarColorHex = prefs[Keys.AVATAR_COLOR] ?: AvatarColors.DEFAULT_GREEN,
            themeMode = if (prefs[Keys.DARK_THEME] == true) ThemeMode.DARK else ThemeMode.LIGHT,
            isOnboarded = prefs[Keys.IS_ONBOARDED] ?: false
        )
    }

    suspend fun getOrCreateUserProfile(): UserProfile {
        val current = userProfileFlow.first()
        if (current.userId.isNotBlank()) return current
        val newId = UUID.randomUUID().toString()
        context.dataStore.edit { prefs ->
            prefs[Keys.USER_ID] = newId
        }
        return current.copy(userId = newId)
    }

    suspend fun completeOnboarding(name: String, avatarColorHex: Long) {
        val trimmed = name.trim()
        context.dataStore.edit { prefs ->
            if (prefs[Keys.USER_ID].isNullOrBlank()) {
                prefs[Keys.USER_ID] = UUID.randomUUID().toString()
            }
            prefs[Keys.USER_NAME] = trimmed
            prefs[Keys.AVATAR_COLOR] = avatarColorHex
            prefs[Keys.IS_ONBOARDED] = true
        }
    }

    suspend fun updateProfile(name: String, avatarColorHex: Long) {
        val trimmed = name.trim()
        context.dataStore.edit { prefs ->
            prefs[Keys.USER_NAME] = trimmed
            prefs[Keys.AVATAR_COLOR] = avatarColorHex
        }
    }

    suspend fun setThemeMode(themeMode: ThemeMode) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DARK_THEME] = (themeMode == ThemeMode.DARK)
        }
    }
}
