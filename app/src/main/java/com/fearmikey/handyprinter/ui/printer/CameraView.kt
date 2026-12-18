package com.fearmikey.handyprinter.ui.printer

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.data.CameraKind
import com.fearmikey.handyprinter.net.JpegCameraStream
import com.fearmikey.handyprinter.net.RtspTlsProxy
import com.fearmikey.handyprinter.printer.PrinterConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Gives the snapshot button the current full camera frame; each stream implementation sets [grab]. */
internal class FrameGrabber {
    var grab: (() -> Bitmap?)? = null
}

/** Live view of the printer camera; chooses RTSP-over-TLS or the JPEG stream by model. */
@Composable
fun CameraView(
    connection: PrinterConnection,
    connected: Boolean,
    modifier: Modifier = Modifier,
    onFullscreen: (() -> Unit)? = null,
) {
    val kind = connection.config.cameraKind
    var playing by remember(connection) { mutableStateOf(true) }
    // Zoom resets whenever the stream restarts (other printer, paused, reconnected).
    var zoom by remember(connection, playing, connected) { mutableStateOf(CameraZoom()) }
    val streaming = kind != CameraKind.NONE && connected && playing
    val grabber = remember(connection) { FrameGrabber() }
    // Own snackbar host: in full screen the camera sits in a dialog, above the screen's snackbar.
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    fun takeSnapshot() {
        if (!snapshotSupported()) return
        val frame = grabber.grab?.invoke()
        scope.launch {
            if (frame == null) {
                snackbar.showSnackbar(resources.getString(R.string.camera_snapshot_no_frame))
                return@launch
            }
            val name = snapshotFileName(connection.config.name, System.currentTimeMillis())
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveSnapshot(context, frame, name) else null
            if (uri == null) {
                snackbar.showSnackbar(resources.getString(R.string.camera_snapshot_failed))
                return@launch
            }
            val result = snackbar.showSnackbar(
                resources.getString(R.string.camera_snapshot_saved),
                actionLabel = resources.getString(R.string.camera_snapshot_open),
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/jpeg")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try {
                    context.startActivity(view)
                } catch (_: ActivityNotFoundException) {
                    // No gallery / viewer installed: the picture is still saved.
                }
            }
        }
    }
    Box(modifier.background(Color.Black).clipToBounds(), contentAlignment = Alignment.Center) {
        when {
            kind == CameraKind.NONE -> CameraMessage(stringResource(R.string.camera_disabled))
            !connected -> CameraMessage(stringResource(R.string.camera_waiting))
            !playing -> CameraMessage(stringResource(R.string.camera_paused))
            else -> ZoomableStream(zoom, onZoom = { zoom = it }) { onAspect ->
                if (kind == CameraKind.RTSPS) RtspCamera(connection, onAspect, grabber) else JpegCamera(connection, onAspect, grabber)
            }
        }
        if (kind != CameraKind.NONE && connected) {
            Box(Modifier.fillMaxSize().padding(8.dp)) {
                if (streaming && zoom.isZoomed) {
                    FilledTonalButton(
                        onClick = { zoom = CameraZoom() },
                        modifier = Modifier.align(Alignment.TopStart),
                    ) {
                        Icon(Icons.Default.ZoomOutMap, stringResource(R.string.camera_zoom_reset), Modifier.size(18.dp))
                        Text(
                            stringResource(R.string.camera_zoom_level, "%.1f".format(zoom.scale)),
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
                FilledTonalIconButton(
                    onClick = { playing = !playing },
                    modifier = Modifier.align(Alignment.BottomStart).size(40.dp),
                ) {
                    Icon(if (playing) Icons.Default.Stop else Icons.Default.PlayArrow, stringResource(R.string.camera_toggle_live))
                }
                Row(Modifier.align(Alignment.BottomEnd), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (streaming && snapshotSupported()) {
                        FilledTonalIconButton(onClick = ::takeSnapshot, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Default.PhotoCamera, stringResource(R.string.camera_snapshot))
                        }
                    }
                    if (onFullscreen != null) {
                        FilledTonalIconButton(
                            onClick = onFullscreen,
                            modifier = Modifier.size(40.dp),
                        ) { Icon(Icons.Default.Fullscreen, stringResource(R.string.camera_fullscreen)) }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp))
    }
}

/**
 * Pinch to zoom (1x to 6x), drag to pan while zoomed, double tap to zoom in at that spot or back
 * out. One-finger drags at 1x are left alone so the surrounding screen keeps its gestures.
 */
@Composable
private fun ZoomableStream(
    zoom: CameraZoom,
    onZoom: (CameraZoom) -> Unit,
    content: @Composable (onAspect: (Float) -> Unit) -> Unit,
) {
    val current by rememberUpdatedState(zoom)
    val update by rememberUpdatedState(onZoom)
    // Aspect ratio of the drawn picture (it is letterboxed into the view); the streams report it.
    var aspect by remember { mutableFloatStateOf(16f / 9f) }
    val currentAspect by rememberUpdatedState(aspect)
    val hint = stringResource(R.string.camera_zoom_hint)
    Box(
        Modifier
            .fillMaxSize()
            .semantics { contentDescription = hint }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        // The finger-up event has no pressed pointer, so its centroid is unspecified
                        // (NaN): skip it instead of feeding NaN into the transform.
                        val centroid = event.calculateCentroid(useCurrent = true)
                        if (fingers >= 1 && centroid.isSpecified && (fingers >= 2 || current.isZoomed)) {
                            val pan = event.calculatePan()
                            val next = current.transform(
                                zoomChange = if (fingers >= 2) event.calculateZoom() else 1f,
                                panX = pan.x,
                                panY = pan.y,
                                centroidX = centroid.x,
                                centroidY = centroid.y,
                                width = size.width.toFloat(),
                                height = size.height.toFloat(),
                                contentAspect = currentAspect,
                            )
                            if (next != current) update(next)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { p ->
                    update(current.toggle(p.x, p.y, size.width.toFloat(), size.height.toFloat(), currentAspect))
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val z = zoom.sanitized()
                scaleX = z.scale
                scaleY = z.scale
                translationX = z.offsetX
                translationY = z.offsetY
            },
            contentAlignment = Alignment.Center,
        ) { content { a -> if (a.isFinite() && a > 0f) aspect = a } }
    }
}

@Composable
private fun CameraMessage(text: String, loading: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (loading) CircularProgressIndicator(color = Color.White)
        else Icon(Icons.Default.VideocamOff, null, tint = Color.White.copy(alpha = 0.7f))
        Text(
            text,
            color = Color.White.copy(alpha = 0.8f),
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(8.dp),
        )
    }
}

@Composable
private fun JpegCamera(connection: PrinterConnection, onAspect: (Float) -> Unit, grabber: FrameGrabber) {
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    // The decoded frame as received (full resolution, zoom not applied), for snapshots.
    var lastBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var lastFrameAt by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val unavailable = stringResource(R.string.camera_unavailable)
    val aspect by rememberUpdatedState(onAspect)
    DisposableEffect(grabber) {
        grabber.grab = { lastBitmap }
        onDispose { grabber.grab = null }
    }
    fun show(bitmap: Bitmap) {
        frame = bitmap.asImageBitmap()
        lastBitmap = bitmap
        if (bitmap.height > 0) aspect(bitmap.width.toFloat() / bitmap.height)
        lastFrameAt = System.currentTimeMillis()
        error = null
    }
    LaunchedEffect(connection) {
        connection.simulator?.let { sim ->
            while (true) {
                // The debug simulator can fake a camera outage by throwing here.
                runCatching { sim.cameraFrame() }
                    .onSuccess { show(it) }
                    .onFailure { error = it.message ?: unavailable }
                delay(250)
            }
        }
        while (true) {
            try {
                JpegCameraStream.run(connection.config.host, connection.config.accessCode, connection.newTls()) { show(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: unavailable
            }
            delay(3000)
        }
    }
    // Ticks once a second so the "no new frames" marker appears even when nothing else changes.
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val f = frame
    if (f != null) {
        val staleSeconds = cameraStaleSeconds(lastFrameAt, now)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Image(
                f, stringResource(R.string.camera_printer),
                Modifier.fillMaxSize().alpha(if (staleSeconds != null) 0.45f else 1f),
                contentScale = ContentScale.Fit,
            )
            if (staleSeconds != null) StaleMarker(staleSeconds)
        }
    } else {
        CameraMessage(error ?: stringResource(R.string.camera_connecting), loading = error == null)
    }
}

/** Seconds since the last frame once the stream has stalled for [STALE_AFTER_MS], else null. */
internal fun cameraStaleSeconds(lastFrameAt: Long, now: Long): Long? =
    if (lastFrameAt > 0 && now - lastFrameAt >= STALE_AFTER_MS) (now - lastFrameAt) / 1000 else null

private const val STALE_AFTER_MS = 3_000L

/** Shown over a frozen last frame, so a stalled stream doesn't pass for a live picture. */
@Composable
private fun StaleMarker(seconds: Long) {
    Row(
        Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            pluralStringResource(R.plurals.camera_stale, seconds.toInt(), seconds.toInt()),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun RtspCamera(connection: PrinterConnection, onAspect: (Float) -> Unit, grabber: FrameGrabber) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val aspect by rememberUpdatedState(onAspect)

    val player = remember(connection, attempt) {
        ExoPlayer.Builder(context)
            .setLoadControl(
                DefaultLoadControl.Builder().setBufferDurationsMs(500, 2000, 250, 250).build()
            )
            .build()
    }

    DisposableEffect(player) {
        val proxy = RtspTlsProxy(connection.config.host, connection.newTls())
        proxy.start(scope)
        val code = Uri.encode(connection.config.accessCode)
        val uri = "rtsp://bblp:$code@127.0.0.1:${proxy.localPort}/streaming/live/1"
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                ready = state == Player.STATE_READY
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    aspect(videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height)
                }
            }

            override fun onPlayerError(e: PlaybackException) {
                error = resources.getString(R.string.camera_stream_error, e.errorCodeName)
            }
        }
        player.addListener(listener)
        player.setMediaSource(
            RtspMediaSource.Factory()
                .setForceUseRtpTcp(true)
                .setTimeoutMs(10_000)
                .createMediaSource(MediaItem.fromUri(uri))
        )
        player.volume = 0f
        player.prepare()
        player.playWhenReady = true
        onDispose {
            player.removeListener(listener)
            player.release()
            proxy.close()
        }
    }

    LaunchedEffect(error) {
        if (error != null) {
            delay(5000)
            error = null
            attempt++
        }
    }

    var textureView by remember { mutableStateOf<TextureView?>(null) }
    DisposableEffect(grabber, player) {
        // Read the video at its own size, so the snapshot is the full frame whatever the view size or zoom.
        grabber.grab = grab@{
            val view = textureView ?: return@grab null
            if (!ready) return@grab null
            val size = player.videoSize
            if (size.width > 0 && size.height > 0) view.getBitmap(size.width, size.height) else view.bitmap
        }
        onDispose { grabber.grab = null }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // TextureView (not SurfaceView) so the zoom's graphicsLayer scale applies to the video.
        AndroidView(
            factory = { TextureView(it).also { v -> textureView = v } },
            update = { player.setVideoTextureView(it) },
            modifier = Modifier.fillMaxSize(),
        )
        if (!ready) CameraMessage(error ?: stringResource(R.string.camera_connecting), loading = error == null)
    }
}
