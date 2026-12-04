/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.data.local

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import edu.wisc.cameramate.R
import edu.wisc.cameramate.ui.panorama.PanoramaLibraryActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A set the background queue knows about: waiting its turn, or being stitched. */
sealed interface QueueState {
    data object Waiting : QueueState
    data class Stitching(val progress: Float) : QueueState
}

/**
 * Stitches 360° sets in the background (AC-16), one at a time, so the user never has to wait on a progress page: they
 * can take the next spot, open the album or switch apps. WorkManager keeps the queue across a closed screen and a
 * restarted process; a set that was being stitched when the process died starts again from its shots.
 */
object StitchQueue {
    private const val TAG = "sphere-stitch"
    private const val SET_TAG = "set:"
    internal const val KEY_SET = "set"
    internal const val KEY_WAITING = "waiting"
    internal const val KEY_PROGRESS = "progress"

    private fun name(id: String) = "stitch-$id"

    /** Queues set [id]; a set already queued or being stitched is left as it is. */
    fun enqueue(context: Context, id: String) {
        PanoramaLibrary.dir(context, id)?.let(PanoramaLibrary::clearFailed)
        val request = OneTimeWorkRequestBuilder<StitchWorker>()
            .setInputData(workDataOf(KEY_SET to id))
            .addTag(TAG)
            .addTag(SET_TAG + id)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(name(id), ExistingWorkPolicy.KEEP, request)
    }

    /** Stops stitching set [id]; the partial photo is discarded and the shots stay. */
    fun cancel(context: Context, id: String) {
        WorkManager.getInstance(context).cancelUniqueWork(name(id))
    }

    /** Sets waiting or being stitched, by set id; finished work is left out (its result is in the set's folder). */
    fun states(context: Context): Flow<Map<String, QueueState>> = WorkManager.getInstance(context).getWorkInfosByTagFlow(TAG).map { infos ->
        infos.filter { !it.state.isFinished }.mapNotNull { info ->
            val id = info.tags.firstOrNull { it.startsWith(SET_TAG) }?.removePrefix(SET_TAG) ?: return@mapNotNull null
            val running = info.state == WorkInfo.State.RUNNING && !info.progress.getBoolean(KEY_WAITING, true)
            id to if (running) QueueState.Stitching(info.progress.getFloat(KEY_PROGRESS, 0f)) else QueueState.Waiting
        }.toMap()
    }
}

/**
 * Stitches one set. Workers for several sets may start together; [LOCK] lets one stitch at a time, because one stitch
 * already uses most of the memory a phone gives an app. While it stitches the worker runs as a foreground service with
 * a progress notification, so Android keeps it alive when the user leaves the app.
 */
class StitchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(StitchQueue.KEY_SET) ?: return Result.failure()
        val dir = PanoramaLibrary.dir(applicationContext, id) ?: return Result.failure()
        setProgress(workDataOf(StitchQueue.KEY_WAITING to true))
        return LOCK.withLock {
            if (java.io.File(dir, PanoramaStitching.OUTPUT).isFile) return@withLock Result.success()
            showProgress(id, 0f)
            try {
                coroutineScope {
                    val progress = MutableStateFlow(0f)
                    // At most a few updates a second reach the album and the notification, however often the stitcher reports.
                    val reporter = launch {
                        progress.collect {
                            setProgress(workDataOf(StitchQueue.KEY_WAITING to false, StitchQueue.KEY_PROGRESS to it))
                            showProgress(id, it)
                            delay(REPORT_MILLIS)
                        }
                    }
                    try {
                        PanoramaStitching.stitch(dir) { progress.value = it }
                    } finally {
                        reporter.cancel()
                    }
                }
                StitchNotifications.done(applicationContext, id)
                Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (_: IncompletePanoramaException) {
                fail(dir, id, StitchFailure.INCOMPLETE)
            } catch (_: OutOfMemoryError) {
                fail(dir, id, StitchFailure.MEMORY)
            } catch (_: Exception) {
                fail(dir, id, StitchFailure.OTHER)
            }
        }
    }

    private fun fail(dir: java.io.File, id: String, failure: StitchFailure): Result {
        PanoramaLibrary.markFailed(dir, failure)
        StitchNotifications.failed(applicationContext, id)
        return Result.failure()
    }

    /** Runs as a foreground service with the progress; when Android does not allow that from the background, it runs on without. */
    private suspend fun showProgress(id: String, progress: Float) {
        try {
            setForeground(ForegroundInfo(StitchNotifications.progressId(id), StitchNotifications.progress(applicationContext, progress), serviceType()))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // ForegroundServiceStartNotAllowedException and the like: the stitch continues as ordinary background work.
        }
    }

    private fun serviceType(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
    } else {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = ForegroundInfo(
        StitchNotifications.progressId(inputData.getString(StitchQueue.KEY_SET).orEmpty()),
        StitchNotifications.progress(applicationContext, 0f),
        serviceType()
    )

    private companion object {
        val LOCK = Mutex()
        const val REPORT_MILLIS = 300L
    }
}

/** Notifications of the background stitch: progress while it runs, then ready or failed with a tap to the album. */
object StitchNotifications {
    private const val CHANNEL = "sphere-stitch"
    private const val PROGRESS_BASE = 3600
    private const val RESULT_BASE = 3700
    private const val ID_RANGE = 97

    fun progressId(id: String) = PROGRESS_BASE + Math.floorMod(id.hashCode(), ID_RANGE)

    private fun resultId(id: String) = RESULT_BASE + Math.floorMod(id.hashCode(), ID_RANGE)

    private fun channel(context: Context): String {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.stitch_channel), NotificationManager.IMPORTANCE_LOW)
                    .apply { description = context.getString(R.string.stitch_channel_description) }
            )
        }
        return CHANNEL
    }

    private fun openAlbum(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, PanoramaLibraryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun progress(context: Context, progress: Float): Notification = NotificationCompat.Builder(context, channel(context))
        .setSmallIcon(android.R.drawable.ic_menu_camera)
        .setContentTitle(context.getString(R.string.stitch_notification_title))
        .setContentText(context.getString(R.string.sphere_stitch_progress, (progress * 100).toInt()))
        .setProgress(PERCENT, (progress * PERCENT).toInt(), false)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setContentIntent(openAlbum(context))
        .build()

    fun done(context: Context, id: String) = result(context, id, R.string.stitch_notification_done)

    fun failed(context: Context, id: String) = result(context, id, R.string.stitch_notification_failed)

    /** Notifications are optional: without the permission (Android 13+), the album still shows the result. */
    @SuppressLint("MissingPermission") // Checked just above the call.
    private fun result(context: Context, id: String, text: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val notification = NotificationCompat.Builder(context, channel(context))
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(context.getString(text))
            .setContentText(context.getString(R.string.stitch_notification_open))
            .setAutoCancel(true)
            .setContentIntent(openAlbum(context))
            .build()
        NotificationManagerCompat.from(context).notify(resultId(id), notification)
    }

    private const val PERCENT = 100
}
