package com.fearmikey.handyprinter.printer.sim

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.fearmikey.handyprinter.net.PrinterStorage
import com.fearmikey.handyprinter.printer.PrinterCommands
import com.fearmikey.handyprinter.printer.SimulatedPrinter
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Debug-only fake P1S (no chamber heater or sensor, JPEG camera, one AMS). Behaves like P1-series
 * firmware: a full status on `pushall`, then only changed top-level fields.
 *
 * Prints run compressed: about 3 minutes of real time at Standard speed, while the reported
 * times match a normal print. Test events ([events]) are triggered from Settings, or while idle
 * from the G-code console as `;sim <id>` (hms, runout, overload, fail, finish, clear, fast, cf, camera, auth).
 * The error and HMS codes are made up for testing. They are not real printer codes, except the
 * authorization alert (`auth`: refuse every command like firmware without Developer mode) and the
 * AMS overload (`overload`: the pair a real P1S sends for a tangled spool in slot 1).
 */
internal class SimulatedP1S : SimulatedPrinter {
    private val requests = Channel<String>(Channel.UNLIMITED)
    private val lock = Any()
    private var seq = 1L

    // --- printer state (guarded by lock) ---
    private var gcodeState = "IDLE"
    private var stage = -1
    private var percent = 0
    private var remainingMin = 0
    private var layer = 0
    private var totalLayers = 0
    private var subtask = ""
    private var gcodeFile = ""
    /** `gcode_start_time` (epoch seconds) of the current job; 0 before the first job. */
    private var startTime = 0L
    private var nozzle = 26.0
    private var nozzleTarget = 0.0
    private var bed = 25.0
    private var bedTarget = 0.0
    private var partFan = 0
    private var auxFan = 0
    private var chamberFan = 0
    private var heatbreakFan = 0
    private var speedLevel = 2
    private var light = true
    private var printError = 0L
    private val hms = mutableListOf<Pair<Long, Long>>()
    /** Imitates authorization-control firmware with Developer mode off. */
    private var authRequired = false
    private var timelapse = false
    private var recording = true
    private var trayNow = 255
    @Volatile private var cameraDown = false
    private val trays = mutableListOf(
        SimTray("PLA", "FF6A13FF", "PLA Basic", 82, 190, 230, "GFA00"),
        SimTray("PLA", "000000FF", "PLA Matte", 45, 190, 230, "GFA01"),
        SimTray("PETG", "FFFFFFFF", "PETG HF", 100, 230, 270, "GFG02"),
        SimTray("", "00000000", "", 0, 0, 0, ""),
    )
    private val external = SimTray("PLA", "8E9089FF", "", -1, 190, 230, "GFL99")

    // Job progression
    private var jobSeconds = 0.0
    private var jobTotalSeconds = 0.0
    private val pendingStages = ArrayDeque<StageStep>()
    private var fast = false
    private var pausedFromStage = 0

    // Delta reporting
    private var fullPushPending = true
    private var lastSent: Map<String, String> = emptyMap()
    private var dirty = true

    private val storage by lazy { SimStorage() }

    private data class SimTray(
        var type: String, var color: String, var sub: String, var remain: Int,
        var min: Int, var max: Int, var idx: String,
    )

    /** A preparation/calibration stage: lasts [ticks] seconds, or until [until] is true. */
    private class StageStep(val id: Int, var ticks: Int, val until: (() -> Boolean)? = null)

    override fun request(payload: String) {
        requests.trySend(payload)
    }

    override suspend fun run(publish: (String) -> Unit) {
        synchronized(lock) { lastSent = emptyMap() }
        var nextTick = System.currentTimeMillis() + TICK_MS
        while (true) {
            while (true) {
                val r = requests.tryReceive().getOrNull() ?: break
                synchronized(lock) { handle(r, publish) }
            }
            val now = System.currentTimeMillis()
            if (now >= nextTick) {
                synchronized(lock) { tick() }
                nextTick += TICK_MS
                if (nextTick < now) nextTick = now + TICK_MS
            }
            synchronized(lock) { publishChanges(publish) }
            delay(50)
        }
    }

