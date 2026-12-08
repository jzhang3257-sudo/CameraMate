package com.splats.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import edu.wisc.cameramate.R;

/* Generated with the assistance of Anthropic Claude */
/**
 * T-40: keeps Walk In's process running while a scan trains, or a video is read and placed, with Walk In in the
 * background. It shows the progress, with Stop while a scan trains, and holds a partial wake lock. Native code
 * starts and updates it through {@link FilePicker}; if Android ends the process anyway, the scan comes back
 * paused at its last saved model.
 */
public final class WalkInTrainingService extends Service {
    private static final String CHANNEL = "walk-in-training";
    /** The scan that finished while Walk In was in the background: default importance, so it is not folded away. */
    private static final String READY_CHANNEL = "walk-in-ready";
    private static final int PROGRESS_ID = 4100;
    private static final int READY_ID = 4101;
    private static final String ACTION_STOP = "com.splats.app.action.STOP_TRAINING";
    private static final String WAKE_LOCK_TAG = "CameraMate:WalkInTraining";
    /** A wake lock must have a time limit; a long training renews it with each progress update. */
    private static final long WAKE_LOCK_MILLIS = 10 * 60 * 1000L;

    private static volatile Notification sLatest;
    private static volatile boolean sRunning;
    private static volatile WalkInTrainingService sInstance;

    private PowerManager.WakeLock mWakeLock;

    /** Shows or updates the progress; the first call starts the service. Any thread. */
    static void show(Context context, String title, String text, int step, int total, boolean canStop) {
        Notification notification = progress(context, title, text, step, total, canStop);
        sLatest = notification;
        context.getSystemService(NotificationManager.class).cancel(READY_ID);
        if (!sRunning) {
            sRunning = true;
            try {
                ContextCompat.startForegroundService(context, new Intent(context, WalkInTrainingService.class));
            } catch (RuntimeException error) {
                // Android may refuse a foreground service from the background (ForegroundServiceStartNotAllowedException):
                // the work then runs for as long as the process lives.
                sRunning = false;
                android.util.Log.w("WalkIn", "Could not start the training service", error);
            }
            return;
        }
        context.getSystemService(NotificationManager.class).notify(PROGRESS_ID, notification);
        WalkInTrainingService service = sInstance;
        if (service != null) service.holdWakeLock();
    }

    /** Ends the service; [readyTitle], when given, stays as a notification that opens Walk In. Any thread. */
    static void end(Context context, String readyTitle, String readyText) {
        if (sRunning) {
            sRunning = false;
            context.stopService(new Intent(context, WalkInTrainingService.class));
        }
        if (readyTitle != null) {
            Notification ready = new NotificationCompat.Builder(context, readyChannel(context))
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle(readyTitle)
                .setContentText(readyText)
                .setAutoCancel(true)
                .setContentIntent(openWalkIn(context))
                .build();
            context.getSystemService(NotificationManager.class).notify(READY_ID, ready);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            // A Stop from a notification left by a process that has ended has nothing to stop.
            if (sRunning) WalkInActivity.stopWork();
            else stopSelf();
            return START_NOT_STICKY;
        }
        sInstance = this;
        Notification notification = sLatest;
        if (notification == null) notification = progress(this, getString(R.string.walk_in_open), "", 0, 0, false);
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
            ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            : ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
        startForeground(PROGRESS_ID, notification, type);
        holdWakeLock();
        if (!sRunning) stopSelf();
        // Without Walk In's native code nothing would train: a restarted service would only show a stale notification.
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        sInstance = null;
        if (mWakeLock != null && mWakeLock.isHeld()) mWakeLock.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void holdWakeLock() {
        if (mWakeLock == null) {
            mWakeLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG);
            mWakeLock.setReferenceCounted(false);
        }
        mWakeLock.acquire(WAKE_LOCK_MILLIS);
    }

    private static Notification progress(Context context, String title, String text, int step, int total, boolean canStop) {
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, channel(context))
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(Math.max(total, 0), Math.max(Math.min(step, total), 0), total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openWalkIn(context));
        if (canStop) {
            Intent stop = new Intent(context, WalkInTrainingService.class).setAction(ACTION_STOP);
            PendingIntent pending = PendingIntent.getService(context, 1, stop,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            builder.addAction(0, context.getString(R.string.walk_in_stop_training), pending);
        }
        return builder.build();
    }

    private static PendingIntent openWalkIn(Context context) {
        Intent open = new Intent(context, WalkInActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static String channel(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL,
                context.getString(R.string.walk_in_training_channel), NotificationManager.IMPORTANCE_LOW);
            channel.setDescription(context.getString(R.string.walk_in_training_channel_description));
            manager.createNotificationChannel(channel);
        }
        return CHANNEL;
    }

    private static String readyChannel(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager.getNotificationChannel(READY_CHANNEL) == null) {
            NotificationChannel channel = new NotificationChannel(READY_CHANNEL,
                context.getString(R.string.walk_in_ready_channel), NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription(context.getString(R.string.walk_in_ready_channel_description));
            manager.createNotificationChannel(channel);
        }
        return READY_CHANNEL;
    }
}
