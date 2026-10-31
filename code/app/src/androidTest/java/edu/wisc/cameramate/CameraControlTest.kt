/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import edu.wisc.cameramate.camera.CameraSession
import edu.wisc.cameramate.domain.model.CameraAdjustments
import edu.wisc.cameramate.ui.MainActivity
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CameraControlTest {
    @Test
    fun nonNeutralControlsReachTheLiveCamera() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        withContext(Dispatchers.Main) {
            val field = MainActivity::class.java.getDeclaredField("camera").apply { isAccessible = true }
            val camera = field.get(activity) as CameraSession
            withTimeout(15000) {
                while (runCatching { camera.capabilities() }.isFailure) delay(100)
            }
            val before = camera.capabilities()
            try {
                val result = camera.apply(CameraAdjustments(2.0, -1.0, null))
                withTimeout(5000) {
                    while (kotlin.math.abs(camera.capabilities().getDouble("zoomCurrent") - 2.0) > 0.01) delay(100)
                }
                val after = camera.capabilities()
                assertEquals(2.0, after.getDouble("zoomCurrent"), 0.01)
                assertEquals(-1.0, after.getDouble("exposureCurrentEv"), 0.01)
                assertEquals("applied", result.getJSONObject(0).getString("status"))
                assertEquals("applied", result.getJSONObject(1).getString("status"))
                File(context.filesDir, "camera-verification.json").writeText(
                    JSONObject().put("before", before).put("after", after).put("results", result).toString(2)
                )
            } finally {
                camera.apply(CameraAdjustments(1.0, 0.0, null))
            }
        }
    }
}
