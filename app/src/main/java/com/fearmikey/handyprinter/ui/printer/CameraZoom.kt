package com.fearmikey.handyprinter.ui.printer

/**
 * Pinch-to-zoom state for the camera view: [scale] around the view's center plus a pan offset in
 * pixels (applied as graphicsLayer translation). Pure math, so it is unit-tested without Compose.
 *
 * Every function takes the view size and, optionally, the aspect ratio of the drawn picture
 * ([contentAspect], width / height). The picture is aspect-fit (letterboxed) inside the view, so
 * the pan limits and double-tap targets use the fitted picture rect, not the whole view. A
 * non-positive or non-finite aspect means "fills the view".
 */
data class CameraZoom(val scale: Float = 1f, val offsetX: Float = 0f, val offsetY: Float = 0f) {
    val isZoomed: Boolean get() = scale > 1.01f

    /**
     * Applies one gesture step: zooms by [zoomChange] keeping the content under the fingers'
     * centroid ([centroidX], [centroidY], view coordinates) in place, then pans by
     * [panX]/[panY]. The result is clamped so the picture stays on screen.
     *
     * Non-finite input (Compose reports an unspecified NaN centroid on the finger-up event) is
     * ignored rather than propagated: a NaN translation blanks the whole view.
     */
    fun transform(
        zoomChange: Float,
        panX: Float,
        panY: Float,
        centroidX: Float,
        centroidY: Float,
        width: Float,
        height: Float,
        contentAspect: Float = 0f,
    ): CameraZoom {
        val base = sanitized()
        if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f) return base
        val zc = if (zoomChange.isFinite() && zoomChange > 0f) zoomChange else 1f
        val px = if (panX.isFinite()) panX else 0f
        val py = if (panY.isFinite()) panY else 0f
        // No usable centroid: zoom around the view center (and nothing moves when zc == 1).
        val cxIn = if (centroidX.isFinite()) centroidX else width / 2f
        val cyIn = if (centroidY.isFinite()) centroidY else height / 2f
        val newScale = (base.scale * zc).coerceIn(MIN_SCALE, MAX_SCALE)
        val z = newScale / base.scale
        // Screen point c shows content point q: c = center + offset + scale * (q - center).
        // Keeping c fixed while the scale grows by z gives offset' = (c - center)(1 - z) + z * offset.
        val cx = cxIn - width / 2f
        val cy = cyIn - height / 2f
        return CameraZoom(
            scale = newScale,
            offsetX = cx * (1f - z) + z * base.offsetX + px,
            offsetY = cy * (1f - z) + z * base.offsetY + py,
        ).clamped(width, height, contentAspect)
    }

    /**
     * Double tap: zoom to [DOUBLE_TAP_SCALE] at the tapped point, or back to 1x when zoomed. A tap
     * on the letterbox bars zooms in at the nearest edge of the picture, not into the black.
     */
    fun toggle(tapX: Float, tapY: Float, width: Float, height: Float, contentAspect: Float = 0f): CameraZoom {
        if (isZoomed) return CameraZoom()
        val (cw, ch) = fittedSize(width, height, contentAspect)
        val left = (width - cw) / 2f
        val top = (height - ch) / 2f
        val x = if (tapX.isFinite()) tapX.coerceIn(left, left + cw) else width / 2f
        val y = if (tapY.isFinite()) tapY.coerceIn(top, top + ch) else height / 2f
        return CameraZoom().transform(DOUBLE_TAP_SCALE, 0f, 0f, x, y, width, height, contentAspect)
    }

    /**
     * Keeps the scaled picture on screen: on an axis where it is larger than the view it always
     * covers the view (no black borders while panning); on an axis where it is still smaller (a
     * letterboxed picture at low zoom) it stays centered.
     */
    fun clamped(width: Float, height: Float, contentAspect: Float = 0f): CameraZoom {
        val s = sanitized()
        val (cw, ch) = fittedSize(width, height, contentAspect)
        val maxX = ((s.scale * cw - width) / 2f).coerceAtLeast(0f)
        val maxY = ((s.scale * ch - height) / 2f).coerceAtLeast(0f)
        return s.copy(offsetX = s.offsetX.coerceIn(-maxX, maxX), offsetY = s.offsetY.coerceIn(-maxY, maxY))
    }

    /** Replaces non-finite fields with their neutral values. */
    fun sanitized(): CameraZoom {
        if (scale.isFinite() && offsetX.isFinite() && offsetY.isFinite()) return this
        return CameraZoom(
            scale = if (scale.isFinite()) scale.coerceIn(MIN_SCALE, MAX_SCALE) else MIN_SCALE,
            offsetX = if (offsetX.isFinite()) offsetX else 0f,
            offsetY = if (offsetY.isFinite()) offsetY else 0f,
        )
    }

    companion object {
        const val MIN_SCALE = 1f
        const val MAX_SCALE = 6f
        const val DOUBLE_TAP_SCALE = 2.5f

        /** Size of a picture with [aspect] (w / h) aspect-fit into [width] x [height]. */
        fun fittedSize(width: Float, height: Float, aspect: Float): Pair<Float, Float> {
            if (!aspect.isFinite() || aspect <= 0f || width <= 0f || height <= 0f) return width to height
            return if (width / height > aspect) (height * aspect) to height else width to (width / aspect)
        }
    }
}
