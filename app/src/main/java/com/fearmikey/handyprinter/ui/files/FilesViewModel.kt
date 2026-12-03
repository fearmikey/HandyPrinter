package com.fearmikey.handyprinter.ui.files

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.appContainer
import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.files.ProjectInfo
import com.fearmikey.handyprinter.files.ThreeMf
import com.fearmikey.handyprinter.net.PrinterStorage
import com.fearmikey.handyprinter.net.RemoteFile
import com.fearmikey.handyprinter.printer.PrinterCommands
import com.fearmikey.handyprinter.printer.PrinterState
import com.fearmikey.handyprinter.printer.Tray
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class Transfer(val label: String, val bytes: Long, val total: Long)

data class PrintRequest(
    val file: RemoteFile,
    val project: ProjectInfo?,
    val loading: Boolean,
    val error: String? = null,
)

/** The printer's storage over implicit FTPS: browse, upload, download, delete, print. */
@OptIn(ExperimentalCoroutinesApi::class)
class FilesViewModel(app: Application) : AndroidViewModel(app) {
    private val container = app.appContainer
    private val store = container.store
    private val ftpLock = Mutex()

    private fun str(@StringRes id: Int, vararg args: Any): String = getApplication<Application>().getString(id, *args)

    val printer: StateFlow<PrinterConfig?> = combine(store.printers, store.selectedId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val printerState: StateFlow<PrinterState> = printer
        .flatMapLatest { p -> p?.let { container.connections.get(it.id)?.state } ?: flowOf(PrinterState()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, PrinterState())

    private val _dir = MutableStateFlow("/")
    val dir: StateFlow<String> = _dir.asStateFlow()

    private val _files = MutableStateFlow<List<RemoteFile>>(emptyList())
    val files: StateFlow<List<RemoteFile>> = _files.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _transfer = MutableStateFlow<Transfer?>(null)
    val transfer: StateFlow<Transfer?> = _transfer.asStateFlow()

    private val _printRequest = MutableStateFlow<PrintRequest?>(null)
    val printRequest: StateFlow<PrintRequest?> = _printRequest.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    private var listJob: Job? = null
    private var lastPrinterId: String? = null

    init {
        viewModelScope.launch {
            printer.collect { p ->
                if (p?.id != lastPrinterId) {
                    lastPrinterId = p?.id
                    _files.value = emptyList()
                    _dir.value = "/"
                    if (p != null) refresh()
                }
            }
        }
    }

    private suspend fun <T> withFtp(block: (PrinterStorage) -> T): T = ftpLock.withLock {
        withContext(Dispatchers.IO) {
            val p = printer.value ?: error(str(R.string.files_error_no_printer))
            val conn = container.connections.get(p.id) ?: error(str(R.string.files_error_no_printer))
            conn.openStorage().use(block)
        }
    }

    /**
     * Shows a file that was just uploaded from outside the Files tab (share / "Open with"):
     * switches to [printerId] and [dir], and opens the print dialog with the already parsed
     * [project] when [print] is set. Safe whichever order the printer-change collector runs in.
     */
    fun reveal(printerId: String, dir: String, file: RemoteFile, project: ProjectInfo?, print: Boolean) {
        viewModelScope.launch {
            store.select(printerId)
            printer.first { it?.id == printerId }
            lastPrinterId = printerId
            _dir.value = dir.ifEmpty { "/" }
            refresh()
            if (print) {
                holdConnection(printerId)
                _printRequest.value = PrintRequest(file, project, loading = false)
            }
        }
    }

    // Keeps the target printer's session (and so its AMS state) alive while the print dialog is open.
    private var heldId: String? = null

    private fun holdConnection(id: String?) {
        if (heldId == id) return
        heldId?.let { container.connections.release(it) }
        heldId = id?.takeIf { container.connections.acquire(it) != null }
    }

    override fun onCleared() {
        holdConnection(null)
    }

    fun open(path: String) {
        _dir.value = path.ifEmpty { "/" }
        refresh()
    }

    fun up() {
        val d = _dir.value.trimEnd('/')
        if (d.isEmpty()) return
        open(d.substringBeforeLast('/', "").ifEmpty { "/" })
    }

    fun refresh() {
        listJob?.cancel()
        listJob = viewModelScope.launch {
            _loading.value = true
            _error.value = null
            try {
                _files.value = withFtp { it.list(_dir.value) }
            } catch (e: CancellationException) {
                // Superseded by a newer listing: leave error/loading to that one.
                throw e
            } catch (e: Exception) {
                _error.value = friendly(e)
            }
            _loading.value = false
        }
    }

    fun delete(file: RemoteFile) = viewModelScope.launch {
        try {
            withFtp { it.delete(file.path) }
            _messages.tryEmit(str(R.string.files_msg_deleted, file.name))
            refresh()
        } catch (e: Exception) {
            _messages.tryEmit(str(R.string.files_msg_delete_failed, friendly(e)))
        }
    }

    fun download(file: RemoteFile, target: Uri) = viewModelScope.launch {
        try {
            val label = str(R.string.files_downloading, file.name)
            _transfer.value = Transfer(label, 0, file.size)
            withFtp { ftp ->
                getApplication<Application>().contentResolver.openOutputStream(target)?.use { out ->
                    ftp.download(file.path, out) { _transfer.value = Transfer(label, it, file.size) }
                } ?: error(str(R.string.files_error_cant_write))
            }
            _messages.tryEmit(str(R.string.files_msg_saved, file.name))
        } catch (e: Exception) {
            _messages.tryEmit(str(R.string.files_msg_download_failed, friendly(e)))
        } finally {
            _transfer.value = null
        }
    }

    fun upload(source: Uri, printAfter: Boolean) = viewModelScope.launch {
        val resolver = getApplication<Application>().contentResolver
        val (name, size) = withContext(Dispatchers.IO) {
            resolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) (c.getString(0) ?: "upload.3mf") to c.getLong(1) else null
            } ?: ("upload.3mf" to 0L)
        }
        val dir = _dir.value.trimEnd('/')
        val path = "$dir/${name.replace('/', '_')}"
        try {
            val label = str(R.string.files_uploading, name)
            _transfer.value = Transfer(label, 0, size)
            withFtp { ftp ->
                resolver.openInputStream(source)?.use { input ->
                    ftp.upload(path, input) { _transfer.value = Transfer(label, it, size) }
                } ?: error(str(R.string.files_error_cant_read))
            }
            _messages.tryEmit(str(R.string.files_msg_uploaded, name))
            refresh()
            if (printAfter) preparePrint(RemoteFile(name, path, false, size, ""))
        } catch (e: Exception) {
            _messages.tryEmit(str(R.string.files_msg_upload_failed, friendly(e)))
        } finally {
            _transfer.value = null
        }
    }

