package com.fearmikey.handyprinter.ui.printer

import android.net.Uri
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import com.fearmikey.handyprinter.data.CameraKind
import com.fearmikey.handyprinter.net.JpegCameraStream
import com.fearmikey.handyprinter.net.RtspTlsProxy
import com.fearmikey.handyprinter.printer.PrinterConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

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
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        when {
            kind == CameraKind.NONE -> CameraMessage("Camera disabled for this printer")
            !connected -> CameraMessage("Waiting for printer connection…")
            !playing -> CameraMessage("Live view paused")
            kind == CameraKind.RTSPS -> RtspCamera(connection)
            else -> JpegCamera(connection)
        }
        if (kind != CameraKind.NONE && connected) {
            Box(Modifier.fillMaxSize().padding(8.dp)) {
                FilledTonalIconButton(
                    onClick = { playing = !playing },
                    modifier = Modifier.align(Alignment.BottomStart).size(40.dp),
                ) {
                    Icon(if (playing) Icons.Default.Stop else Icons.Default.PlayArrow, "Toggle live view")
                }
                if (onFullscreen != null) {
                    FilledTonalIconButton(
                        onClick = onFullscreen,
                        modifier = Modifier.align(Alignment.BottomEnd).size(40.dp),
                    ) { Icon(Icons.Default.Fullscreen, "Full screen") }
                }
            }
        }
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
private fun JpegCamera(connection: PrinterConnection) {
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(connection) {
        while (true) {
            try {
                JpegCameraStream.run(connection.config.host, connection.config.accessCode, connection.newTls()) {
                    frame = it.asImageBitmap()
                    error = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Camera unavailable"
            }
            delay(3000)
        }
    }
    val f = frame
    if (f != null) {
        Image(f, "Printer camera", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    } else {
        CameraMessage(error ?: "Connecting to camera…", loading = error == null)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun RtspCamera(connection: PrinterConnection) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }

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

            override fun onPlayerError(e: PlaybackException) {
                error = "Camera stream error: ${e.errorCodeName}. Is LAN live view enabled on the printer?"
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

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { SurfaceView(it) },
            update = { player.setVideoSurfaceView(it) },
            modifier = Modifier.fillMaxSize(),
        )
        if (!ready) CameraMessage(error ?: "Connecting to camera…", loading = error == null)
    }
}
