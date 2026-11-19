/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import edu.wisc.cameramate.data.local.PanoramaStitching
import edu.wisc.cameramate.data.local.PanoramaStorage
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Re-stitches a shot set exported from a phone (Share ZIP), to compare stitching changes on real shots. Skipped unless
 * run with `-e restitchDir <folder name>`, where `files/panoramas/<folder name>/` holds the unpacked `shot_NN.jpg`
 * files and `capture.json`; the result is written next to them as `panorama.jpg` and `stitch.json`.
 */
@RunWith(AndroidJUnit4::class)
class PanoramaRestitchTest {
    @Test
    fun restitchAnExportedSet() = runBlocking {
        val name = InstrumentationRegistry.getArguments().getString("restitchDir")
        assumeTrue("no restitchDir argument", !name.isNullOrBlank())
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(PanoramaStorage.root(context), checkNotNull(name))
        assertTrue("missing $dir", File(dir, PanoramaStorage.MANIFEST).exists())
        val photo = PanoramaStitching.stitch(dir) {}
        Log.i("PanoramaRestitchTest", File(dir, PanoramaStitching.REPORT).readText())
        assertTrue(photo.exists())
    }
}
