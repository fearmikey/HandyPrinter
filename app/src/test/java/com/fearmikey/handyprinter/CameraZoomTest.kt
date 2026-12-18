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
    fun unspecifiedCentroidOnFingerUpKeepsAFiniteState() {
        // Compose reports Offset.Unspecified (NaN, NaN) as the centroid once no pointer is pressed.
        val zoomed = CameraZoom(scale = 2.5f, offsetX = 120f, offsetY = -40f)
        val next = zoomed.transform(1f, 0f, 0f, Float.NaN, Float.NaN, w, h)
        assertTrue(next.offsetX.isFinite() && next.offsetY.isFinite() && next.scale.isFinite())
        assertEquals(zoomed, next)
    }

    @Test
    fun nonFiniteZoomAndPanAreIgnored() {
        val zoomed = CameraZoom(scale = 2f, offsetX = 10f, offsetY = 10f)
        val next = zoomed.transform(Float.NaN, Float.POSITIVE_INFINITY, Float.NaN, w / 2, h / 2, w, h)
        assertEquals(zoomed, next)
    }

    @Test
    fun aBrokenStateIsRepairedInsteadOfPropagated() {
        val broken = CameraZoom(scale = Float.NaN, offsetX = Float.NaN, offsetY = 3f)
        val next = broken.transform(1f, 5f, 5f, w / 2, h / 2, w, h)
        assertTrue(next.scale.isFinite() && next.offsetX.isFinite() && next.offsetY.isFinite())
    }

    @Test
    fun letterboxedPictureStaysCenteredWhileSmallerThanTheView() {
        // Portrait full screen: a 16:9 picture fills the width (1080) and is 607.5 px tall in a 2200 px view.
        val fw = 1080f; val fh = 2200f; val aspect = 16f / 9f
        val z = CameraZoom(scale = 2f).transform(1f, 3000f, 3000f, fw / 2, fh / 2, fw, fh, aspect)
        assertEquals(fw / 2, z.offsetX, eps) // (2 * 1080 - 1080) / 2: can pan to the picture's edge
        assertEquals(0f, z.offsetY, eps) // 2 * 607.5 < 2200: still letterboxed, stays centered
    }

    @Test
    fun panStopsAtThePictureEdgeNotTheViewEdge() {
        val fw = 1080f; val fh = 2200f; val aspect = 16f / 9f
        val z = CameraZoom(scale = 6f).transform(1f, 0f, -99999f, fw / 2, fh / 2, fw, fh, aspect)
        assertEquals(-(6f * 607.5f - fh) / 2f, z.offsetY, 0.5f)
    }

    @Test
    fun doubleTapOnTheBlackBarZoomsAtThePictureEdge() {
        val fw = 1080f; val fh = 2200f; val aspect = 16f / 9f
        val top = (fh - CameraZoom.fittedSize(fw, fh, aspect).second) / 2f
        val onBar = CameraZoom().toggle(540f, 50f, fw, fh, aspect)
        val onEdge = CameraZoom().toggle(540f, top, fw, fh, aspect)
        assertEquals(onEdge, onBar)
        assertTrue(onBar.isZoomed)
    }

    @Test
    fun fittedSizeHandlesBothOrientations() {
        val (pw, ph) = CameraZoom.fittedSize(1080f, 2200f, 16f / 9f)
        assertEquals(1080f, pw, eps); assertEquals(607.5f, ph, eps)
        val (lw, lh) = CameraZoom.fittedSize(3000f, 900f, 16f / 9f)
        assertEquals(1600f, lw, eps); assertEquals(900f, lh, eps)
        assertEquals(500f to 400f, CameraZoom.fittedSize(500f, 400f, 0f))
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
