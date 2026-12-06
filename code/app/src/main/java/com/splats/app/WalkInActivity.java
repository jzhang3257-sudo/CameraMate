package com.splats.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.androidgamesdk.GameActivity;

import edu.wisc.cameramate.R;

import java.io.File;
import java.io.IOException;

/** Hosts the Brush modeling surface in CameraMate's Walk In process. */
public final class WalkInActivity extends GameActivity {
    public static int getUnavailableReason(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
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
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                // Walk In goes back through its own screens first, and asks before stopping training.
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
    }

    private static native boolean nativeBack();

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
        boolean saving = requestCode == FilePicker.REQUEST_SAVE;
        if (!saving && requestCode != FilePicker.REQUEST_OPEN) return;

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
}
