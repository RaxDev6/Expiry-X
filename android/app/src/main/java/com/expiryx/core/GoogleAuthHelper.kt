package com.expiryx.core

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.expiryx.BuildConfig
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import java.util.UUID

sealed class GoogleSignInResult {
    data class Success(val firebaseIdToken: String) : GoogleSignInResult()
    data object Cancelled : GoogleSignInResult()
    data class Error(val message: String) : GoogleSignInResult()
}

/**
 * Native Google Sign-In using Android Credential Manager + Firebase Auth.
 * Never uses an embedded WebView.
 */
object GoogleAuthHelper {

    suspend fun signIn(activityContext: Context): GoogleSignInResult {
        val webClientId = BuildConfig.FIREBASE_WEB_CLIENT_ID.trim()
        if (webClientId.isBlank()) {
            return GoogleSignInResult.Error(
                "Missing FIREBASE_WEB_CLIENT_ID in android/gradle.properties."
            )
        }
        if (FirebaseApp.getApps(activityContext).isEmpty()) {
            return GoogleSignInResult.Error(
                "Firebase is not configured. Place google-services.json inside android/app/."
            )
        }

        val credentialManager = CredentialManager.create(activityContext)
        val hashedNonce = sha256(UUID.randomUUID().toString())

        val googleIdOption = GetGoogleIdOption.Builder()
            .setServerClientId(webClientId)
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .setNonce(hashedNonce)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return try {
            val response = credentialManager.getCredential(
                request = request,
                context = activityContext
            )
            val credential = response.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
                val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
                val authResult = FirebaseAuth.getInstance()
                    .signInWithCredential(firebaseCred)
                    .await()
                val idToken = authResult.user?.getIdToken(true)?.await()?.token
                    ?: return GoogleSignInResult.Error("Failed to retrieve Firebase ID token.")
                GoogleSignInResult.Success(idToken)
            } else {
                GoogleSignInResult.Error("Unexpected credential type received from Google.")
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (_: NoCredentialException) {
            GoogleSignInResult.Error("No Google account found on this device.")
        } catch (e: GoogleIdTokenParsingException) {
            GoogleSignInResult.Error("Invalid Google ID token: ${e.message}")
        } catch (e: GetCredentialException) {
            GoogleSignInResult.Error(e.errorMessage?.toString() ?: "Google sign-in failed.")
        } catch (e: Exception) {
            GoogleSignInResult.Error(e.localizedMessage ?: "Google sign-in failed.")
        }
    }

    suspend fun signOut(context: Context) {
        try {
            if (FirebaseApp.getApps(context).isNotEmpty()) {
                FirebaseAuth.getInstance().signOut()
            }
        } catch (_: Throwable) {
        }
        try {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        } catch (_: Throwable) {
        }
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
