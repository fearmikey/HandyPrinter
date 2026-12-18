package com.fearmikey.handyprinter.ui.history

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import com.fearmikey.handyprinter.appContainer
import com.fearmikey.handyprinter.data.history.HistoryEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** The print history list: entries, cached plate thumbnails, delete / clear. */
class HistoryViewModel(app: Application) : AndroidViewModel(app) {
    private val container = app.appContainer

    val entries: StateFlow<List<HistoryEntry>> = container.history.entries

    /** The entry's plate thumbnail if it is still in the thumbnail cache (no network). */
    suspend fun thumbnail(e: HistoryEntry): Bitmap? = withContext(Dispatchers.IO) {
        container.jobInfo.cachedThumbnail(e.printerId, e.filePath, e.plate)
    }

    fun delete(e: HistoryEntry) = container.history.delete(e.id)

    fun clear() = container.history.clear()
}
