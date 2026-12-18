package com.fearmikey.handyprinter.ui.send

import android.app.Application
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.appContainer
import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.files.ProjectInfo
import com.fearmikey.handyprinter.files.ThreeMf
import com.fearmikey.handyprinter.net.RemoteFile
import com.fearmikey.handyprinter.net.uploadCancellable
import com.fearmikey.handyprinter.ui.files.FilesViewModel
import com.fearmikey.handyprinter.ui.files.Transfer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** A file handed to the app by another app, copied into the cache so it outlives the URI grant. */
data class IncomingFile(
    /** Position in the shared batch; stable while the batch is shown. */
    val key: Int,
    val name: String,
    val size: Long,
    val local: File? = null,
    val project: ProjectInfo? = null,
    val loading: Boolean = true,
    /** The file can't be sent (unreadable, wrong type). */
    val error: String? = null,
    /** The last upload attempt failed; the file can be sent again. */
    val sendError: String? = null,
) {
    val isGcode get() = name.endsWith(".gcode", true)
    /** A .3mf without plate G-code: the printer can't run it. */
    val needsSlicing get() = project?.sliced == false
    /** Copied and checked: can be uploaded. */
    val isReady get() = local != null && error == null && !loading
}

data class Uploaded(
    val printerId: String,
    val dir: String,
    val file: RemoteFile,
    val project: ProjectInfo?,
    val print: Boolean,
)

/**
 * "Open with" / "Share to" Handy Printer: receives sliced .3mf / .gcode files (one, or several via
 * ACTION_SEND_MULTIPLE) from a browser or file manager and uploads them to a printer the user
 * picks, over the LAN like the Files tab does. "Upload & print" needs exactly one sendable file.
 */
class SendFileViewModel(app: Application) : AndroidViewModel(app) {
    private val container = app.appContainer

    private fun str(@StringRes id: Int, vararg args: Any): String = getApplication<Application>().getString(id, *args)

    val printers: StateFlow<List<PrinterConfig>> = container.store.printers
    val selectedId: StateFlow<String?> = container.store.selectedId

    private val _files = MutableStateFlow<List<IncomingFile>>(emptyList())
    /** The shared batch; empty when nothing is being sent (the send screen is hidden). */
    val files: StateFlow<List<IncomingFile>> = _files.asStateFlow()

    /** More files were shared than [MAX_FILES]; the rest were dropped. */
    private val _truncated = MutableStateFlow(false)
    val truncated: StateFlow<Boolean> = _truncated.asStateFlow()

    private val _transfer = MutableStateFlow<Transfer?>(null)
    val transfer: StateFlow<Transfer?> = _transfer.asStateFlow()

    private val _uploaded = MutableSharedFlow<Uploaded>(extraBufferCapacity = 1)
    val uploaded: SharedFlow<Uploaded> = _uploaded

    private var job: Job? = null

    // Per instance: a share can open a second MainActivity in the sender's task, with its own ViewModel.
    private val incomingRoot = File(app.cacheDir, INCOMING_DIR)
    private val incomingDir = File(incomingRoot, UUID.randomUUID().toString())

