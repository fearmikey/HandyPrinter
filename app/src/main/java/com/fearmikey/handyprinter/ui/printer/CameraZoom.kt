package com.fearmikey.handyprinter.ui.printer

/**
 * Pinch-to-zoom state for the camera view: [scale] around the view's center plus a pan offset in
 * pixels (applied as graphicsLayer translation). Pure math, so it is unit-tested without Compose.
 */
data class CameraZoom(val scale: Float = 1f, val offsetX: Float = 0f, val offsetY: Float = 0f) {
    val isZoomed: Boolean get() = scale > 1.01f

    /**
     * Applies one gesture step: zooms by [zoomChange] keeping the content under the fingers'
     * centroid ([centroidX], [centroidY], view coordinates) in place, then pans by
     * [panX]/[panY]. The result is clamped so the image always covers the view.
     */
    fun transform(
        zoomChange: Float,
        panX: Float,
        panY: Float,
        centroidX: Float,
        centroidY: Float,
        width: Float,
        height: Float,
    ): CameraZoom {
        val newScale = (scale * zoomChange).coerceIn(MIN_SCALE, MAX_SCALE)
        val z = newScale / scale
        // Screen point c shows content point q: c = center + offset + scale * (q - center).
        // Keeping c fixed while the scale grows by z gives offset' = (c - center)(1 - z) + z * offset.
        val cx = centroidX - width / 2f
        val cy = centroidY - height / 2f
        return CameraZoom(
            scale = newScale,
            offsetX = cx * (1f - z) + z * offsetX + panX,
            offsetY = cy * (1f - z) + z * offsetY + panY,
        ).clamped(width, height)
    }

    /** Double tap: zoom to [DOUBLE_TAP_SCALE] at the tapped point, or back to 1x when zoomed. */
    fun toggle(tapX: Float, tapY: Float, width: Float, height: Float): CameraZoom =
        if (isZoomed) CameraZoom()
        else CameraZoom().transform(DOUBLE_TAP_SCALE, 0f, 0f, tapX, tapY, width, height)

    /** Keeps the scaled image covering the view: no black borders while panning. */
    fun clamped(width: Float, height: Float): CameraZoom {
        val maxX = (scale - 1f) * width / 2f
        val maxY = (scale - 1f) * height / 2f
        return copy(offsetX = offsetX.coerceIn(-maxX, maxX), offsetY = offsetY.coerceIn(-maxY, maxY))
    }

    companion object {
        const val MIN_SCALE = 1f
        const val MAX_SCALE = 6f
        const val DOUBLE_TAP_SCALE = 2.5f
    }
}
