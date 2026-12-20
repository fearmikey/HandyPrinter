package com.fearmikey.handyprinter.ui.common

import android.graphics.Bitmap
import androidx.compose.animation.core.animate
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.util.lerp
import com.fearmikey.handyprinter.R
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/**
 * Plate preview on a filament-tinted background (see [PreviewBackground]). Tapping it opens
 * [PlatePreviewViewer], a full-screen pinch-zoom / pan view of the same image.
 * Small thumbnails (job card, history) pass [zoomBadge] = false: the badge would cover them.
 */
@Composable
fun PlatePreview(
    bitmap: Bitmap,
    height: Dp,
    shape: Shape,
    fallback: Color,
    modifier: Modifier = Modifier,
    contentDescription: String = stringResource(R.string.print_sheet_plate_preview),
    zoomBadge: Boolean = true,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val zoomLabel = stringResource(R.string.preview_zoom)
    Box(
        modifier
            .height(height)
            .clip(shape)
            .background(rememberPreviewBackground(bitmap, fallback))
            .clickable(onClickLabel = zoomLabel, role = Role.Image) { open = true },
    ) {
        Image(image, contentDescription, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        if (zoomBadge) Surface(
            Modifier.align(Alignment.BottomEnd).padding(8.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
        ) {
            Icon(Icons.Default.ZoomIn, null, Modifier.padding(6.dp).size(18.dp))
        }
    }
    if (open) PlatePreviewViewer(bitmap, fallback) { open = false }
}

private const val MAX_ZOOM = 5f
private const val DOUBLE_TAP_ZOOM = 2.5f

/** Full-screen viewer: pinch to zoom (1–5×), drag to pan, double-tap to zoom in or reset. */
@Composable
fun PlatePreviewViewer(bitmap: Bitmap, fallback: Color, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val image = remember(bitmap) { bitmap.asImageBitmap() }
        val scope = rememberCoroutineScope()
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        BoxWithConstraints(Modifier.fillMaxSize().background(rememberPreviewBackground(bitmap, fallback))) {
            val density = LocalDensity.current
            val box = with(density) { Size(maxWidth.toPx(), maxHeight.toPx()) }
            val fitted = PreviewZoom.fittedSize(box, Size(bitmap.width.toFloat(), bitmap.height.toFloat()))
            val center = Offset(box.width / 2f, box.height / 2f)
            Image(
                image,
                stringResource(R.string.print_sheet_plate_preview),
                Modifier
                    .fillMaxSize()
                    .pointerInput(box) {
                        detectTapGestures(onDoubleTap = { tap ->
                            val fromScale = scale
                            val fromOffset = offset
                            val toScale = if (fromScale > 1.05f) 1f else DOUBLE_TAP_ZOOM
                            val toOffset = if (toScale == 1f) Offset.Zero else PreviewZoom.clamp(
                                PreviewZoom.zoomAbout(Offset.Zero, 1f, toScale, tap - center),
                                toScale, fitted, box,
                            )
                            scope.launch {
                                animate(0f, 1f) { t, _ ->
                                    scale = lerp(fromScale, toScale, t)
                                    offset = lerp(fromOffset, toOffset, t)
                                }
                            }
                        })
                    }
                    .pointerInput(box) {
                        detectTransformGestures { centroid, pan, zoom, _ ->
                            val old = scale
                            val new = (old * zoom).coerceIn(1f, MAX_ZOOM)
                            val moved = PreviewZoom.zoomAbout(offset, old, new, centroid - center) + pan
                            scale = new
                            offset = PreviewZoom.clamp(moved, new, fitted, box)
                        }
                    }
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
                contentScale = ContentScale.Fit,
            )
            FilledTonalIconButton(onClick = onDismiss, Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(8.dp)) {
                Icon(Icons.Default.Close, stringResource(R.string.action_close))
            }
            Surface(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
            ) {
                Text(
                    stringResource(R.string.preview_zoom_hint),
                    Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Zoom/pan geometry for [PlatePreviewViewer]; offsets are translations from the centered position. */
internal object PreviewZoom {
    /** Size of [content] scaled to fit inside [box] (ContentScale.Fit). */
    fun fittedSize(box: Size, content: Size): Size {
        if (content.width <= 0f || content.height <= 0f) return box
        val s = min(box.width / content.width, box.height / content.height)
        return Size(content.width * s, content.height * s)
    }

    /** New offset after changing scale [from] -> [to] so the point at [focus] (relative to center) stays put. */
    fun zoomAbout(offset: Offset, from: Float, to: Float, focus: Offset): Offset =
        (offset - focus) * (to / from) + focus

    /** Keeps the zoomed image covering the screen: no panning past its edges, centered when smaller. */
    fun clamp(offset: Offset, scale: Float, fitted: Size, box: Size): Offset {
        val maxX = max(0f, (fitted.width * scale - box.width) / 2f)
        val maxY = max(0f, (fitted.height * scale - box.height) / 2f)
        return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
    }
}