    override fun storage(): PrinterStorage = storage

    override val events = listOf(
        "runout" to "Filament runout",
        "overload" to "AMS slot 1 overloaded",
        "hms" to "HMS alert",
        "fail" to "Fail print",
        "finish" to "Finish now",
        "clear" to "Clear errors",
        "fast" to "Toggle 10× speed",
        "cf" to "Slot 4: PLA-CF",
        "camera" to "Toggle camera outage",
        "external" to "Start Calibration_Cube on the printer",
        "auth" to "Toggle refusing commands (Developer mode off)",
    )

    override fun trigger(eventId: String) = request(PrinterCommands.gcode(";sim $eventId"))

    // ---------------------------------------------------------------- requests

    private fun handle(payload: String, publish: (String) -> Unit) {
        val root = runCatching { JSONObject(payload) }.getOrNull() ?: return
        root.optJSONObject("pushing")?.let { if (it.optString("command") == "pushall") fullPushPending = true }
        root.optJSONObject("info")?.let { if (it.optString("command") == "get_version") publish(versionReply(it)) }
        if (authRequired && refuse(root, publish)) return
        root.optJSONObject("system")?.let { s ->
            if (s.optString("command") == "ledctrl" && s.optString("led_node") == "chamber_light") {
                light = s.optString("led_mode") == "on"
            }
            publish(ack("system", s))
        }
        root.optJSONObject("camera")?.let { c ->
            val on = c.optString("control") == "enable"
            when (c.optString("command")) {
                "ipcam_timelapse" -> timelapse = on
                "ipcam_record_set" -> recording = on
            }
            publish(ack("camera", c))
        }
        root.optJSONObject("print")?.let { p ->
            handlePrint(p)
            publish(ack("print", p))
        }
        dirty = true
    }

    /** Refuses control requests (but never the `;sim` test hooks) with a failed ack + the real HMS code. */
    private fun refuse(root: JSONObject, publish: (String) -> Unit): Boolean {
        val key = listOf("system", "camera", "print").firstOrNull { root.has(it) } ?: return false
        val req = root.getJSONObject(key)
        if (req.optString("command") == "gcode_line" && req.optString("param").trimStart().startsWith(";sim", ignoreCase = true)) return false
        publish(ack(key, req, ok = false))
        if (hms.none { it == AUTH_HMS }) hms += AUTH_HMS
        dirty = true
        return true
    }

