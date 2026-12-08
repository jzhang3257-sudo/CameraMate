package com.splats.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.androidgamesdk.GameActivity;

import edu.wisc.cameramate.R;

import java.io.File;
import java.io.IOException;

/** Hosts the Brush modeling surface in CameraMate's Walk In process. */
public final class WalkInActivity extends GameActivity {
    private View mCover;

    public static int getUnavailableReason(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                || !context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION)) {
            return R.string.walk_in_device_unavailable;
        }
        File library = new File(context.getApplicationInfo().nativeLibraryDir, "libmain.so");
        return library.isFile() ? 0 : R.string.walk_in_build_unavailable;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        System.loadLibrary("main");
        FilePicker.register(this);
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.walk_in_close_enter, R.anim.walk_in_close_exit);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                // Walk In goes back through its own screens first and plays its closing animation; a scan in
                // progress keeps going in the background.
                if (!nativeBack()) finish();
            }
        });

        View root = findViewById(android.R.id.content);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            var safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
        showCover();
    }

    /**
     * Until native code draws, its surface is black. This cover carries on the splash screen instead: the same
     * background and turning ring, centred on the window like the splash screen's. Native code then starts its
     * opening from the same ring and calls {@link #hideCover()}.
     */
    private void showCover() {
        ImageView cover = new ImageView(this);
        cover.setBackgroundColor(ContextCompat.getColor(this, R.color.walk_in_background));
        cover.setScaleType(ImageView.ScaleType.CENTER);
        Drawable ring = ContextCompat.getDrawable(this, R.drawable.walk_in_splash);
        cover.setImageDrawable(ring);
        if (ring instanceof Animatable) ((Animatable) ring).start();
        ((ViewGroup) getWindow().getDecorView()).addView(cover,
            new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mCover = cover;
        mSurfaceView.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int[] at = new int[2];
            view.getLocationInWindow(at);
            FilePicker.introOffsetY = getWindow().getDecorView().getHeight() / 2f - (at[1] + view.getHeight() / 2f);
        });
    }

    void hideCover() {
        View cover = mCover;
        if (cover == null) return;
        mCover = null;
        cover.animate().alpha(0f).setDuration(150).withEndAction(() -> {
            if (cover.getParent() instanceof ViewGroup) ((ViewGroup) cover.getParent()).removeView(cover);
        });
    }

    private static native boolean nativeBack();

    /** T-40: Stop in the training notification. */
    private static native void nativeStopWork();

    /** T-40: whether Walk In is on screen; native code trains on while it is not. */
    private static native void nativeVisible(boolean visible);

    static void stopWork() {
        nativeStopWork();
    }

    @Override
    protected void onStart() {
        super.onStart();
        nativeVisible(true);
    }

    @Override
    protected void onStop() {
        nativeVisible(false);
        super.onStop();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void finish() {
        super.finish();
        // Android 14 and later take the closing transition set in onCreate.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overridePendingTransition(R.anim.walk_in_close_enter, R.anim.walk_in_close_exit);
        }
    }

    @Override
    protected void onDestroy() {
        // Winit allows only one event loop per process, so a fresh Walk In session gets a fresh process.
        // End this one before GameActivity's onDestroy, which waits for the native loop to finish; winit
        // never finishes it, so the process and all its memory would otherwise stay behind.
        if (isFinishing()) Process.killProcess(Process.myPid());
        super.onDestroy();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (!event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
                && !event.isFromSource(InputDevice.SOURCE_MOUSE)
                && !event.isFromSource(InputDevice.SOURCE_STYLUS)) {
            return super.dispatchTouchEvent(event);
        }
        // The native surface uses local coordinates and only accepts the exact touchscreen source.
        mSurfaceView.getLocationInWindow(mLocation);
        MotionEvent touch = MotionEvent.obtain(event);
        try {
            touch.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            touch.offsetLocation(-mLocation[0], -mLocation[1]);
            return super.onTouchEvent(touch);
        } finally {
            touch.recycle();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FilePicker.REQUEST_RECORD) {
            onRecorded(resultCode, data);
            return;
        }
        boolean saving = requestCode == FilePicker.REQUEST_SAVE;
        if (!saving && requestCode != FilePicker.REQUEST_OPEN) return;
        if (!saving) FilePicker.onFileChosen();

        Uri uri = resultCode == RESULT_OK && data != null ? data.getData() : null;
        int fd = -1;
        if (uri != null) {
            try (ParcelFileDescriptor file = getContentResolver().openFileDescriptor(uri, saving ? "wt" : "r")) {
                if (file != null) fd = file.detachFd();
            } catch (IOException | SecurityException error) {
                Toast.makeText(this, R.string.walk_in_file_error, Toast.LENGTH_SHORT).show();
            }
        }
        FilePicker.onPicked(fd);
    }

    /* Generated with the assistance of Anthropic Claude */
    /** T-39: the camera's scan recording goes to the import like a picked file; no recording cancels it. */
    private void onRecorded(int resultCode, Intent data) {
        String path = resultCode == RESULT_OK && data != null
                ? data.getStringExtra(edu.wisc.cameramate.ui.MainActivity.EXTRA_VIDEO_PATH) : null;
        int fd = -1;
        if (path != null) {
            try {
                fd = ParcelFileDescriptor.open(new File(path), ParcelFileDescriptor.MODE_READ_ONLY).detachFd();
                FilePicker.onRecorded(path);
            } catch (IOException error) {
                Toast.makeText(this, R.string.walk_in_record_error, Toast.LENGTH_SHORT).show();
            }
        }
        FilePicker.onPicked(fd);
    }
}
