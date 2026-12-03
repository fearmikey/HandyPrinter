package com.fearmikey.handyprinter.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray

data class AppSettings(
    /** Keep a foreground service connected to printers that are printing, with notifications. */
    val backgroundMonitor: Boolean = true,
    val notifyOnFinish: Boolean = true,
    val notifyOnError: Boolean = true,
    /** Ask before stop / pause, like the official app. */
    val confirmPrintActions: Boolean = true,
)

/**
 * Printers and app settings in app-private shared preferences (excluded from backups because they
 * hold access codes). Exposed as StateFlows; writes are synchronous `apply()`.
 */
class PrinterStore(context: Context) {
    private val prefs = context.getSharedPreferences("printers", Context.MODE_PRIVATE)

    private val _printers = MutableStateFlow(loadPrinters())
    val printers: StateFlow<List<PrinterConfig>> = _printers.asStateFlow()

    private val _selectedId = MutableStateFlow(prefs.getString(KEY_SELECTED, null))
    val selectedId: StateFlow<String?> = _selectedId.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun get(id: String): PrinterConfig? = _printers.value.firstOrNull { it.id == id }

    fun upsert(config: PrinterConfig) {
        _printers.update { list ->
            if (list.any { it.id == config.id }) list.map { if (it.id == config.id) config else it }
            else list + config
        }
        savePrinters()
        if (_selectedId.value == null || get(_selectedId.value!!) == null) select(config.id)
    }

    fun update(id: String, transform: (PrinterConfig) -> PrinterConfig) {
        val current = get(id) ?: return
        upsert(transform(current))
    }

    fun remove(id: String) {
        _printers.update { list -> list.filterNot { it.id == id } }
        savePrinters()
        if (_selectedId.value == id) select(_printers.value.firstOrNull()?.id)
    }

    fun select(id: String?) {
        _selectedId.value = id
        prefs.edit { putString(KEY_SELECTED, id) }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val s = transform(_settings.value)
        _settings.value = s
        prefs.edit {
            putBoolean("set_bg_monitor", s.backgroundMonitor)
            putBoolean("set_notify_finish", s.notifyOnFinish)
            putBoolean("set_notify_error", s.notifyOnError)
            putBoolean("set_confirm", s.confirmPrintActions)
        }
    }

    private fun loadSettings() = AppSettings(
        backgroundMonitor = prefs.getBoolean("set_bg_monitor", true),
        notifyOnFinish = prefs.getBoolean("set_notify_finish", true),
        notifyOnError = prefs.getBoolean("set_notify_error", true),
        confirmPrintActions = prefs.getBoolean("set_confirm", true),
    )

    private fun loadPrinters(): List<PrinterConfig> {
        val raw = prefs.getString(KEY_PRINTERS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { PrinterConfig.fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    private fun savePrinters() {
        val arr = JSONArray()
        _printers.value.forEach { arr.put(it.toJson()) }
        prefs.edit { putString(KEY_PRINTERS, arr.toString()) }
    }

    private companion object {
        const val KEY_PRINTERS = "printers_json"
        const val KEY_SELECTED = "selected_id"
    }
}
