package com.fearmikey.handyprinter.printer

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Turns the printer's `device/<serial>/report` messages into [PrinterState].
 *
 * X1 printers push the full status every time; P1/A1 printers only push changed fields after a
 * `pushall`. Both are handled by deep-merging every `print` object into one accumulated document
 * and parsing that.
 *
 * Command acknowledgements (replies carrying a `result`) are passed to [onAck].
 */
class ReportParser(private val onAck: (CommandAck) -> Unit = {}) {
    private var merged = JSONObject()
    private var firmware = ""
    private var reportedModel = ""
    /** Set after a reconnect: fields seen since then, swapped in once a full report arrives. */
    private var resync: JSONObject? = null

    /** Returns the new state, or null when the message carried nothing status-related. */
    fun onMessage(payload: String): PrinterState? {
        if (payload.isBlank()) return null
        val root = runCatching { JSONObject(payload) }.getOrNull() ?: return null
        var changed = false
        ackOf(root)?.let(onAck)
        root.optJSONObject("print")?.let {
            // Command acknowledgements share the "print" key; only merge status pushes.
            val cmd = it.optString("command")
            if (cmd.isEmpty() || cmd == "push_status") {
                deepMerge(merged, it)
                resync?.let { fresh ->
                    deepMerge(fresh, it)
                    if (isFullReport(it)) {
                        // Drop fields the printer no longer reports (cleared errors, old job data).
                        merged = fresh
                        resync = null
                    }
                }
                changed = true
            }
        }
        root.optJSONObject("info")?.let { info ->
            if (info.optString("command") == "get_version") {
                info.optJSONArray("module")?.let { modules ->
                    for (i in 0 until modules.length()) {
                        val m = modules.optJSONObject(i) ?: continue
                        if (m.optString("name") == "ota") firmware = m.optString("sw_ver")
                        if (m.optString("name") == "mc" || m.optString("name") == "ota") {
                            m.optString("project_name").takeIf { it.isNotBlank() }?.let { reportedModel = it }
                        }
                    }
                }
                changed = true
            }
        }
        return if (changed) parse(merged) else null
    }

    /** Forgets everything (another printer behind this connection). */
    fun reset() {
        merged = JSONObject()
        resync = null
    }

    /**
     * Called after a reconnect. The last known state stays as it is (no "Idle 0°" flash, no fake
     * state transitions from partial pushes); fields are replaced wholesale once the next full
     * report (the `pushall` answer) arrives.
     */
    fun beginResync() {
        resync = JSONObject()
    }

    private fun isFullReport(p: JSONObject): Boolean =
        p.optInt("msg", -1) == 0 ||
            (p.has("gcode_state") && p.has("nozzle_temper") && p.has("bed_temper") && p.length() >= FULL_REPORT_MIN_KEYS)

    private fun parse(p: JSONObject): PrinterState {
        val device = p.optJSONObject("device")
        val nozzles = parseExtruders(device)
        val nozzleTemp = temp(p.optDoubleOrNull("nozzle_temper")) ?: nozzles.firstOrNull()?.temp ?: 0f
        val nozzleTarget = temp(p.optDoubleOrNull("nozzle_target_temper")) ?: nozzles.firstOrNull()?.target ?: 0f
        val ipcam = p.optJSONObject("ipcam")
        val chamberLight = p.optJSONArray("lights_report")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .firstOrNull { it.optString("node") == "chamber_light" }
                ?.optString("mode")?.let { it == "on" || it == "flashing" }
        }
        val chamberRaw = temp(p.optDoubleOrNull("chamber_temper"))
            ?: device?.optJSONObject("ctc")?.optJSONObject("info")?.optLongOrNull("temp")?.let { unpackTemp(it).first }
        val totalLayers = (p.optIntOrNull("total_layer_num") ?: 0).coerceAtLeast(0)
        val layer = (p.optIntOrNull("layer_num") ?: 0).coerceAtLeast(0)
            .let { if (totalLayers > 0) it.coerceAtMost(totalLayers) else it }

