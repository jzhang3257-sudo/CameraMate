/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.panorama

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import edu.wisc.cameramate.R
import edu.wisc.cameramate.data.local.NotEnoughSpaceException
import edu.wisc.cameramate.data.local.PanoramaExport
import edu.wisc.cameramate.data.local.PanoramaLibrary
import edu.wisc.cameramate.data.local.PanoramaStitching
import edu.wisc.cameramate.data.local.QueueState
import edu.wisc.cameramate.data.local.SphereSet
import edu.wisc.cameramate.data.local.SphereSetStatus
import edu.wisc.cameramate.data.local.StitchQueue
import edu.wisc.cameramate.data.local.TourStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One 360° set in the album: its flat preview when made, where it stands, and what can be done with it. Everything
 * the set can be turned into is exported from one dialog (save to Photos, share the photo, share the shots as a ZIP),
 * and no export closes the page or stops the photo from being made.
 */
class SphereSetActivity : ComponentActivity() {
    private lateinit var title: TextView
    private lateinit var preview: ImageView
    private lateinit var status: TextView
    private lateinit var details: TextView
    private lateinit var actions: LinearLayout
    private var set: SphereSet? = null
    private var queue: QueueState? = null
    private var previewBitmap: Bitmap? = null
    private var previewOf: String? = null
    private var tourName: String? = null

    private val id: String get() = intent.getStringExtra(EXTRA_SET).orEmpty()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContentView(buildLayout())
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                StitchQueue.states(this@SphereSetActivity).collect {
                    queue = it[id]
                    refresh()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        refresh()
    }

    override fun onDestroy() {
        preview.setImageDrawable(null)
        previewBitmap?.recycle()
        previewBitmap = null
        super.onDestroy()
    }

    private fun refresh() {
        lifecycleScope.launch {
            val loaded = PanoramaLibrary.load(this@SphereSetActivity, id)
            if (loaded == null) {
                Toast.makeText(this@SphereSetActivity, R.string.album_set_missing, Toast.LENGTH_LONG).show()
                finish()
                return@launch
            }
            tourName = runCatching { TourStorage.list(this@SphereSetActivity) }.getOrDefault(emptyList())
                .firstOrNull { tour -> tour.spots.any { it.folder == id } }?.let { PanoramaUi.date(it.createdAtMillis) }
            set = loaded
            render(loaded)
        }
    }

    private fun render(set: SphereSet) {
        title.text = PanoramaUi.date(set.createdAtMillis)
        status.text = PanoramaUi.status(this, set, queue)
        val lines = mutableListOf<String>()
        if (queue == null && set.status == SphereSetStatus.FAILED) lines += getString(PanoramaUi.failure(set.failure))
        lines += if (set.hasShots) {
            getString(R.string.album_set_shots, set.taken, set.total, PanoramaUi.size(this, set.bytes))
        } else {
            getString(R.string.album_set_photo_only, PanoramaUi.size(this, set.bytes))
        }
        tourName?.let { lines += getString(R.string.album_set_in_tour, it) }
        details.text = lines.joinToString("\n")
        showPreview(set)
        actions.removeAllViews()
        val q = queue
        when {
            q != null -> action(R.string.album_cancel_stitch, false) { cancelStitch(set) }
            set.status == SphereSetStatus.DONE -> {
                action(R.string.sphere_view_360, true) { startActivity(PanoramaViewerActivity.intent(this, set.photo)) }
                action(R.string.album_export, false) { export(set) }
                if (set.hasShots) action(R.string.album_delete_shots, false) { confirmDeleteShots(set) }
            }
            set.status == SphereSetStatus.INTERRUPTED -> {
                action(R.string.album_continue, true) {
                    startActivity(SphereCaptureActivity.resumeIntent(this, set.id))
                    finish()
                }
                action(R.string.album_export, false) { export(set) }
            }
            set.status == SphereSetStatus.FAILED -> {
                action(R.string.sphere_try_again, true) { StitchQueue.enqueue(this, set.id) }
                action(R.string.album_export, false) { export(set) }
            }
            else -> {
                action(R.string.sphere_make_photo, true) { StitchQueue.enqueue(this, set.id) }
                action(R.string.album_export, false) { export(set) }
            }
        }
        action(R.string.album_delete, false) { confirmDelete(set) }
    }

    private fun showPreview(set: SphereSet) {
        if (set.status != SphereSetStatus.DONE) {
            preview.visibility = View.GONE
            return
        }
        preview.visibility = View.VISIBLE
        if (previewOf == set.id && previewBitmap != null) return
        previewOf = set.id
        lifecycleScope.launch {
            try {
                val bitmap = PanoramaStitching.preview(set.photo)
                previewBitmap?.recycle()
                previewBitmap = bitmap
                preview.setImageBitmap(bitmap)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                preview.visibility = View.GONE
            }
        }
    }

    private fun cancelStitch(set: SphereSet) {
        StitchQueue.cancel(this, set.id)
        Toast.makeText(this, R.string.album_stitch_cancelled, Toast.LENGTH_SHORT).show()
    }

