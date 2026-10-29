/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.logic.CompositionGeometry
import edu.wisc.cameramate.domain.model.FocusPoint
import org.junit.Assert.*
import org.junit.Test

class CompositionGeometryTest {
    @Test
    fun letterboxAndPillarboxAreExcluded() {
        assertTrue(CompositionGeometry.insideFitCenter(FocusPoint(0.5, 0.5), 400, 300, 400, 800))
        assertFalse(CompositionGeometry.insideFitCenter(FocusPoint(0.5, 0.1), 400, 300, 400, 800))
        assertFalse(CompositionGeometry.insideFitCenter(FocusPoint(0.1, 0.5), 300, 400, 800, 400))
        assertFalse(CompositionGeometry.insideFitCenter(FocusPoint(0.5, 0.5), 0, 400, 800, 400))
    }

    @Test
    fun centeredSubjectStaysCentered() = assertEquals(FocusPoint(0.5, 0.5), CompositionGeometry.remap(FocusPoint(0.5, 0.5), 1.0, 2.0))

    @Test
    fun offCenterSubjectMovesWithZoom() = assertEquals(FocusPoint(0.75, 0.25), CompositionGeometry.remap(FocusPoint(0.625, 0.375), 1.0, 2.0))

    @Test
    fun croppedSubjectAndInvalidZoomAreRejected() {
        assertNull(CompositionGeometry.remap(FocusPoint(0.9, 0.5), 1.0, 2.0))
        assertNull(CompositionGeometry.remap(FocusPoint(0.5, 0.5), 0.0, 2.0))
    }
}