        return PrinterState(
            gcodeState = GcodeState.parse(p.optString("gcode_state")),
            stageId = p.optIntOrNull("stg_cur") ?: -1,
            progress = (p.optIntOrNull("mc_percent") ?: 0).coerceIn(0, 100),
            remainingMinutes = (p.optIntOrNull("mc_remaining_time") ?: 0).coerceAtLeast(0),
            layer = layer,
            totalLayers = totalLayers,
            taskName = p.optString("subtask_name"),
            gcodeFile = p.optString("gcode_file"),
            nozzleTemp = nozzleTemp,
            nozzleTarget = nozzleTarget,
            nozzles = nozzles,
            bedTemp = temp(p.optDoubleOrNull("bed_temper")) ?: 0f,
            bedTarget = temp(p.optDoubleOrNull("bed_target_temper")) ?: 0f,
            // Printers without a chamber sensor report a constant 5 °C.
            chamberTemp = chamberRaw?.takeIf { it > 5f },
            chamberTarget = temp(p.optDoubleOrNull("chamber_target_temper")),
            partFan = fanPercent(p.optString("cooling_fan_speed")),
            auxFan = fanPercent(p.optString("big_fan1_speed")),
            chamberFan = fanPercent(p.optString("big_fan2_speed")),
            heatbreakFan = fanPercent(p.optString("heatbreak_fan_speed")),
            speed = SpeedLevel.of(p.optIntOrNull("spd_lvl") ?: 2),
            chamberLight = chamberLight,
            printError = p.optLongOrNull("print_error") ?: 0,
            hms = parseHms(p.optJSONArray("hms")),
            ams = parseAms(p.optJSONObject("ams"), p.optJSONObject("vt_tray")),
            wifiSignal = p.optString("wifi_signal"),
            nozzleDiameter = p.optString("nozzle_diameter"),
            nozzleType = p.optString("nozzle_type"),
            sdCard = if (p.has("sdcard")) p.optBoolean("sdcard") else null,
            timelapse = ipcam?.optString("timelapse")?.takeIf { it.isNotEmpty() }?.let { it == "enable" },
            recording = ipcam?.optString("ipcam_record")?.takeIf { it.isNotEmpty() }?.let { it == "enable" },
            firmware = firmware,
            reportedModel = reportedModel,
            hasReport = p.length() > 0,
            jobKey = jobKey(p),
        )
    }

    private fun jobKey(p: JSONObject): String {
        val sub = p.optString("subtask_id").takeIf { it.isNotBlank() && it != "0" }
        if (sub != null) return "sub:$sub"
        val start = p.optString("gcode_start_time").takeIf { it.isNotBlank() && it != "0" }
        if (start != null) return "start:$start"
        return "name:" + p.optString("subtask_name") + "|" + p.optString("gcode_file")
    }

    private fun parseExtruders(device: JSONObject?): List<Nozzle> {
        val info = device?.optJSONObject("extruder")?.optJSONArray("info") ?: return emptyList()
        return (0 until info.length()).mapNotNull { i ->
            val e = info.optJSONObject(i) ?: return@mapNotNull null
            val packed = e.optLongOrNull("temp") ?: return@mapNotNull null
            val (cur, target) = unpackTemp(packed)
            Nozzle(e.optInt("id", i), cur, target)
        }
    }

    /** Multi-extruder firmware packs `target << 16 | current` into one integer. */
    private fun unpackTemp(v: Long): Pair<Float, Float> =
        (v and 0xFFFF).toFloat() to ((v shr 16) and 0xFFFF).toFloat()

    private fun parseHms(arr: JSONArray?): List<HmsAlert> {
        arr ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            HmsAlert(o.optLong("attr"), o.optLong("code"))
        }
    }

    private fun parseAms(ams: JSONObject?, vt: JSONObject?): AmsState {
        val units = ams?.optJSONArray("ams")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val u = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = u.optString("id").toIntOrNull() ?: i
                val trays = u.optJSONArray("tray")?.let { t ->
                    (0 until t.length()).mapNotNull { j -> t.optJSONObject(j)?.let { parseTray(it, id, j) } }
                }.orEmpty()
                AmsUnit(
                    id = id,
                    humidityPercent = u.optString("humidity_raw").toIntOrNull(),
                    humidityLevel = u.optString("humidity").toIntOrNull(),
                    temperature = u.optString("temp").toFloatOrNull(),
                    trays = trays,
                )
            }
        }.orEmpty()
        val trayNow = ams?.optString("tray_now")?.toIntOrNull()
        val external = vt?.let { parseTray(it, Tray.EXTERNAL_AMS_ID, 0) }
        return AmsState(units, trayNow, external)
    }

    private fun parseTray(t: JSONObject, amsId: Int, fallbackId: Int) = Tray(
        amsId = amsId,
        trayId = t.optString("id").toIntOrNull()?.let { if (amsId == Tray.EXTERNAL_AMS_ID) 0 else it } ?: fallbackId,
        type = t.optString("tray_type"),
        color = t.optString("tray_color").ifBlank { "00000000" },
        subBrand = t.optString("tray_sub_brands"),
        remain = t.optIntOrNull("remain") ?: -1,
        nozzleTempMin = t.optString("nozzle_temp_min").toIntOrNull() ?: 0,
        nozzleTempMax = t.optString("nozzle_temp_max").toIntOrNull() ?: 0,
        infoIdx = t.optString("tray_info_idx"),
    )

    companion object {
        private const val FULL_REPORT_MIN_KEYS = 20
        /** Readings outside this range are sensor glitches or garbage and shown as missing (0). */
        private const val MIN_TEMP = -20.0
        private const val MAX_TEMP = 600.0

        internal fun temp(v: Double?): Float? = v?.takeIf { it in MIN_TEMP..MAX_TEMP }?.toFloat()

        private val DEV_MODE_HINTS = listOf("verif", "auth", "sign", "permission")

        /**
         * Finds a command acknowledgement (`{"print": {"command": ..., "sequence_id": ..., "result": ...,
         * "reason": ...}}`, any top-level key). Status pushes and replies without a result are ignored.
         */
        internal fun ackOf(root: JSONObject): CommandAck? {
            for (key in root.keys().asSequence().toList()) {
                val o = root.optJSONObject(key) ?: continue
                val cmd = o.optString("command")
                if (cmd.isEmpty() || cmd == "push_status") continue
                val result = o.optString("result")
                if (result.isEmpty()) continue
                val ok = result.equals("success", true) || result.equals("ok", true)
                val reason = o.optString("reason").takeIf { it.isNotBlank() && !it.equals("success", true) }
                val devMode = !ok && reason != null && DEV_MODE_HINTS.any { reason.contains(it, ignoreCase = true) }
                return CommandAck(cmd, o.optString("sequence_id"), ok, reason, devMode)
            }
            return null
        }

        /** Fan speeds are reported as "0".."15". Rounded to 10 % steps like the printer screen. */
        fun fanPercent(raw: String?): Int {
            val v = raw?.toIntOrNull() ?: return 0
            return ((v / 15.0 * 10).roundToInt() * 10).coerceIn(0, 100)
        }

        fun deepMerge(target: JSONObject, source: JSONObject) {
            val keys = source.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val sv = source.get(k)
                val tv = target.opt(k)
                if (sv is JSONObject && tv is JSONObject) deepMerge(tv, sv) else target.put(k, sv)
            }
        }
    }
}

/** The printer's reply to one request ([sequenceId] echoes the request's `sequence_id`). */
data class CommandAck(
    val command: String,
    val sequenceId: String,
    val ok: Boolean,
    val reason: String?,
    val needsDeveloperMode: Boolean,
)

/**
 * A request the printer refused: a failed acknowledgement ([command] / [reason] from the reply),
 * or the authorization HMS alert ([HmsAlert.isCommandRejected]) appearing, which only
 * LAN Only + Developer mode on the printer fixes ([needsDeveloperMode]).
 */
data class CommandRejection(val command: String?, val reason: String?, val needsDeveloperMode: Boolean)

internal fun JSONObject.optDoubleOrNull(key: String): Double? =
    if (!has(key) || isNull(key)) null else optDouble(key).takeUnless { it.isNaN() }

internal fun JSONObject.optIntOrNull(key: String): Int? = optDoubleOrNull(key)?.toInt()

internal fun JSONObject.optLongOrNull(key: String): Long? =
    if (!has(key) || isNull(key)) null else when (val v = opt(key)) {
        is Number -> v.toLong()
        is String -> v.toLongOrNull()
        else -> null
    }