    /** Downloads a .3mf to the cache to read its plates, filaments and thumbnails. */
    fun preparePrint(file: RemoteFile) {
        holdConnection(printer.value?.id)
        if (!file.name.endsWith(".3mf", true)) {
            _printRequest.value = PrintRequest(file, null, loading = false)
            return
        }
        _printRequest.value = PrintRequest(file, null, loading = true)
        viewModelScope.launch {
            val cache = File(getApplication<Application>().cacheDir, "project.3mf")
            try {
                withFtp { ftp -> cache.outputStream().use { ftp.download(file.path, it) } }
                val info = withContext(Dispatchers.IO) { ThreeMf.read(cache) }
                _printRequest.value = PrintRequest(file, info, loading = false)
            } catch (e: Exception) {
                _printRequest.value = PrintRequest(file, null, loading = false, error = friendly(e))
            } finally {
                cache.delete()
            }
        }
    }

    fun dismissPrint() {
        _printRequest.value = null
        holdConnection(null)
    }

    fun startPrint(
        file: RemoteFile,
        plate: Int,
        useAms: Boolean,
        mapping: List<Int>,
        bedLeveling: Boolean,
        flowCali: Boolean,
        vibrationCali: Boolean,
        timelapse: Boolean,
    ) = viewModelScope.launch {
        val p = printer.value ?: return@launch
        val conn = container.connections.acquire(p.id) ?: return@launch
        try {
            val payload = if (file.name.endsWith(".gcode", true)) {
                PrinterCommands.startGcodePrint(file.path)
            } else {
                PrinterCommands.startProjectPrint(
                    file.path, plate, useAms, mapping, bedLeveling, flowCali, vibrationCali, timelapse,
                )
            }
            // Wait briefly for the session if the printer tab hasn't connected yet.
            var sent = false
            repeat(20) {
                if (!sent) {
                    sent = conn.send(payload)
                    if (!sent) kotlinx.coroutines.delay(500)
                }
            }
            _messages.tryEmit(if (sent) str(R.string.files_msg_print_started, file.name) else str(R.string.not_connected))
            if (sent) dismissPrint()
        } finally {
            container.connections.release(p.id)
        }
    }

    /** Suggests an AMS tray for each project filament: same material, nearest color. */
    fun suggestMapping(project: ProjectInfo, plate: Int, state: PrinterState): List<Int> {
        val trays = state.ams.units.flatMap { it.trays }.filterNot { it.isEmpty } +
            listOfNotNull(state.ams.external?.takeUnless { it.isEmpty })
        val used = project.plates.firstOrNull { it.index == plate }?.filaments.orEmpty().associateBy { it.id }
        return (1..project.filamentCount).map { id ->
            val f = used[id] ?: return@map -1
            val candidates = trays.filter { it.type.equals(f.type, true) }.ifEmpty { trays }
            candidates.minByOrNull { colorDistance(it.color, f.color) }?.globalIndex ?: -1
        }
    }

    private fun colorDistance(trayRgba: String, projectHex: String): Int {
        fun rgb(s: String): Triple<Int, Int, Int>? {
            val h = s.removePrefix("#").take(6)
            if (h.length != 6) return null
            val v = h.toIntOrNull(16) ?: return null
            return Triple(v shr 16 and 0xFF, v shr 8 and 0xFF, v and 0xFF)
        }
        val a = rgb(trayRgba) ?: return Int.MAX_VALUE
        val b = rgb(projectHex) ?: return Int.MAX_VALUE
        val dr = a.first - b.first; val dg = a.second - b.second; val db = a.third - b.third
        return dr * dr + dg * dg + db * db
    }

    private fun friendly(e: Exception): String = when {
        e.message?.contains("530") == true -> str(R.string.files_error_login_rejected)
        e is java.net.SocketTimeoutException -> str(R.string.files_error_timeout)
        e is java.net.ConnectException -> str(R.string.files_error_connect)
        else -> e.message ?: e.javaClass.simpleName
    }

    companion object {
        /** Shortcut folders: path to @StringRes label. */
        val QUICK_DIRS: List<Pair<String, Int>> = listOf(
            "/" to R.string.files_dir_storage,
            "/cache" to R.string.files_dir_cache,
            "/model" to R.string.files_dir_models,
            "/timelapse" to R.string.files_dir_timelapse,
        )
        val EXTERNAL_SLOT = Tray.EXTERNAL_TRAY_INDEX
    }
}
