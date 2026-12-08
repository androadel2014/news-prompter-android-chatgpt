package studio.news

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

object Jobs {
    private val network =
        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    private fun work(kind: String, id: String = "") =
        OneTimeWorkRequestBuilder<DeskWorker>()
            .setInputData(workDataOf("kind" to kind, "id" to id))
            .setConstraints(network)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

    fun sync(c: Context) {
        if (!c.studio.prefs.contains("account")) return
        WorkManager.getInstance(c)
            .enqueueUniqueWork("inbox", ExistingWorkPolicy.APPEND_OR_REPLACE, work("inbox"))
    }

    fun token(c: Context) {
        if (c.studio.prefs.contains("account"))
            WorkManager.getInstance(c)
                .enqueueUniqueWork("token", ExistingWorkPolicy.APPEND_OR_REPLACE, work("token"))
    }

    fun take(c: Context, id: String) {
        if (c.studio.prefs.contains("account"))
            WorkManager.getInstance(c)
                .enqueueUniqueWork("take-$id", ExistingWorkPolicy.KEEP, work("take", id))
    }

    fun restore(c: Context) {
        if (!c.studio.prefs.contains("account")) return
        WorkManager.getInstance(c)
            .enqueueUniquePeriodicWork(
                "desk-refresh",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<DeskWorker>(30, TimeUnit.MINUTES)
                    .setInputData(workDataOf("kind" to "periodic"))
                    .setConstraints(network)
                    .build(),
            )
        c.studio.store
            .takes()
            .filter { it.state in listOf("waiting", "uploading", "uploaded") && !it.renamed }
            .forEach { take(c, it.id) }
    }
}

class DeskWorker(private val ctx: Context, params: WorkerParameters) :
    CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            val app = ctx.studio
            if (!app.prefs.contains("account")) return@withContext Result.success()
            val kind = inputData.getString("kind")
            val id = inputData.getString("id").orEmpty()
            try {
                val drive = Drive(ctx)
                val folders = drive.folders()
                when (kind) {
                    "periodic",
                    "inbox" -> {
                        drive.inbox(folders.assignments)
                        app.prefs.edit().putString("syncNote", "Inbox synced").apply()
                        if (kind == "periodic") Jobs.restore(ctx)
                    }
                    "token" ->
                        if (BuildConfig.CLOUD_CONFIGURED) {
                            val current = FirebaseMessaging.getInstance().token.await()
                            drive.writeToken(folders.root, current)
                        }
                    "take" -> {
                        val t = app.store.take(id)
                        if (t.state != "uploaded") {
                            app.store.set(id, "state" to "uploading")
                            drive.upload(t, folders.recordings) { isStopped }
                            app.store.set(id, "state" to "uploaded", "session" to "")
                        }
                        drive.finish(t, folders)
                    }
                }
                Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val note =
                    when {
                        e is UserRecoverableAuthException ||
                            (e is DriveError && e.status in listOf(401, 403)) ->
                            "Open Drive settings and reconnect your Google account."
                        else -> "Drive will retry. Check your connection and Drive storage."
                    }
                app.prefs.edit().putString("syncNote", note).apply()
                Result.retry()
            } finally {
                if (kind == "take" && app.store.take(id).state == "uploading")
                    app.store.set(id, "state" to "waiting")
            }
        }
}

class NewsMessaging : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        Jobs.token(this)
    }

    override fun onDeletedMessages() {
        Jobs.sync(this)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val id = message.data["assignment_id"]?.takeIf { it.isNotBlank() } ?: return
        val headline =
            message.data["headline"]?.takeIf { it.isNotBlank() } ?: "New filming assignment"
        val existing = studio.store.get(id, true)
        if (existing?.done == true) return
        studio.store.save(
            Story(
                id,
                headline,
                message.data["script"].orEmpty(),
                existing?.time ?: System.currentTimeMillis(),
                true,
            )
        )
        Jobs.sync(this)
        if (
            Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
        )
            return
        val intent =
            Intent(this, StudioActivity::class.java)
                .setData(
                    Uri.Builder().scheme("newsdesk").authority("assignment").appendPath(id).build()
                )
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap =
            PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.notification)
                .setContentTitle(headline)
                .setContentText("Open the script and film this assignment")
                .setStyle(NotificationCompat.BigTextStyle().bigText(headline))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(tap)
                .build()
        getSystemService(NotificationManager::class.java).notify(id, 1, notification)
    }

    companion object {
        private const val CHANNEL = "breaking_assignments"

        fun channel(c: Context) {
            c.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(
                    NotificationChannel(
                            CHANNEL,
                            "Filming assignments",
                            NotificationManager.IMPORTANCE_HIGH,
                        )
                        .apply { description = "Breaking stories from your assistant" }
                )
        }
    }
}