    private fun handlePrint(p: JSONObject) {
        when (p.optString("command")) {
            "pause" -> if (gcodeState == "RUNNING" || gcodeState == "PREPARE") {
                pausedFromStage = stage
                gcodeState = "PAUSE"
                stage = 16
            }
            "resume" -> if (gcodeState == "PAUSE") {
                gcodeState = if (pendingStages.isEmpty()) "RUNNING" else "PREPARE"
                stage = if (pendingStages.isEmpty()) 0 else pausedFromStage
                printError = 0
            }
            "stop" -> if (isActive()) endJob("FAILED", error = 0x0300400CL)
            "print_speed" -> speedLevel = p.optString("param").toIntOrNull()?.coerceIn(1, 4) ?: speedLevel
            "gcode_line" -> p.optString("param").lineSequence().forEach { gcodeLine(it.trim()) }
            "ams_change_filament" -> if (!isActive()) {
                val target = p.optInt("target", 255)
                pendingStages.clear()
                if (target == 255) {
                    pendingStages += StageStep(22, 4)
                    onStagesDone = { trayNow = 255 }
                } else {
                    if (trayNow != 255) pendingStages += StageStep(22, 3)
                    pendingStages += StageStep(24, 5)
                    onStagesDone = { trayNow = target }
                }
                stage = pendingStages.first().id
            }
            "ams_filament_setting" -> {
                val t = if (p.optInt("ams_id") == 255) external else trays.getOrNull(p.optInt("tray_id")) ?: return
                t.type = p.optString("tray_type")
                t.color = p.optString("tray_color").ifBlank { "FFFFFFFF" }
                t.min = p.optInt("nozzle_temp_min")
                t.max = p.optInt("nozzle_temp_max")
                t.idx = p.optString("tray_info_idx")
                t.sub = ""
                t.remain = -1
            }
            "project_file" -> {
                val mapping = p.optJSONArray("ams_mapping")
                val firstTray = (0 until (mapping?.length() ?: 0)).map { mapping!!.optInt(it, -1) }.firstOrNull { it >= 0 }
                val tray = if (!p.optBoolean("use_ams", true)) 254 else firstTray ?: 0
                // Like P1 firmware in LAN mode: gcode_file is the project's file name (not the plate
                // G-code), so the app has to find the file on storage to show its thumbnail.
                val url = p.optString("url").removePrefix("ftp://")
                startJob(
                    name = p.optString("subtask_name").ifBlank { p.optString("file").substringBeforeLast('.') },
                    file = url.substringAfterLast('/').ifBlank { p.optString("param") },
                    tray = tray,
                    leveling = p.optBoolean("bed_leveling"),
                    flow = p.optBoolean("flow_cali"),
                    vibration = p.optBoolean("vibration_cali"),
                )
                timelapse = p.optBoolean("timelapse", timelapse)
            }
            "gcode_file" -> {
                val path = p.optString("param")
                startJob(path.substringAfterLast('/').substringBeforeLast('.'), path, trayNow.takeIf { it != 255 } ?: 0,
                    leveling = false, flow = false, vibration = false)
            }
            "calibration" -> if (!isActive()) {
                val option = p.optInt("option")
                pendingStages.clear()
                pendingStages += StageStep(13, 3)
                if (option and 2 != 0) pendingStages += StageStep(1, 8)
                if (option and 4 != 0) pendingStages += StageStep(3, 8)
                if (option and 8 != 0) pendingStages += StageStep(25, 8)
                onStagesDone = {}
                stage = pendingStages.first().id
            }
        }
    }

    private var onStagesDone: (() -> Unit)? = null

    private fun gcodeLine(line: String) {
        if (line.startsWith(";sim", ignoreCase = true)) return simCommand(line.removePrefix(";sim").trim().lowercase())
        val parts = line.substringBefore(';').trim().uppercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return
        fun arg(c: Char) = parts.drop(1).firstOrNull { it.startsWith(c) }?.drop(1)?.toDoubleOrNull()
        when (parts[0]) {
            "M104", "M109" -> arg('S')?.let { nozzleTarget = it.coerceIn(0.0, 300.0) }
            "M140", "M190" -> arg('S')?.let { bedTarget = it.coerceIn(0.0, 110.0) }
            "M106" -> {
                val s = ((arg('S') ?: 0.0) / 255.0 * 15).roundToInt().coerceIn(0, 15)
                when (arg('P')?.toInt() ?: 1) {
                    1 -> partFan = s
                    2 -> auxFan = s
                    3 -> chamberFan = s
                }
            }
            "M107" -> partFan = 0
            "G28" -> if (!isActive() && pendingStages.isEmpty()) {
                pendingStages += StageStep(13, 3)
                onStagesDone = {}
                stage = 13
            }
            // M141 (no chamber heater on a P1S), jogs, extrusion: accepted, no visible effect.
        }
    }

    private fun simCommand(cmd: String) {
        when (cmd) {
            "hms" -> hms += 0x0C001000L to 0x00020001L
            "runout" -> if (gcodeState == "RUNNING") {
                pausedFromStage = 0
                gcodeState = "PAUSE"
                stage = 6
                printError = 0x07008011L
                hms += 0x07002000L to 0x00020002L
            }
            "overload" -> if (gcodeState == "RUNNING") {
                pausedFromStage = 0
                gcodeState = "PAUSE"
                printError = 0x07008010L
                hms += 0x07006000L to 0x00020001L
            }
            "fail" -> if (isActive()) endJob("FAILED", error = 0x0C004001L)
            "finish" -> if (gcodeState == "RUNNING") jobSeconds = jobTotalSeconds - 1
            "clear" -> { hms.clear(); printError = 0 }
            "fast" -> fast = !fast
            // A type outside the app's preset list, as real printers report (PLA-CF, PETG-HF, Support...).
            "cf" -> trays[3].apply {
                type = "PLA-CF"; color = "2B2B2DFF"; sub = "PLA-CF"; remain = 60; min = 210; max = 240; idx = "GFA50"
            }
            "camera" -> cameraDown = !cameraDown
            // A job started on the printer's own screen: the app has no hint which file it is.
            "external" -> startJob("Calibration_Cube", "Calibration_Cube.3mf", trayNow.takeIf { it != 255 } ?: 0,
                leveling = false, flow = false, vibration = false)
            "auth" -> {
                authRequired = !authRequired
                if (!authRequired) hms.remove(AUTH_HMS)
            }
        }
    }

