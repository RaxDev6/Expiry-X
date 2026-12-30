package com.expiryx.workers

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.expiryx.MainActivity
import com.expiryx.core.Constants
import com.expiryx.core.SessionManager
import com.expiryx.data.local.CachedNotification
import com.expiryx.data.local.ExpiryXDao
import com.expiryx.data.remote.ExpiryXApi
import com.expiryx.notifications.NotificationDeepLink
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first

@HiltWorker
class ExpirySyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val api: ExpiryXApi,
    private val dao: ExpiryXDao,
    private val sessionManager: SessionManager
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val session = sessionManager.sessionFlow.first()
        if (!session.isAuthenticated) return Result.success()

        return try {
            val response = api.getNotifications(page = 1, pageSize = 20)
            val cached = response.items.map {
                CachedNotification(
                    id = it.id,
                    type = it.type,
                    title = it.title,
                    body = it.body,
                    isRead = it.isRead,
                    createdAt = it.createdAt
                )
            }
            dao.insertNotifications(cached)

            val unread = response.items.filter { !it.isRead }
            if (unread.isNotEmpty()) {
                val latest = unread.first()
                postLocalNotification(
                    title = latest.title,
                    body = latest.body,
                    refType = latest.referenceType,
                    refId = latest.referenceId,
                    type = latest.type,
                    notificationId = latest.id
                )
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun postLocalNotification(
        title: String,
        body: String,
        refType: String? = null,
        refId: String? = null,
        type: String? = null,
        notificationId: String? = null
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(NotificationDeepLink.EXTRA_REF_TYPE, refType)
            putExtra(NotificationDeepLink.EXTRA_REF_ID, refId)
            putExtra(NotificationDeepLink.EXTRA_TYPE, type)
        }
        val requestCode = (notificationId ?: title).hashCode()
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(applicationContext, Constants.NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(applicationContext).notify(requestCode, notification)
    }
}
