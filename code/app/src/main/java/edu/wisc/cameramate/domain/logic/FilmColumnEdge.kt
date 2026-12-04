/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.logic

/**
 * T-34: which screen edge of the viewfinder the film column sits on. The camera screen stays portrait (T-24) and
 * only turns its icons by the control rotation, so "the user's left/right" maps to different screen edges:
 * portrait shows the column on the user's left; held sideways it is on the user's right.
 */
enum class FilmColumnEdge {
    LEFT,
    TOP,
    RIGHT,
    BOTTOM;

    val runsVertically: Boolean get() = this == LEFT || this == RIGHT

    /**
     * Centre of the film chip, a [chipWidth]×[chipHeight] label turned with the icons, placed [margin] in from the
     * corner the column leaves free: the user's top-right in portrait, their top-left when held sideways.
     * With the column on the left or bottom that is the screen's top-right corner, otherwise its bottom-left.
     */
    fun chipCentre(frameWidth: Float, frameHeight: Float, chipWidth: Float, chipHeight: Float, margin: Float): Pair<Float, Float> {
        // Turned a quarter, the chip's on-screen footprint swaps width and height.
        val shownWidth = if (runsVertically) chipWidth else chipHeight
        val shownHeight = if (runsVertically) chipHeight else chipWidth
        return if (this == LEFT || this == BOTTOM) {
            frameWidth - margin - shownWidth / 2f to margin + shownHeight / 2f
        } else {
            margin + shownWidth / 2f to frameHeight - margin - shownHeight / 2f
        }
    }

    companion object {
        /** [degrees] is the icon rotation from CameraScreen.setControlRotation: 0, 90, 180 or 270. */
        fun forControlRotation(degrees: Float): FilmColumnEdge = when (((degrees.toInt() % 360) + 360) % 360) {
            // Turned clockwise: icons turn back by 270°, and the user's right is the screen's top edge.
            270 -> TOP
            // Turned anticlockwise: the user's right is the screen's bottom edge.
            90 -> BOTTOM
            // Upside down: the user's left is the screen's right edge.
            180 -> RIGHT
            else -> LEFT
        }
    }
}