    // ---------------------------------------------------------------- job

    private fun isActive() = gcodeState in setOf("PREPARE", "RUNNING", "PAUSE")

    private fun startJob(name: String, file: String, tray: Int, leveling: Boolean, flow: Boolean, vibration: Boolean) {
        if (isActive()) return
        val t = trayAt(tray)
        val petg = t?.type.equals("PETG", true)
        hms.clear()
        printError = 0
        subtask = name
        gcodeFile = file
        startTime = System.currentTimeMillis() / 1000
        trayNow = tray
        // Deterministic but varied job length per file: 25 min .. 3 h, 0.2 mm layers.
        val h = abs(name.hashCode())
        jobTotalSeconds = (1500 + h % 9300).toDouble()
        totalLayers = 60 + h % 240
        jobSeconds = 0.0
        percent = 0
        layer = 0
        remainingMin = (jobTotalSeconds / 60).roundToInt()
        nozzleTarget = if (petg) 255.0 else 220.0
        bedTarget = if (petg) 70.0 else 55.0
        gcodeState = "PREPARE"
        pendingStages.clear()
        pendingStages += StageStep(13, 2)
        pendingStages += StageStep(2, 60) { bed >= bedTarget - 2 }
        if (leveling) pendingStages += StageStep(1, 6)
        if (vibration) pendingStages += StageStep(3, 5)
        pendingStages += StageStep(7, 60) { nozzle >= nozzleTarget - 3 }
        if (flow) pendingStages += StageStep(8, 4)
        pendingStages += StageStep(14, 2)
        onStagesDone = {
            gcodeState = "RUNNING"
            auxFan = 0
            chamberFan = 7
        }
        stage = pendingStages.first().id
    }

    private fun endJob(state: String, error: Long = 0) {
        gcodeState = state
        stage = -1
        pendingStages.clear()
        onStagesDone = null
        nozzleTarget = 0.0
        bedTarget = 0.0
        partFan = 0
        chamberFan = 0
        printError = error
        if (state == "FINISH") {
            percent = 100
            remainingMin = 0
            layer = totalLayers
        }
    }

    private fun trayAt(global: Int): SimTray? = if (global == 254) external else trays.getOrNull(global)

    private fun tick() {
        // Thermal model: first-order approach to target (or ambient).
        nozzle = approach(nozzle, nozzleTarget.coerceAtLeast(AMBIENT), if (nozzleTarget > nozzle) 0.22 else 0.08)
        bed = approach(bed, bedTarget.coerceAtLeast(AMBIENT), if (bedTarget > bed) 0.07 else 0.03)
        heatbreakFan = if (nozzle > 50) 15 else 0

        if (gcodeState == "PAUSE") return dirtyIfChanged()

        pendingStages.firstOrNull()?.let { step ->
            step.ticks--
            val done = step.until?.invoke() ?: (step.ticks <= 0)
            if (done || step.ticks <= -120) {
                pendingStages.removeFirst()
                val next = pendingStages.firstOrNull()
                stage = next?.id ?: if (gcodeState == "PREPARE") 0 else -1
                if (next == null) onStagesDone?.invoke().also { onStagesDone = null }
            }
            dirty = true
        }

        if (gcodeState == "RUNNING") {
            val speedFactor = when (speedLevel) { 1 -> 0.5; 3 -> 1.24; 4 -> 1.66; else -> 1.0 }
            val rate = jobTotalSeconds / REAL_JOB_SECONDS * speedFactor * (if (fast) 10 else 1)
            jobSeconds = (jobSeconds + rate).coerceAtMost(jobTotalSeconds)
            val oldPercent = percent
            percent = (jobSeconds / jobTotalSeconds * 100).toInt().coerceIn(0, 100)
            remainingMin = ((jobTotalSeconds - jobSeconds) / 60 / speedFactor).roundToInt()
            layer = ceil(jobSeconds / jobTotalSeconds * totalLayers).toInt().coerceIn(1, totalLayers)
            if (layer >= 2 && partFan == 0) partFan = 15
            if (percent / 10 != oldPercent / 10) trayAt(trayNow)?.let { if (it.remain > 0) it.remain-- }
            if (jobSeconds >= jobTotalSeconds) endJob("FINISH")
            dirty = true
        }
    }

