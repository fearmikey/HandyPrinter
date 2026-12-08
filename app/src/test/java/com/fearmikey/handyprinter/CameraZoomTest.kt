package com.fearmikey.handyprinter

import com.fearmikey.handyprinter.ui.printer.CameraZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraZoomTest {
    private val w = 1600f
    private val h = 900f
    private val eps = 0.01f

    @Test
    fun pinchAtCenterScalesWithoutPanning() {
        val z = CameraZoom().transform(2f, 0f, 0f, w / 2, h / 2, w, h)
        assertEquals(2f, z.scale, eps)
        assertEquals(0f, z.offsetX, eps)
        assertEquals(0f, z.offsetY, eps)
        assertTrue(z.isZoomed)
    }

    @Test
    fun pinchKeepsTheContentUnderTheFingersInPlace() {
        // Content point under (400, 300) at 1x is (400, 300); after zooming it must still be there.
        val z = CameraZoom().transform(2f, 0f, 0f, 400f, 300f, w, h)
        val screenX = w / 2 + z.offsetX + z.scale * (400f - w / 2)
        val screenY = h / 2 + z.offsetY + z.scale * (300f - h / 2)
        assertEquals(400f, screenX, eps)
        assertEquals(300f, screenY, eps)
    }

    @Test
    fun scaleIsClampedBetweenOneAndMax() {
        assertEquals(1f, CameraZoom().transform(0.2f, 0f, 0f, 0f, 0f, w, h).scale, eps)
        assertEquals(CameraZoom.MAX_SCALE, CameraZoom().transform(50f, 0f, 0f, 0f, 0f, w, h).scale, eps)
    }

    @Test
    fun panIsClampedSoTheImageCoversTheView() {
        val z = CameraZoom(scale = 2f).transform(1f, 5000f, -5000f, w / 2, h / 2, w, h)
        assertEquals(w / 2, z.offsetX, eps) // (2 - 1) * 1600 / 2
        assertEquals(-h / 2, z.offsetY, eps)
    }

    @Test
    fun noPanAtOneX() {
        val z = CameraZoom().transform(1f, 300f, 200f, w / 2, h / 2, w, h)
        assertEquals(0f, z.offsetX, eps)
        assertEquals(0f, z.offsetY, eps)
        assertFalse(z.isZoomed)
    }

    @Test
    fun zoomingOutPullsTheOffsetBackInBounds() {
        val zoomed = CameraZoom(scale = 4f, offsetX = 2000f, offsetY = 1000f).clamped(w, h)
        val out = zoomed.transform(0.25f, 0f, 0f, 100f, 100f, w, h)
        assertEquals(1f, out.scale, eps)
        assertEquals(0f, out.offsetX, eps)
        assertEquals(0f, out.offsetY, eps)
    }

    @Test
    fun doubleTapZoomsInAtThePointThenResets() {
        val inZ = CameraZoom().toggle(1200f, 200f, w, h)
        assertEquals(CameraZoom.DOUBLE_TAP_SCALE, inZ.scale, eps)
        val screenX = w / 2 + inZ.offsetX + inZ.scale * (1200f - w / 2)
        assertEquals(1200f, screenX, eps)
        assertEquals(CameraZoom(), inZ.toggle(0f, 0f, w, h))
    }
}
