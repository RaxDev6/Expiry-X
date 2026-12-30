package com.expiryx.core

import android.content.Context
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

data class FirebaseUserInfo(
    val uid: String,
    val displayName: String,
    val email: String,
    val photoUrl: String?
)

sealed class FirebaseSignInOutcome {
    data class Success(val user: FirebaseUserInfo, val firebaseIdToken: String) : FirebaseSignInOutcome()
    data object Cancelled : FirebaseSignInOutcome()
    data class Error(val message: String) : FirebaseSignInOutcome()
}

/**
 * Single source of truth for Firebase Authentication state across the ExpiryX Android app.
 * Works independently of the future Neon PostgreSQL / FastAPI database while exposing
 * `getIdToken()` for backend token verification.
 */
@Singleton
class FirebaseAuthManager @Inject constructor(
    @ApplicationContext private val appContext: Context
) {
    private val auth: FirebaseAuth? = runCatching { FirebaseAuth.getInstance() }.getOrNull()

    private val _currentUser = MutableStateFlow(auth?.currentUser?.toUserInfo())
    val currentUser: StateFlow<FirebaseUserInfo?> = _currentUser.asStateFlow()

    private val authStateListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        _currentUser.value = firebaseAuth.currentUser?.toUserInfo()
    }

    init {
        auth?.addAuthStateListener(authStateListener)
    }

    fun isSignedIn(): Boolean = auth?.currentUser != null

    /**
     * Launches Android Credential Manager for Google Sign-In, then authenticates
     * the selected Google account with Firebase Authentication.
     */
    suspend fun signInWithGoogle(activityContext: Context): FirebaseSignInOutcome {
        val firebaseAuth = auth
            ?: return FirebaseSignInOutcome.Error(
                "Firebase is not initialized. Verify google-services.json is placed in android/app/."
            )

        val googleResult = GoogleAuthHelper.signIn(activityContext)
        return when (googleResult) {
            is GoogleSignInResult.Cancelled -> FirebaseSignInOutcome.Cancelled
            is GoogleSignInResult.Error -> FirebaseSignInOutcome.Error(googleResult.message)
            is GoogleSignInResult.Success -> {
                try {
                    val credential = GoogleAuthProvider.getCredential(googleResult.idToken, null)
                    val authResult = firebaseAuth.signInWithCredential(credential).await()
                    val fbUser = authResult.user
                        ?: return FirebaseSignInOutcome.Error("Firebase returned no user after sign-in.")
                    val tokenResult = fbUser.getIdToken(false).await()
                    val idToken = tokenResult.token
                        ?: return FirebaseSignInOutcome.Error("Unable to retrieve Firebase ID token.")
                    val userInfo = fbUser.toUserInfo()
                    _currentUser.value = userInfo
                    FirebaseSignInOutcome.Success(userInfo, idToken)
                } catch (_: FirebaseNetworkException) {
                    FirebaseSignInOutcome.Error("Network unavailable. Check your internet connection and try again.")
                } catch (_: FirebaseAuthInvalidCredentialsException) {
                    FirebaseSignInOutcome.Error("Google credentials could not be verified. Please try signing in again.")
                } catch (e: FirebaseAuthUserCollisionException) {
                    FirebaseSignInOutcome.Error(e.message ?: "An account already exists with this email using another sign-in method.")
                } catch (e: FirebaseAuthException) {
                    FirebaseSignInOutcome.Error(e.message ?: "Firebase authentication failed.")
                } catch (e: Exception) {
                    FirebaseSignInOutcome.Error(e.message ?: "Unable to complete Google Sign-In.")
                }
            }
        }
    }

    /**
     * Retrieves the current Firebase ID token for future FastAPI / backend verification.
     */
    suspend fun getIdToken(forceRefresh: Boolean = false): String? {
        val user = auth?.currentUser ?: return null
        return runCatching { user.getIdToken(forceRefresh).await().token }.getOrNull()
    }

    /**
     * Returns a ready-to-send Bearer Authorization header value for future FastAPI requests.
     */
    suspend fun getAuthorizationHeader(forceRefresh: Boolean = false): String? =
        getIdToken(forceRefresh)?.let { "Bearer $it" }

    suspend fun signOut() {
        runCatching { auth?.signOut() }
        GoogleAuthHelper.clearCredentialState(appContext)
        _currentUser.value = null
    }

    private fun FirebaseUser.toUserInfo(): FirebaseUserInfo = FirebaseUserInfo(
        uid = uid,
        displayName = displayName?.takeIf { it.isNotBlank() } ?: email ?: "ExpiryX User",
        email = email.orEmpty(),
        photoUrl = photoUrl?.toString()
    )
}
