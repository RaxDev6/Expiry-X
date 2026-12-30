package com.expiryx.core

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.expiryx.ui.theme.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = Constants.DATASTORE_NAME)

data class SessionState(
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val userId: String? = null,
    val email: String? = null,
    val role: String? = null,
    val displayName: String? = null,
    val emailVerified: Boolean = false,
    val roleSelected: Boolean = true,
    val setupComplete: Boolean = true,
    val activeProfileId: String? = null,
    val onboardingSeen: Boolean = false
) {
    val isAuthenticated: Boolean get() = !accessToken.isNullOrBlank() && !role.isNullOrBlank()
    val needsRoleSelection: Boolean get() = !accessToken.isNullOrBlank() && (!roleSelected || !setupComplete)
}

@Singleton
class SessionManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        val USER_ID = stringPreferencesKey("user_id")
        val EMAIL = stringPreferencesKey("email")
        val ROLE = stringPreferencesKey("role")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val EMAIL_VERIFIED = booleanPreferencesKey("email_verified")
        val ROLE_SELECTED = booleanPreferencesKey("role_selected")
        val SETUP_COMPLETE = booleanPreferencesKey("setup_complete")
        val ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")
        val ONBOARDING_SEEN = booleanPreferencesKey("onboarding_seen")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val sessionFlow: Flow<SessionState> = context.dataStore.data.map { prefs ->
        SessionState(
            accessToken = prefs[Keys.ACCESS_TOKEN],
            refreshToken = prefs[Keys.REFRESH_TOKEN],
            userId = prefs[Keys.USER_ID],
            email = prefs[Keys.EMAIL],
            role = prefs[Keys.ROLE],
            displayName = prefs[Keys.DISPLAY_NAME],
            emailVerified = prefs[Keys.EMAIL_VERIFIED] ?: false,
            roleSelected = prefs[Keys.ROLE_SELECTED] ?: true,
            setupComplete = prefs[Keys.SETUP_COMPLETE] ?: true,
            activeProfileId = prefs[Keys.ACTIVE_PROFILE_ID],
            onboardingSeen = prefs[Keys.ONBOARDING_SEEN] ?: false
        )
    }

    val themeModeFlow: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        when (prefs[Keys.THEME_MODE]) {
            ThemeMode.LIGHT.name -> ThemeMode.LIGHT
            ThemeMode.DARK.name -> ThemeMode.DARK
            else -> ThemeMode.SYSTEM
        }
    }

    suspend fun getAccessToken(): String? = context.dataStore.data.first()[Keys.ACCESS_TOKEN]

    suspend fun getRefreshToken(): String? = context.dataStore.data.first()[Keys.REFRESH_TOKEN]

    suspend fun saveSession(
        accessToken: String,
        refreshToken: String,
        userId: String,
        email: String,
        role: String,
        displayName: String,
        emailVerified: Boolean,
        roleSelected: Boolean = true,
        setupComplete: Boolean = true,
        activeProfileId: String? = null
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACCESS_TOKEN] = accessToken
            prefs[Keys.REFRESH_TOKEN] = refreshToken
            prefs[Keys.USER_ID] = userId
            prefs[Keys.EMAIL] = email
            prefs[Keys.ROLE] = role
            prefs[Keys.DISPLAY_NAME] = displayName
            prefs[Keys.EMAIL_VERIFIED] = emailVerified
            prefs[Keys.ROLE_SELECTED] = roleSelected
            prefs[Keys.SETUP_COMPLETE] = setupComplete
            if (activeProfileId != null) {
                prefs[Keys.ACTIVE_PROFILE_ID] = activeProfileId
            }
        }
    }

    suspend fun updateTokens(accessToken: String, refreshToken: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACCESS_TOKEN] = accessToken
            prefs[Keys.REFRESH_TOKEN] = refreshToken
        }
    }

    suspend fun setEmailVerified(verified: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.EMAIL_VERIFIED] = verified
        }
    }

    suspend fun setOnboardingSeen() {
        context.dataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_SEEN] = true
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun clearSession() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.ACCESS_TOKEN)
            prefs.remove(Keys.REFRESH_TOKEN)
            prefs.remove(Keys.USER_ID)
            prefs.remove(Keys.EMAIL)
            prefs.remove(Keys.ROLE)
            prefs.remove(Keys.DISPLAY_NAME)
            prefs.remove(Keys.EMAIL_VERIFIED)
            prefs.remove(Keys.ROLE_SELECTED)
            prefs.remove(Keys.SETUP_COMPLETE)
            prefs.remove(Keys.ACTIVE_PROFILE_ID)
        }
    }
}