    /** Handles an ACTION_VIEW / ACTION_SEND / ACTION_SEND_MULTIPLE intent. Returns false if it carries no file for us. */
    fun handle(intent: Intent?): Boolean {
        val all = incomingUris(intent)
        if (all.isEmpty()) return false
        val uris = all.take(MAX_FILES)
        job?.cancel()
        _transfer.value = null
        _truncated.value = all.size > uris.size
        clearFiles()
        _files.value = uris.mapIndexed { i, uri ->
            if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
                // file:// and others could point into the app's own private storage; only accept
                // content shared through a provider with a permission grant.
                IncomingFile(i, uri.lastPathSegment ?: "file", 0, loading = false, error = str(R.string.send_error_unsupported_uri))
            } else {
                IncomingFile(i, "…", 0)
            }
        }
        val type = intent?.type
        job = viewModelScope.launch {
            withContext(Dispatchers.IO) {
                // Leftovers from instances killed before cleanup.
                val stale = System.currentTimeMillis() - STALE_MS
                incomingRoot.listFiles()?.filter { it != incomingDir && it.lastModified() < stale }?.forEach { it.deleteRecursively() }
            }
            uris.forEachIndexed { i, uri -> if (uri.scheme == ContentResolver.SCHEME_CONTENT) load(i, uri, type) }
        }
        return true
    }

    private fun updateFile(key: Int, transform: (IncomingFile) -> IncomingFile) =
        _files.update { list -> list.map { if (it.key == key) transform(it) else it } }

    private suspend fun load(key: Int, uri: Uri, intentType: String?) {
        val app = getApplication<Application>()
        val resolver = app.contentResolver
        try {
            val (rawName, size) = withContext(Dispatchers.IO) {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) to (if (c.isNull(1)) 0L else c.getLong(1)) else null
                } ?: (null to 0L)
            }
            val mime = withContext(Dispatchers.IO) { runCatching { resolver.getType(uri) }.getOrNull() } ?: intentType
            val name = printableName(rawName ?: uri.lastPathSegment, mime)
            if (name == null) {
                updateFile(key) { IncomingFile(key, rawName ?: "file", size, loading = false, error = str(R.string.send_error_not_printable)) }
                return
            }
            updateFile(key) { IncomingFile(key, name, size) }
            val local = withContext(Dispatchers.IO) {
                // One sub-folder per file so two shared files with the same name don't collide.
                val dir = File(incomingDir, key.toString()).apply { deleteRecursively(); mkdirs() }
                File(dir, name).also { f ->
                    resolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
                        ?: error(str(R.string.send_error_cant_read_shared))
                }
            }
            val project = if (name.endsWith(".3mf", true)) withContext(Dispatchers.IO) { ThreeMf.read(local) } else null
            updateFile(key) { IncomingFile(key, name, local.length(), local, project, loading = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            updateFile(key) {
                it.copy(local = null, loading = false, error = str(R.string.send_error_read_failed, e.message ?: e.javaClass.simpleName))
            }
        }
    }

    /** Removes one file from the batch (multi-file shares); hides the screen when none are left. */
    fun remove(key: Int) {
        if (_transfer.value != null) return
        val file = _files.value.firstOrNull { it.key == key } ?: return
        file.local?.parentFile?.deleteRecursively()
        _files.update { list -> list.filterNot { it.key == key } }
        if (_files.value.isEmpty()) dismiss()
    }

    /**
     * Uploads every ready file to [dir] on [printerId], one after another. Uploaded files leave the
     * batch; failed ones stay with [IncomingFile.sendError]. When all succeed, emits [uploaded]
     * (the last file; [print] only with a single file) and clears the batch.
     */
    fun send(printerId: String, dir: String, print: Boolean) {
        if (_transfer.value != null) return
        val targets = _files.value.filter { it.isReady }
        if (targets.isEmpty() || (print && targets.size != 1)) return
        val cfg = container.store.get(printerId) ?: return
        job = viewModelScope.launch {
            val conn = container.connections.acquire(cfg.id) ?: return@launch
            var last: Uploaded? = null
            var failed = false
            try {
                targets.forEachIndexed { i, inc ->
                    val local = inc.local ?: return@forEachIndexed
                    val path = "${dir.trimEnd('/')}/${inc.name}"
                    val total = local.length()
                    val label = if (targets.size == 1) str(R.string.send_uploading_to, inc.name, cfg.name)
                    else str(R.string.send_uploading_batch, inc.name, cfg.name, i + 1, targets.size)
                    try {
                        updateFile(inc.key) { it.copy(sendError = null) }
                        _transfer.value = Transfer(label, 0, total)
                        withContext(Dispatchers.IO) {
                            conn.openStorage().use { storage ->
                                // Cancel (dismiss) aborts the data connection and deletes the partial file.
                                local.inputStream().use { input -> storage.uploadCancellable(path, input) { _transfer.value = Transfer(label, it, total) } }
                            }
                        }
                        last = Uploaded(cfg.id, dir, RemoteFile(inc.name, path, false, total, ""), inc.project, print)
                        local.parentFile?.deleteRecursively()
                        _files.update { list -> list.filterNot { it.key == inc.key } }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed = true
                        updateFile(inc.key) { it.copy(sendError = friendly(e, cfg.host)) }
                    }
                }
                val done = last
                if (!failed && done != null) {
                    _uploaded.emit(done)
                    clearFiles()
                    _files.value = emptyList()
                }
            } finally {
                _transfer.value = null
                container.connections.release(cfg.id)
            }
        }
    }

    fun dismiss() {
        job?.cancel()
        _transfer.value = null
        _files.value = emptyList()
        _truncated.value = false
        clearFiles()
    }

    override fun onCleared() {
        clearFiles()
    }

    private fun clearFiles() {
        incomingDir.deleteRecursively()
    }

    private fun friendly(e: Exception, host: String): String =
        FilesViewModel.storageError(e, host).describe(getApplication())

    companion object {
        private const val INCOMING_DIR = "incoming"
        private const val STALE_MS = 6 * 60 * 60 * 1000L
        /** Most files taken from one share; the rest are dropped with a notice. */
        const val MAX_FILES = 20

        /** Target folders offered for shared files (timelapse is for videos). */
        val TARGET_DIRS: List<Pair<String, Int>> = listOf(
            "/" to R.string.files_dir_storage,
            "/model" to R.string.files_dir_models,
            "/cache" to R.string.files_dir_cache,
        )

        private val THREEMF_MIMES = setOf("application/vnd.ms-package.3dmanufacturing-3dmodel+xml", "model/3mf")
        private val GCODE_MIMES = setOf("text/x.gcode", "text/x-gcode")

        fun incomingUris(intent: Intent?): List<Uri> = when (intent?.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") (intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri),
            )
            Intent.ACTION_SEND_MULTIPLE ->
                if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> emptyList()
        }.distinct()

        /**
         * A safe file name for the printer, or null if this isn't a .3mf / .gcode. Names without an
         * extension get one from a specific MIME type; generic types (octet-stream) need the extension.
         */
        internal fun printableName(raw: String?, mime: String?): String? {
            val base = raw?.substringAfterLast('/')
                ?.replace(Regex("[\\\\:*?\"<>|\\u0000-\\u001f]"), "_")
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it != "." && it != ".." }
                ?: "model"
            return when {
                base.endsWith(".3mf", true) || base.endsWith(".gcode", true) -> base
                mime in THREEMF_MIMES -> "$base.3mf"
                mime in GCODE_MIMES -> "$base.gcode"
                else -> null
            }
        }
    }
}
