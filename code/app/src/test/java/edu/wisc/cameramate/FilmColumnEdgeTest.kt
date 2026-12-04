/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.logic.FilmColumnEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmColumnEdgeTest {
    @Test
    fun portraitUsesTheLeftEdge() {
        assertEquals(FilmColumnEdge.LEFT, FilmColumnEdge.forControlRotation(0f))
        assertEquals(FilmColumnEdge.LEFT, FilmColumnEdge.forControlRotation(360f))
        assertTrue(FilmColumnEdge.LEFT.runsVertically)
    }

    @Test
    fun sidewaysUsesTheUsersRightEdge() {
        // Phone turned clockwise: icons turn by 270°, and the screen's top edge faces the user's right.
        assertEquals(FilmColumnEdge.TOP, FilmColumnEdge.forControlRotation(270f))
        assertEquals(FilmColumnEdge.TOP, FilmColumnEdge.forControlRotation(-90f))
        // Phone turned anticlockwise: the screen's bottom edge faces the user's right.
        assertEquals(FilmColumnEdge.BOTTOM, FilmColumnEdge.forControlRotation(90f))
        assertFalse(FilmColumnEdge.TOP.runsVertically)
        assertFalse(FilmColumnEdge.BOTTOM.runsVertically)
    }

    @Test
    fun upsideDownKeepsTheColumnOnTheUsersLeft() {
        assertEquals(FilmColumnEdge.RIGHT, FilmColumnEdge.forControlRotation(180f))
    }

    @Test
    fun chipTakesTheFreeCornerAndSwapsItsFootprintWhenSideways() {
        // A 120×32 chip in a 400×600 window, 8 from the edges.
        val portrait = FilmColumnEdge.LEFT.chipCentre(400f, 600f, 120f, 32f, 8f)
        assertEquals(400f - 8f - 60f to 8f + 16f, portrait)
        // Turned anticlockwise (column at the screen bottom): screen top-right, footprint 32 wide and 120 tall.
        assertEquals(400f - 8f - 16f to 8f + 60f, FilmColumnEdge.BOTTOM.chipCentre(400f, 600f, 120f, 32f, 8f))
        // Turned clockwise (column at the screen top): screen bottom-left.
        assertEquals(8f + 16f to 600f - 8f - 60f, FilmColumnEdge.TOP.chipCentre(400f, 600f, 120f, 32f, 8f))
        assertEquals(8f + 60f to 600f - 8f - 16f, FilmColumnEdge.RIGHT.chipCentre(400f, 600f, 120f, 32f, 8f))
    }
}
