/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.panorama

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import edu.wisc.cameramate.R
import edu.wisc.cameramate.data.local.NotEnoughSpaceException
import edu.wisc.cameramate.data.local.NotPanoramaException
import edu.wisc.cameramate.data.local.PanoramaExport
import edu.wisc.cameramate.data.local.PanoramaLibrary
import edu.wisc.cameramate.data.local.PanoramaStorage
import edu.wisc.cameramate.data.local.QueueState
import edu.wisc.cameramate.data.local.SphereSet
import edu.wisc.cameramate.data.local.StitchQueue
import edu.wisc.cameramate.data.local.TourStorage
import edu.wisc.cameramate.domain.logic.Tour
import edu.wisc.cameramate.ui.CameraPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The 360° album: every walk-through and shot set on the phone with where it stands (interrupted, waiting, stitching,
 * ready, failed). Its state comes from the sets' folders and the background queue, so leaving a screen, switching apps
 * or a restarted process never loses a set. Tapping a set opens [SphereSetActivity]; a walk-through offers view,
 * continue, share and delete.
 */
class PanoramaLibraryActivity : ComponentActivity() {
    private lateinit var list: LinearLayout
    private var queue: Map<String, QueueState> = emptyMap()
    private var picking = false

    /** T-20: the system photo picker shares only the photo the user chooses. */
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        picking = false
        if (uri != null) openPhoto(uri)
    }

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
                PanoramaExport.clean(this@PanoramaLibraryActivity)
                StitchQueue.states(this@PanoramaLibraryActivity).collect {
                    queue = it
                    refresh()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        refresh()
    }

    private fun refresh() {
        lifecycleScope.launch {
            val sets = runCatching { PanoramaLibrary.list(this@PanoramaLibraryActivity) }.getOrDefault(emptyList())
            val tours = runCatching { TourStorage.list(this@PanoramaLibraryActivity) }.getOrDefault(emptyList())
            render(sets, tours)
        }
    }

    private fun render(sets: List<SphereSet>, tours: List<Tour>) {
        list.removeAllViews()
        if (sets.isEmpty() && tours.isEmpty()) {
            list.addView(
                PanoramaUi.text(this, 15).apply {
                    setText(R.string.album_empty)
                    gravity = Gravity.CENTER
                },
                rowParams()
            )
        }
        if (tours.isNotEmpty()) list.addView(header(R.string.album_tours))
        val byId = sets.associateBy { it.id }
        for (tour in tours) {
            val ready = tour.spots.count { byId[it.folder]?.photo?.isFile == true }
            val state = getString(if (tour.finished) R.string.album_tour_finished else R.string.album_tour_in_progress)
            val subtitle = resources.getQuantityString(R.plurals.album_tour_spots, tour.spots.size, tour.spots.size, ready) + " · " + state
            list.addView(row(PanoramaUi.date(tour.createdAtMillis), subtitle) { openTour(tour, ready) }, rowParams())
        }
        if (sets.isNotEmpty()) list.addView(header(R.string.album_sets))
        val tourOf = tours.flatMap { tour -> tour.spots.map { it.folder to tour } }.toMap()
        for (set in sets) {
            val parts = mutableListOf(PanoramaUi.status(this, set, queue[set.id]), PanoramaUi.size(this, set.bytes))
            if (tourOf[set.id] != null) parts += getString(R.string.album_in_tour)
            list.addView(
                row(PanoramaUi.date(set.createdAtMillis), parts.joinToString(" · ")) { startActivity(SphereSetActivity.intent(this, set.id)) },
                rowParams()
            )
        }
    }

    private fun openTour(tour: Tour, ready: Int) {
        val title = getString(R.string.album_tour_title, PanoramaUi.date(tour.createdAtMillis))
        val items = arrayOf(
            getString(R.string.album_tour_view),
            getString(R.string.album_tour_continue),
            getString(R.string.album_tour_share),
            getString(R.string.album_tour_delete)
        )
        AlertDialog.Builder(this).setTitle(title).setItems(items) { _, which ->
            when (which) {
                0 -> if (ready >= 2) {
                    startActivity(
                        TourViewerActivity.intent(this, tour.id)
                    )
                } else {
                    Toast.makeText(this, R.string.album_tour_not_ready, Toast.LENGTH_LONG).show()
                }
                1 -> startActivity(SphereCaptureActivity.continueTourIntent(this, tour.id))
                2 -> shareTour(tour)
                else -> confirmDeleteTour(tour)
            }
        }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun shareTour(tour: Tour) {
        Toast.makeText(this, R.string.album_preparing, Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            try {
                val uri = PanoramaExport.uri(this@PanoramaLibraryActivity, PanoramaExport.tourZip(this@PanoramaLibraryActivity, tour))
                val send = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(Intent.createChooser(send, getString(R.string.album_tour_share)))
            } catch (e: CancellationException) {
                throw e
            } catch (_: NotEnoughSpaceException) {
                Toast.makeText(this@PanoramaLibraryActivity, R.string.album_no_space, Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
                Toast.makeText(this@PanoramaLibraryActivity, R.string.sphere_share_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun confirmDeleteTour(tour: Tour) {
        AlertDialog.Builder(this)
            .setTitle(R.string.album_tour_delete)
            .setMessage(R.string.album_tour_delete_message)
            .setPositiveButton(R.string.album_delete) { _, _ ->
                lifecycleScope.launch {
                    runCatching { TourStorage.delete(this@PanoramaLibraryActivity, tour.id) }
                    refresh()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Copies a picked 360° photo into app-private storage and opens it in the viewer (T-20). */
    private fun openPhoto(uri: Uri) {
        lifecycleScope.launch {
            try {
                val photo = PanoramaStorage.openForViewing(this@PanoramaLibraryActivity, uri)
                startActivity(PanoramaViewerActivity.intent(this@PanoramaLibraryActivity, photo))
            } catch (e: CancellationException) {
                throw e
            } catch (_: NotPanoramaException) {
                Toast.makeText(this@PanoramaLibraryActivity, R.string.sphere_not_360, Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
                Toast.makeText(this@PanoramaLibraryActivity, R.string.viewer_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun header(text: Int) = PanoramaUi.text(this, 13, bold = true).apply {
        setText(text)
        setTextColor(Color.argb(190, 255, 255, 255))
        setPadding(dp(4), dp(18), 0, dp(6))
    }

    private fun row(title: String, subtitle: String, click: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(CameraPalette.control)
        }
        isClickable = true
        isFocusable = true
        contentDescription = "$title. $subtitle"
        setOnClickListener { click() }
        addView(PanoramaUi.text(context, 15, bold = true).apply { text = title })
        addView(
            PanoramaUi.text(context, 13).apply {
                text = subtitle
                setTextColor(Color.argb(200, 255, 255, 255))
            }
        )
    }

    private fun rowParams() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }

    private fun buildLayout(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        val bar = PanoramaUi.bar(this, getString(R.string.album_title)) { finish() }
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(list, FrameLayout.LayoutParams(-1, -2)) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val actions = LinearLayout(this).apply { setPadding(0, dp(8), 0, 0) }
        actions.addView(
            PanoramaUi.button(this, getString(R.string.sphere_open_photo), false) {
                if (!picking) {
                    picking = true
                    pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            }.apply { contentDescription = getString(R.string.sphere_open_photo_description) },
            LinearLayout.LayoutParams(0, dp(50), 1f).apply { rightMargin = dp(8) }
        )
        actions.addView(
            PanoramaUi.button(this, getString(R.string.album_new_set), true) {
                // Back to the 360° screen when it is underneath, otherwise a new one.
                startActivity(Intent(this, SphereCaptureActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                finish()
            },
            LinearLayout.LayoutParams(0, dp(50), 1f)
        )
        root.addView(actions, LinearLayout.LayoutParams(-1, -2))
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            bar.setPadding(dp(8) + safe.left, safe.top, dp(16) + safe.right, 0)
            scroll.setPadding(dp(16) + safe.left, 0, dp(16) + safe.right, dp(8))
            scroll.clipToPadding = false
            actions.setPadding(dp(16) + safe.left, dp(8), dp(16) + safe.right, dp(12) + safe.bottom)
            insets
        }
        return root
    }

    private fun dp(value: Int) = PanoramaUi.dp(this, value)

    companion object {
        fun intent(context: Context): Intent = Intent(context, PanoramaLibraryActivity::class.java)
    }
}
