package com.fearmikey.handyprinter.net

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean

/** The printer's file storage: [FtpsClient] on real printers, in-memory on the debug simulator. */
interface PrinterStorage : Closeable {
    fun list(dir: String): List<RemoteFile>
    fun download(path: String, out: OutputStream, onProgress: (Long) -> Unit = {})
    fun upload(path: String, input: InputStream, onProgress: (Long) -> Unit = {})
    fun delete(path: String)

    /**
     * Called from another thread to stop a running [download]/[upload]: it then throws a
     * CancellationException (an aborted upload is deleted on the printer when possible).
     */
    fun abort()
}

/**
 * [PrinterStorage.upload] that stops when the calling coroutine is cancelled: the data connection
 * is closed at once (even while blocked on the network) and the partial file is deleted.
 */
suspend fun PrinterStorage.uploadCancellable(path: String, input: InputStream, onProgress: (Long) -> Unit = {}) =
    cancellable { check -> upload(path, input) { check(); onProgress(it) } }

/** [PrinterStorage.download] that stops when the calling coroutine is cancelled. */
suspend fun PrinterStorage.downloadCancellable(path: String, out: OutputStream, onProgress: (Long) -> Unit = {}) =
    cancellable { check -> download(path, out) { check(); onProgress(it) } }

private suspend fun <T> PrinterStorage.cancellable(block: (check: () -> Unit) -> T): T = coroutineScope {
    val finished = AtomicBoolean(false)
    // Blocking socket I/O doesn't see coroutine cancellation: abort() closes the data socket.
    val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            if (!finished.get()) abort()
        }
    }
    try {
        withContext(Dispatchers.IO) {
            val ctx = coroutineContext
            block { ctx.ensureActive() }
        }
    } finally {
        finished.set(true)
        watcher.cancel()
    }
}
