package com.expiryx.core

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.expiryx.BuildConfig
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

sealed class GoogleSignInResult {
    data class Success(val idToken: String) : GoogleSignInResult()
    data object Cancelled : GoogleSignInResult()
    data class Error(val message: String) : GoogleSignInResult()
}

object GoogleAuthHelper {
    private fun resolveWebClientId(context: Context): String {
        val buildConfigId = BuildConfig.GOOGLE_WEB_CLIENT_ID.trim()
        if (buildConfigId.isNotBlank()) return buildConfigId

        val resId = context.resources.getIdentifier(
            "default_web_client_id",
            "string",
            context.packageName
        )
        return if (resId != 0) context.getString(resId).trim() else ""
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    suspend fun signIn(context: Context): GoogleSignInResult {
        val webClientId = resolveWebClientId(context)
        if (webClientId.isBlank()) {
            return GoogleSignInResult.Error(
                "Google Sign-In is not configured. Ensure google-services.json includes a Web OAuth client (client_type 3) or set FIREBASE_WEB_CLIENT_ID in gradle.properties."
            )
        }
        val activityContext = context.findActivity() ?: context
        return try {
            val credentialManager = CredentialManager.create(activityContext)
            val googleIdOption = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(webClientId)
                .setAutoSelectEnabled(false)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()
            val response = credentialManager.getCredential(
                context = activityContext,
                request = request
            )
            val credential = response.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
                GoogleSignInResult.Success(googleCred.idToken)
            } else {
                GoogleSignInResult.Error("Unexpected credential type returned by Google.")
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (_: NoCredentialException) {
            GoogleSignInResult.Error("No Google account found on this device. Add a Google account in Settings and try again.")
        } catch (_: GetCredentialInterruptedException) {
            GoogleSignInResult.Error("Google Sign-In was interrupted. Please try again.")
        } catch (_: GetCredentialProviderConfigurationException) {
            GoogleSignInResult.Error("Google Sign-In is not available on this device. Update Google Play services and try again.")
        } catch (_: GetCredentialUnsupportedException) {
            GoogleSignInResult.Error("Credential Manager is not supported on this device.")
        } catch (e: GoogleIdTokenParsingException) {
            GoogleSignInResult.Error("Failed to parse Google ID token: ${e.message}")
        } catch (e: GetCredentialException) {
            GoogleSignInResult.Error(e.message ?: "Google Sign-In failed. Please try again.")
        } catch (e: Exception) {
            GoogleSignInResult.Error(e.message ?: "Unable to connect to Google Sign-In.")
        }
    }

    suspend fun clearCredentialState(context: Context) {
        runCatching {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        }
    }
}
