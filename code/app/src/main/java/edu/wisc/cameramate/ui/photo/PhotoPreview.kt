/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.ui.photo

import android.graphics.Bitmap
import android.widget.ImageView
import androidx.lifecycle.LifecycleCoroutineScope
import edu.wisc.cameramate.image.ImagePipeline
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Keeps before/after switching immediate while bounding preview memory to two images. */
class PhotoPreview(private val view: ImageView, private val scope: LifecycleCoroutineScope) {
    private val cache = linkedMapOf<String, Bitmap>()
    private var job: Job? = null
    private var path: String? = null

    fun show(file: File, enhanced: Boolean, onError: () -> Unit) {
        val requested = file.absolutePath
        view.contentDescription = if (enhanced) "Enhanced photo" else "Original photo"
        if (path == requested) return
        path = requested
        job?.cancel()
        cache[requested]?.let {
            view.setImageBitmap(it)
            return
        }
        job = scope.launch {
            var decoded: Bitmap? = null
            try {
                withContext(Dispatchers.IO) { decoded = ImagePipeline.decode(file, 1600) }
                if (path != requested) return@launch
                val bitmap = checkNotNull(decoded)
                view.setImageBitmap(bitmap)
                cache[requested] = bitmap
                decoded = null
                while (cache.size > 2) cache.remove(cache.keys.first())?.recycle()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onError()
            } finally {
                decoded?.recycle()
            }
        }
    }

    fun clear() {
        path = null
        job?.cancel()
        view.setImageDrawable(null)
        cache.values.forEach(Bitmap::recycle)
        cache.clear()
    }
}
