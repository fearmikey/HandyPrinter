package com.fearmikey.handyprinter.printer

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/** JSON payloads for `device/<serial>/request`, per the community-documented LAN protocol. */
object PrinterCommands {
    private val seq = AtomicLong(1)
    private fun nextSeq() = seq.getAndIncrement().toString()

    private fun wrap(key: String, body: JSONObject): String =
        JSONObject().put(key, body.put("sequence_id", nextSeq())).toString()

    private fun print(command: String, build: JSONObject.() -> Unit = {}) =
        wrap("print", JSONObject().put("command", command).apply(build))

    fun pushAll() = wrap(
        "pushing",
        JSONObject().put("command", "pushall").put("version", 1).put("push_target", 1),
    )

    fun getVersion() = wrap("info", JSONObject().put("command", "get_version"))

    fun pause() = print("pause")
    fun resume() = print("resume")
    fun stop() = print("stop")

    fun speed(level: SpeedLevel) = print("print_speed") { put("param", level.level.toString()) }

    fun gcode(lines: String) = print("gcode_line") {
        put("param", if (lines.endsWith("\n")) lines else "$lines\n")
    }

    fun chamberLight(on: Boolean) = wrap(
        "system",
        JSONObject()
            .put("command", "ledctrl")
            .put("led_node", "chamber_light")
            .put("led_mode", if (on) "on" else "off")
            .put("led_on_time", 500)
            .put("led_off_time", 500)
            .put("loop_times", 0)
            .put("interval_time", 0),
    )

    fun nozzleTemp(celsius: Int) = gcode("M104 S$celsius")
    fun bedTemp(celsius: Int) = gcode("M140 S$celsius")
    fun chamberTemp(celsius: Int) = gcode("M141 S$celsius")

    /** fan: 1 = part cooling, 2 = auxiliary, 3 = chamber. */
    fun fan(fan: Int, percent: Int) = gcode("M106 P$fan S${(percent.coerceIn(0, 100) * 255 + 50) / 100}")

    fun home() = gcode("G28")

    fun jog(axis: Char, distanceMm: Float, feed: Int) =
        gcode("M211 S\nM211 X1 Y1 Z1\nG91\nG1 $axis${"%.1f".format(java.util.Locale.US, distanceMm)} F$feed\nG90\nM211 R")

    fun extrude(mm: Int) = gcode("M83\nG1 E$mm F300")

    /** Loads the given global tray (ams * 4 + tray, or 254 for the external spool). */
    fun loadFilament(globalTray: Int, nozzleTemp: Int) = print("ams_change_filament") {
        put("target", globalTray)
        put("curr_temp", nozzleTemp)
        put("tar_temp", nozzleTemp)
    }

    fun unloadFilament(nozzleTemp: Int) = print("ams_change_filament") {
        put("target", 255)
        put("curr_temp", nozzleTemp)
        put("tar_temp", nozzleTemp)
    }

    fun setFilament(tray: Tray, type: String, colorRgba: String, minTemp: Int, maxTemp: Int, infoIdx: String) =
        print("ams_filament_setting") {
            put("ams_id", tray.amsId)
            put("tray_id", if (tray.amsId == Tray.EXTERNAL_AMS_ID) Tray.EXTERNAL_TRAY_INDEX else tray.trayId)
            put("tray_info_idx", infoIdx)
            put("tray_color", colorRgba)
            put("nozzle_temp_min", minTemp)
            put("nozzle_temp_max", maxTemp)
            put("tray_type", type)
        }

    /**
     * Starts printing a file already on the printer's storage. [path] is absolute, e.g.
     * `/cache/benchy.3mf`; [plate] is the plate number inside the 3MF.
     */
    fun startProjectPrint(
        path: String,
        plate: Int,
        useAms: Boolean,
        amsMapping: List<Int>,
        bedLeveling: Boolean,
        flowCalibration: Boolean,
        vibrationCalibration: Boolean,
        timelapse: Boolean,
    ) = print("project_file") {
        val name = path.substringAfterLast('/')
        put("param", "Metadata/plate_$plate.gcode")
        put("url", "ftp://$path")
        put("file", name)
        put("subtask_name", name.substringBeforeLast('.'))
        put("project_id", "0")
        put("profile_id", "0")
        put("task_id", "0")
        put("subtask_id", "0")
        put("md5", "")
        put("bed_type", "auto")
        put("timelapse", timelapse)
        put("bed_leveling", bedLeveling)
        put("bed_levelling", bedLeveling)
        put("flow_cali", flowCalibration)
        put("vibration_cali", vibrationCalibration)
        put("layer_inspect", true)
        put("use_ams", useAms)
        put("ams_mapping", JSONArray(amsMapping))
    }

    /** Prints a plain .gcode file from storage. */
    fun startGcodePrint(path: String) = print("gcode_file") { put("param", path) }

    fun calibration(bedLeveling: Boolean, vibration: Boolean, motorNoise: Boolean) = print("calibration") {
        var option = 0
        if (bedLeveling) option = option or (1 shl 1)
        if (vibration) option = option or (1 shl 2)
        if (motorNoise) option = option or (1 shl 3)
        put("option", option)
    }

    fun timelapse(enable: Boolean) = wrap(
        "camera",
        JSONObject().put("command", "ipcam_timelapse").put("control", if (enable) "enable" else "disable"),
    )

    fun recording(enable: Boolean) = wrap(
        "camera",
        JSONObject().put("command", "ipcam_record_set").put("control", if (enable) "enable" else "disable"),
    )
}
