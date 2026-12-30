package com.expiryx.data.remote

import com.expiryx.core.SessionManager
import com.expiryx.data.remote.dto.RefreshTokenRequest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

private fun isPublicAuthEndpoint(path: String): Boolean =
    path.endsWith("/auth/login") ||
        path.endsWith("/auth/register") ||
        path.endsWith("/auth/refresh") ||
        path.endsWith("/auth/google") ||
        path.endsWith("/auth/firebase") ||
        path.endsWith("/auth/forgot-password") ||
        path.endsWith("/auth/reset-password") ||
        path.endsWith("/auth/verify-email") ||
        path.endsWith("/auth/resend-otp")

@Singleton
class AuthInterceptor @Inject constructor(
    private val sessionManager: SessionManager
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (isPublicAuthEndpoint(original.url.encodedPath)) {
            return chain.proceed(original)
        }
        val token = runBlocking { sessionManager.getAccessToken() }
        return if (!token.isNullOrBlank()) {
            chain.proceed(
                original.newBuilder()
                    .header("Authorization", "Bearer $token")
                    .build()
            )
        } else {
            chain.proceed(original)
        }
    }
}

@Singleton
class TokenAuthenticator @Inject constructor(
    private val sessionManager: SessionManager,
    @Named("refreshApi") private val refreshApi: ExpiryXApi
) : Authenticator {
    private val mutex = Mutex()

    override fun authenticate(route: Route?, response: Response): Request? {
        if (responseCount(response) >= 2) return null
        if (isPublicAuthEndpoint(response.request.url.encodedPath)) return null

        return runBlocking {
            mutex.withLock {
                val failedAuth = response.request.header("Authorization")
                val latestToken = sessionManager.getAccessToken()
                if (!latestToken.isNullOrBlank() && failedAuth != "Bearer $latestToken") {
                    return@withLock response.request.newBuilder()
                        .header("Authorization", "Bearer $latestToken")
                        .build()
                }
                val refreshToken = sessionManager.getRefreshToken() ?: run {
                    sessionManager.clearSession()
                    return@withLock null
                }
                val newTokens = try {
                    refreshApi.refresh(RefreshTokenRequest(refreshToken))
                } catch (_: Exception) {
                    sessionManager.clearSession()
                    return@withLock null
                }
                sessionManager.updateTokens(newTokens.accessToken, newTokens.refreshToken)
                response.request.newBuilder()
                    .header("Authorization", "Bearer ${newTokens.accessToken}")
                    .build()
            }
        }
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }
}