    /** One dialog for every way out of the app; several can be picked and they never get in each other's way. */
    private fun export(set: SphereSet) {
        val choices = buildList {
            if (set.photo.isFile) {
                add(Export.SAVE)
                add(Export.PHOTO)
            }
            if (set.hasShots) add(Export.SHOTS)
        }
        if (choices.isEmpty()) return
        val labels = choices.map {
            when (it) {
                Export.SAVE -> getString(if (set.savedToPhotos) R.string.album_export_save_again else R.string.sphere_save_photos)
                Export.PHOTO -> getString(R.string.album_export_photo)
                Export.SHOTS -> getString(R.string.album_export_shots)
            }
        }
        val picked = BooleanArray(choices.size) { choices[it] == Export.PHOTO || (choices.size == 1) }
        AlertDialog.Builder(this)
            .setTitle(R.string.album_export)
            .setMultiChoiceItems(labels.toTypedArray(), picked) { _, which, checked -> picked[which] = checked }
            .setPositiveButton(R.string.album_export_go) { _, _ ->
                val chosen = choices.filterIndexed { index, _ -> picked[index] }.toSet()
                if (chosen.isEmpty()) Toast.makeText(this, R.string.album_export_none, Toast.LENGTH_SHORT).show() else runExport(set, chosen)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun runExport(set: SphereSet, chosen: Set<Export>) {
        if (Export.SHOTS in chosen) Toast.makeText(this, R.string.album_preparing, Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            try {
                if (Export.SAVE in chosen) {
                    try {
                        val uri = PanoramaStitching.saveToPhotos(this@SphereSetActivity, set.photo)
                        withContext(Dispatchers.IO) { PanoramaLibrary.markSaved(set.dir, uri.toString()) }
                        Toast.makeText(this@SphereSetActivity, R.string.sphere_saved, Toast.LENGTH_SHORT).show()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // The other exports chosen still go ahead.
                        Toast.makeText(this@SphereSetActivity, R.string.sphere_save_failed, Toast.LENGTH_LONG).show()
                    }
                }
                val uris = ArrayList<Uri>()
                if (Export.PHOTO in chosen) uris += FileProvider.getUriForFile(this@SphereSetActivity, "$packageName.files", set.photo)
                if (Export.SHOTS in chosen) uris += PanoramaExport.uri(this@SphereSetActivity, PanoramaExport.shotsZip(this@SphereSetActivity, set.dir))
                if (uris.isNotEmpty()) share(uris, chosen)
            } catch (e: CancellationException) {
                throw e
            } catch (_: NotEnoughSpaceException) {
                Toast.makeText(this@SphereSetActivity, R.string.album_no_space, Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
                Toast.makeText(this@SphereSetActivity, R.string.sphere_share_error, Toast.LENGTH_LONG).show()
            }
            refresh()
        }
    }

    private fun share(uris: ArrayList<Uri>, chosen: Set<Export>) {
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).setType(if (Export.PHOTO in chosen) "image/jpeg" else "application/zip").putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, getString(R.string.sphere_share_photo_chooser)))
    }

    private fun confirmDeleteShots(set: SphereSet) {
        AlertDialog.Builder(this)
            .setTitle(R.string.album_delete_shots)
            .setMessage(R.string.album_delete_shots_message)
            .setPositiveButton(R.string.album_delete) { _, _ ->
                lifecycleScope.launch {
                    runCatching { PanoramaLibrary.deleteShots(set) }
                    refresh()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmDelete(set: SphereSet) {
        val message = if (tourName != null) R.string.album_delete_in_tour_message else R.string.album_delete_message
        AlertDialog.Builder(this)
            .setTitle(R.string.album_delete_title)
            .setMessage(message)
            .setPositiveButton(R.string.album_delete) { _, _ ->
                lifecycleScope.launch {
                    runCatching { PanoramaLibrary.delete(this@SphereSetActivity, set) }
                    finish()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun action(label: Int, primary: Boolean, click: () -> Unit) {
        actions.addView(PanoramaUi.button(this, getString(label), primary, click), LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(8) })
    }

    private fun buildLayout(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        val bar = PanoramaUi.bar(this, getString(R.string.album_title)) { finish() }
        title = bar.getChildAt(1) as TextView
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        preview = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = getString(R.string.sphere_stitch_preview_description)
        }
        column.addView(preview, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        status = PanoramaUi.text(this, 17, bold = true).apply { gravity = Gravity.CENTER }
        column.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        details = PanoramaUi.text(this, 14).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.argb(200, 255, 255, 255))
        }
        column.addView(details, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        val scroll = ScrollView(this).apply { addView(column, FrameLayout.LayoutParams(-1, -2)) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            bar.setPadding(dp(8) + safe.left, safe.top, dp(16) + safe.right, 0)
            scroll.setPadding(dp(20) + safe.left, 0, dp(20) + safe.right, dp(16) + safe.bottom)
            scroll.clipToPadding = false
            insets
        }
        return root
    }

    private fun dp(value: Int) = PanoramaUi.dp(this, value)

    private enum class Export { SAVE, PHOTO, SHOTS }

    companion object {
        private const val EXTRA_SET = "set"

        fun intent(context: Context, id: String): Intent = Intent(context, SphereSetActivity::class.java).putExtra(EXTRA_SET, id)
    }
}
