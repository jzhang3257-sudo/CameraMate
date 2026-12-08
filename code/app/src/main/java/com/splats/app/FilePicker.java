package com.splats.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;

import edu.wisc.cameramate.ui.MainActivity;

import java.io.File;
import java.lang.ref.WeakReference;

/** The class and method names are part of Brush's JNI file-picker bridge. */
public final class FilePicker {
    static final int REQUEST_OPEN = 41;
    static final int REQUEST_SAVE = 42;
    static final int REQUEST_RECORD = 43;
    static final int REQUEST_NOTIFICATIONS = 44;

    /** {@code adb shell setprop debug.walkin.keep_recording 1} keeps recorded scans after their import. */
    private static final String KEEP_RECORDING_PROPERTY = "debug.walkin.keep_recording";

    /** The scan recorded in CameraMate's camera that is being imported (T-39); it goes once its dataset is built. */
    private static volatile File pendingRecording;
    private static volatile WeakReference<Activity> currentActivity = new WeakReference<>(null);
    private static volatile Context appContext;

    private FilePicker() {}

    static void register(Activity activity) {
        currentActivity = new WeakReference<>(activity);
        appContext = activity.getApplicationContext();
    }

    public static void startDocumentPicker(String filename) {
        Activity activity = currentActivity.get();
        if (activity == null) {
            onPicked(-1);
            return;
        }
        activity.runOnUiThread(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) {
                onPicked(-1);
                return;
            }
            boolean saving = filename != null;
            Intent intent = new Intent(saving ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType(saving ? "application/octet-stream" : "*/*");
            if (saving) intent.putExtra(Intent.EXTRA_TITLE, filename);
            try {
                activity.startActivityForResult(intent, saving ? REQUEST_SAVE : REQUEST_OPEN);
            } catch (ActivityNotFoundException exception) {
                onPicked(-1);
            }
        });
    }

    /* Generated with the assistance of Anthropic Claude */
    /**
     * T-39: New scan's Record. Opens CameraMate's camera in scan mode; the recorded video comes back through
     * {@link #onRecorded} like a picked file. A recording left by an earlier import that failed is removed first.
     */
    public static void startRecorder() {
        Activity activity = currentActivity.get();
        if (activity == null) {
            onPicked(-1);
            return;
        }
        activity.runOnUiThread(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) {
                onPicked(-1);
                return;
            }
            pendingRecording = null;
            if (!keepRecordings()) {
                File[] old = new File(activity.getFilesDir(), MainActivity.SCAN_FOLDER).listFiles();
                if (old != null) {
                    for (File file : old) {
                        if (!file.delete()) android.util.Log.w("WalkIn", "Could not remove " + file);
                    }
                }
            }
            Intent intent = new Intent(MainActivity.ACTION_RECORD_SCAN).setClass(activity, MainActivity.class);
            try {
                activity.startActivityForResult(intent, REQUEST_RECORD);
            } catch (ActivityNotFoundException exception) {
                onPicked(-1);
            }
        });
    }

    /** The camera returned the recording at [path], which the import now reads. */
    static void onRecorded(String path) {
        pendingRecording = new File(path);
    }

    /** A picked file replaces any recording waiting to be imported. */
    static void onFileChosen() {
        pendingRecording = null;
    }

    private static boolean keepRecordings() {
        return "1".equals(VideoDataset.systemProperty(KEEP_RECORDING_PROPERTY));
    }

    /** After a successful import, the recorded scan and its focal-length JSON are deleted unless kept. */
    private static void importSucceeded() {
        File recording = pendingRecording;
        pendingRecording = null;
        if (recording == null) return;
        if (keepRecordings()) {
            android.util.Log.i("WalkIn", "Keeping the recorded scan " + recording);
            return;
        }
        String name = recording.getName();
        File json = new File(recording.getParentFile(), name.substring(0, name.lastIndexOf('.') + 1) + "json");
        if (!recording.delete()) android.util.Log.w("WalkIn", "Could not remove " + recording);
        if (json.isFile() && !json.delete()) android.util.Log.w("WalkIn", "Could not remove " + json);
    }

    /** Walk In's own screens decide when to leave; this closes the activity from native code. */
    public static void finishActivity() {
        Activity activity = currentActivity.get();
        if (activity != null) activity.runOnUiThread(activity::finish);
    }

    /** T-40: leaves for the camera with a scan in progress, keeping the activity and its process running. */
    public static void moveToBack() {
        Activity activity = currentActivity.get();
        if (activity != null) activity.runOnUiThread(() -> activity.moveTaskToBack(true));
    }

    private static volatile boolean askedNotifications;

    /** T-40: the progress notification of the scan in progress, which keeps the process running in the background. */
    public static void showWork(String title, String text, int step, int total, boolean canStop) {
        Context context = appContext;
        if (context == null) return;
        Activity activity = currentActivity.get();
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && activity != null && !askedNotifications
                && androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            askedNotifications = true;
            activity.runOnUiThread(() -> androidx.core.app.ActivityCompat.requestPermissions(activity,
                new String[] {android.Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS));
        }
        WalkInTrainingService.show(context, title, text, step, total, canStop);
    }

    /** T-40: nothing is in progress any more; [readyTitle], when not null, is left as a notification. */
    public static void endWork(String readyTitle, String readyText) {
        Context context = appContext;
        if (context != null) WalkInTrainingService.end(context, readyTitle, readyText);
    }

    /** How far the window's centre lies below the centre of Walk In's drawing area, in pixels. */
    static volatile float introOffsetY;

    /** Native code asks this once, to start its opening where the splash screen's ring was. */
    public static float introOffset() {
        return introOffsetY;
    }

    /** Native code drew its first frame, which looks like the cover shown until then. */
    public static void firstFrameDrawn() {
        Activity activity = currentActivity.get();
        if (activity instanceof WalkInActivity) {
            activity.runOnUiThread(((WalkInActivity) activity)::hideCover);
        }
    }

    /**
     * Turns a video into {@code dataset.zip} in [outDir], through {@link VideoDataset}. Native code calls this
     * off the main thread; it blocks until done and returns null, or returns why it failed.
     */
    public static String buildVideoDataset(String video, String outDir) {
        try {
            VideoDataset.build(appContext, video, new java.io.File(outDir));
            importSucceeded();
            return null;
        } catch (Throwable error) {
            android.util.Log.w("WalkIn", "Could not build a dataset from the video", error);
            String message = error.getMessage();
            return message != null ? message : error.toString();
        }
    }

    static void onPicked(int fd) {
        onFilePickerResult(fd);
    }

    private static native void onFilePickerResult(int fd);
}