    private var lastTemps = Pair(0.0, 0.0)
    private fun dirtyIfChanged() {
        if (lastTemps != nozzle to bed) dirty = true
        lastTemps = nozzle to bed
    }

    private fun approach(cur: Double, target: Double, k: Double): Double {
        val next = cur + (target - cur) * k
        val r = (next * 10).roundToInt() / 10.0
        return if (abs(r - target) < 0.3) target else r
    }

    // ---------------------------------------------------------------- reports

    private fun publishChanges(publish: (String) -> Unit) {
        dirtyIfChanged()
        if (!dirty && !fullPushPending) return
        dirty = false
        val full = statusJson()
        val keys = full.keys().asSequence().toList()
        val out = JSONObject()
        val sent = keys.associateWith { full.get(it).toString() }
        for (k in keys) if (fullPushPending || lastSent[k] != sent[k]) out.put(k, full.get(k))
        lastSent = sent
        val wasFull = fullPushPending
        fullPushPending = false
        if (out.length() == 0) return
        out.put("command", "push_status")
        out.put("msg", if (wasFull) 0 else 1)
        out.put("sequence_id", (seq++).toString())
        publish(JSONObject().put("print", out).toString())
    }

    private fun statusJson(): JSONObject = JSONObject().apply {
        put("gcode_state", gcodeState)
        put("stg_cur", stage)
        put("mc_percent", percent)
        put("mc_remaining_time", remainingMin)
        put("layer_num", layer)
        put("total_layer_num", totalLayers)
        put("subtask_name", subtask)
        put("gcode_file", gcodeFile)
        put("gcode_start_time", startTime.toString())
        put("nozzle_temper", nozzle)
        put("nozzle_target_temper", nozzleTarget)
        put("bed_temper", bed)
        put("bed_target_temper", bedTarget)
        put("chamber_temper", 5) // no chamber sensor: firmware reports a constant 5
        put("cooling_fan_speed", partFan.toString())
        put("big_fan1_speed", auxFan.toString())
        put("big_fan2_speed", chamberFan.toString())
        put("heatbreak_fan_speed", heatbreakFan.toString())
        put("spd_lvl", speedLevel)
        put("spd_mag", when (speedLevel) { 1 -> 50; 3 -> 124; 4 -> 166; else -> 100 })
        put("lights_report", JSONArray().put(JSONObject().put("node", "chamber_light").put("mode", if (light) "on" else "off")))
        put("print_error", printError)
        put("hms", JSONArray().apply { hms.forEach { (a, c) -> put(JSONObject().put("attr", a).put("code", c)) } })
        put("ams", JSONObject().apply {
            put("ams", JSONArray().put(JSONObject().apply {
                put("id", "0")
                put("humidity", "4")
                put("humidity_raw", "28")
                put("temp", "26.4")
                put("tray", JSONArray().apply { trays.forEachIndexed { i, t -> put(trayJson(t, i.toString())) } })
            }))
            put("ams_exist_bits", "1")
            put("tray_now", trayNow.toString())
        })
        put("vt_tray", trayJson(external, "254"))
        put("wifi_signal", "-47dBm")
        put("nozzle_diameter", "0.4")
        put("nozzle_type", "stainless_steel")
        put("sdcard", true)
        put("ipcam", JSONObject()
            .put("timelapse", if (timelapse) "enable" else "disable")
            .put("ipcam_record", if (recording) "enable" else "disable"))
    }

