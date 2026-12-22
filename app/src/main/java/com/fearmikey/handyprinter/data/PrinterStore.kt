package com.fearmikey.handyprinter.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/** One-tap heating preset (nozzle + bed target), editable in Settings. */
data class TempPreset(val name: String, val nozzle: Int, val bed: Int) {
    companion object {
        val DEFAULTS = listOf(
            TempPreset("PLA", 220, 60),
            TempPreset("PETG", 250, 80),
            TempPreset("ABS", 260, 100),
            TempPreset("TPU", 230, 40),
        )
        const val MAX_PRESETS = 8
        val NOZZLE_RANGE = 0..300
        val BED_RANGE = 0..120

        fun toJson(list: List<TempPreset>): String = JSONArray().apply {
            list.forEach { put(JSONObject().put("name", it.name).put("nozzle", it.nozzle).put("bed", it.bed)) }
        }.toString()

        fun fromJson(raw: String?): List<TempPreset>? = raw?.let {
            runCatching {
                val arr = JSONArray(it)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    TempPreset(
                        o.getString("name").take(16),
                        o.getInt("nozzle").coerceIn(NOZZLE_RANGE),
                        o.getInt("bed").coerceIn(BED_RANGE),
                    )
                }
            }.getOrNull()
        }
    }
}

/** App color mode: follow the system setting or force light / dark. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    /** Keep a foreground service connected to printers that are printing, with notifications. */
    val backgroundMonitor: Boolean = true,
    val notifyOnFinish: Boolean = true,
    val notifyOnError: Boolean = true,
    /** After a finished print, alert once when the bed has cooled to [partReadyTempC]. */
    val notifyPartReady: Boolean = true,
    /** "Part ready" bed temperature in °C, within [PART_READY_RANGE]. */
    val partReadyTempC: Int = PART_READY_DEFAULT_C,
    /** Ask before stop / pause, like the official app. */
    val confirmPrintActions: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Material You colors from the wallpaper (Android 12+) instead of the app's green palette. */
    val dynamicColor: Boolean = false,
    /** True black background in dark mode (OLED). */
    val pureBlack: Boolean = false,
    /** Heating presets shown as chips on the Print tab and in the temperature dialogs. */
    val tempPresets: List<TempPreset> = TempPreset.DEFAULTS,
    /** Camera hidden on the printer screen (also stops the stream). */
    val cameraHidden: Boolean = false,
) {
    companion object {
        const val PART_READY_DEFAULT_C = 35
        val PART_READY_RANGE = 25..60
    }
}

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

    /**
     * Printers or settings were saved before this process started: tells an update from a version
     * without the "What's new" record apart from a fresh install. Read once, before anything writes.
     */
    val hadSavedData: Boolean = prefs.contains(KEY_PRINTERS) || prefs.all.keys.any { it.startsWith("set_") }

    /** versionCode whose "What's new" the user has seen; null when never recorded. */
    val whatsNewSeenVersion: Int?
        get() = if (prefs.contains(KEY_WHATS_NEW_SEEN)) prefs.getInt(KEY_WHATS_NEW_SEEN, 0) else null

    fun markWhatsNewSeen(versionCode: Int) {
        prefs.edit { putInt(KEY_WHATS_NEW_SEEN, versionCode) }
    }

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
            putBoolean("set_notify_part_ready", s.notifyPartReady)
            putInt("set_part_ready_temp", s.partReadyTempC)
            putBoolean("set_confirm", s.confirmPrintActions)
            putString("set_theme_mode", s.themeMode.name)
            putBoolean("set_dynamic_color", s.dynamicColor)
            putBoolean("set_pure_black", s.pureBlack)
            putString("set_temp_presets", TempPreset.toJson(s.tempPresets))
            putBoolean("set_camera_hidden", s.cameraHidden)
        }
    }

    private fun loadSettings() = AppSettings(
        backgroundMonitor = prefs.getBoolean("set_bg_monitor", true),
        notifyOnFinish = prefs.getBoolean("set_notify_finish", true),
        notifyOnError = prefs.getBoolean("set_notify_error", true),
        notifyPartReady = prefs.getBoolean("set_notify_part_ready", true),
        partReadyTempC = prefs.getInt("set_part_ready_temp", AppSettings.PART_READY_DEFAULT_C)
            .coerceIn(AppSettings.PART_READY_RANGE),
        confirmPrintActions = prefs.getBoolean("set_confirm", true),
        themeMode = prefs.getString("set_theme_mode", null)
            ?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: ThemeMode.SYSTEM,
        dynamicColor = prefs.getBoolean("set_dynamic_color", false),
        pureBlack = prefs.getBoolean("set_pure_black", false),
        tempPresets = TempPreset.fromJson(prefs.getString("set_temp_presets", null)) ?: TempPreset.DEFAULTS,
        cameraHidden = prefs.getBoolean("set_camera_hidden", false),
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
        const val KEY_WHATS_NEW_SEEN = "whats_new_seen_version"
    }
}
