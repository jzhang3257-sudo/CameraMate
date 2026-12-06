package com.splats.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;

import java.lang.ref.WeakReference;

/** The class and method names are part of Brush's JNI file-picker bridge. */
public final class FilePicker {
    static final int REQUEST_OPEN = 41;
    static final int REQUEST_SAVE = 42;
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

    /** Walk In's own screens decide when to leave; this closes the activity from native code. */
    public static void finishActivity() {
        Activity activity = currentActivity.get();
        if (activity != null) activity.runOnUiThread(activity::finish);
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