    private fun trayJson(t: SimTray, id: String) = JSONObject().apply {
        put("id", id)
        put("tray_type", t.type)
        put("tray_color", t.color)
        put("tray_sub_brands", t.sub)
        put("remain", t.remain)
        put("nozzle_temp_min", t.min.toString())
        put("nozzle_temp_max", t.max.toString())
        put("tray_info_idx", t.idx)
    }

    private fun versionReply(req: JSONObject) = JSONObject().put(
        "info",
        JSONObject()
            .put("command", "get_version")
            .put("sequence_id", req.optString("sequence_id"))
            .put("module", JSONArray()
                .put(JSONObject().put("name", "ota").put("sw_ver", "01.08.02.00").put("project_name", "C12"))
                .put(JSONObject().put("name", "mc").put("sw_ver", "00.00.30.71").put("project_name", "C12"))
                .put(JSONObject().put("name", "ams/0").put("sw_ver", "00.00.06.49"))),
    ).toString()

    private fun ack(key: String, req: JSONObject, ok: Boolean = true) = JSONObject().put(
        key,
        JSONObject()
            .put("command", req.optString("command"))
            .put("sequence_id", req.optString("sequence_id"))
            .put("result", if (ok) "success" else "failed")
            .put("reason", if (ok) "success" else "mqtt message verify failed"),
    ).toString()

    // ---------------------------------------------------------------- camera

    override fun cameraFrame(): Bitmap {
        if (cameraDown) throw IOException("Simulated camera outage")
        val (state, progress, colorHex, lightOn) = synchronized(lock) {
            listOf(gcodeState, (if (totalLayers > 0) layer.toFloat() / totalLayers else 0f), trayAt(trayNow)?.color ?: "FF6A13FF", light)
        }
        val w = 640
        val h = 360
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(Color.rgb(34, 36, 40))

        // Build plate in perspective
        paint.color = Color.rgb(70, 74, 80)
        c.drawPath(Path().apply {
            moveTo(140f, 230f); lineTo(500f, 230f); lineTo(600f, 340f); lineTo(40f, 340f); close()
        }, paint)

        // Part: grows with layers, in the loaded filament color
        val st = state as String
        val shown = if (st == "IDLE") 0f else progress as Float
        if (shown > 0f) {
            paint.color = parseColor(colorHex as String)
            val top = 290f - 150f * shown
            c.drawRect(270f, top, 370f, 290f, paint)
            paint.color = Color.argb(60, 0, 0, 0)
            c.drawRect(340f, top, 370f, 290f, paint)
        }

        // Toolhead sweeps while printing
        val t = System.currentTimeMillis() / 1000.0
        val headX = if (st == "RUNNING") 320f + 60f * sin(t * 2.4).toFloat() else 520f
        val headY = if (shown > 0f) 290f - 150f * shown - 70f else 90f
        paint.color = Color.rgb(200, 200, 205)
        c.drawRect(headX - 40f, headY, headX + 40f, headY + 60f, paint)
        paint.color = Color.rgb(150, 150, 155)
        c.drawRect(0f, headY + 18f, w.toFloat(), headY + 26f, paint) // gantry

        if (!(lightOn as Boolean)) c.drawColor(Color.argb(190, 0, 0, 0))

        paint.color = Color.WHITE
        paint.textSize = 18f
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        c.drawText("SIMULATED P1S  $time", 12f, 26f, paint)
        return bmp
    }

    private fun parseColor(rgba: String): Int =
        runCatching { Color.parseColor("#" + rgba.take(6)) }.getOrDefault(Color.LTGRAY)

    private companion object {
        const val TICK_MS = 1000L
        /** 0500_0500_0001_0007: unsigned command refused (real code, see HmsAlert.isCommandRejected). */
        val AUTH_HMS = 0x05000500L to 0x00010007L
        const val AMBIENT = 25.0
        /** Real seconds a job takes at Standard speed. */
        const val REAL_JOB_SECONDS = 180.0
    }
}
