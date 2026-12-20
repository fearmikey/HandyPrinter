package com.fearmikey.handyprinter.printer

import androidx.annotation.StringRes
import com.fearmikey.handyprinter.R

enum class GcodeState(@param:StringRes val labelRes: Int) {
    IDLE(R.string.gcode_state_idle),
    PREPARE(R.string.gcode_state_prepare),
    SLICING(R.string.gcode_state_slicing),
    RUNNING(R.string.gcode_state_running),
    PAUSE(R.string.gcode_state_pause),
    FINISH(R.string.gcode_state_finish),
    FAILED(R.string.gcode_state_failed),
    UNKNOWN(R.string.gcode_state_unknown);

    val isActive get() = this == PREPARE || this == RUNNING || this == PAUSE || this == SLICING

    companion object {
        fun parse(s: String?): GcodeState =
            entries.firstOrNull { it.name.equals(s, ignoreCase = true) } ?: if (s.isNullOrBlank()) IDLE else UNKNOWN
    }
}

enum class SpeedLevel(val level: Int, @param:StringRes val labelRes: Int, val percent: Int) {
    SILENT(1, R.string.speed_silent, 50),
    STANDARD(2, R.string.speed_standard, 100),
    SPORT(3, R.string.speed_sport, 124),
    LUDICROUS(4, R.string.speed_ludicrous, 166);

    companion object {
        fun of(level: Int) = entries.firstOrNull { it.level == level } ?: STANDARD
    }
}

data class Tray(
    val amsId: Int,
    val trayId: Int,
    val type: String,
    /** RRGGBBAA */
    val color: String,
    val subBrand: String,
    /** 0..100, or -1 when unknown (no RFID). */
    val remain: Int,
    val nozzleTempMin: Int,
    val nozzleTempMax: Int,
    val infoIdx: String,
) {
    val isEmpty get() = type.isBlank()
    /** Global tray index used by the printer (`tray_now`, `ams_change_filament` target). */
    val globalIndex get() = if (amsId == EXTERNAL_AMS_ID) EXTERNAL_TRAY_INDEX else amsId * 4 + trayId

    companion object {
        const val EXTERNAL_AMS_ID = 255
        const val EXTERNAL_TRAY_INDEX = 254
    }
}

data class AmsUnit(
    val id: Int,
    /** Relative humidity in percent when the firmware reports it, else null. */
    val humidityPercent: Int?,
    /** 1..5 humidity level reported by older firmware. */
    val humidityLevel: Int?,
    val temperature: Float?,
    val trays: List<Tray>,
)

data class AmsState(
    val units: List<AmsUnit> = emptyList(),
    /** Global index of the loaded tray, 254 = external spool, 255/null = none. */
    val trayNow: Int? = null,
    val external: Tray? = null,
)

data class HmsAlert(val attr: Long, val code: Long) {
    /** Formatted like the printer screen / wiki: AAAA_BBBB_CCCC_DDDD. */
    val formatted: String
        get() = "%04X_%04X_%04X_%04X".format(
            (attr shr 16) and 0xFFFF, attr and 0xFFFF, (code shr 16) and 0xFFFF, code and 0xFFFF,
        )

    /** 1 = fatal, 2 = serious, 3 = common, 4 = info. */
    val severityLevel: Int get() = (code shr 16).toInt()

    @get:StringRes
    val severityRes: Int
        get() = when (severityLevel) {
            1 -> R.string.hms_severity_fatal
            2 -> R.string.hms_severity_serious
            3 -> R.string.hms_severity_common
            4 -> R.string.hms_severity_info
            else -> R.string.hms_severity_notice
        }

    @get:StringRes
    val moduleRes: Int
        get() = when (((attr shr 24) and 0xFF).toInt()) {
            0x03 -> R.string.hms_module_motion
            0x05 -> R.string.hms_module_mainboard
            0x07 -> R.string.hms_module_ams
            0x08 -> R.string.hms_module_toolhead
            0x0C -> R.string.hms_module_camera
            0x12 -> R.string.hms_module_ams_lite
            else -> R.string.hms_module_system
        }

    /**
     * 0500_0500_0001_0007: firmware with "authorization control" refused an unsigned LAN command.
     * Only LAN Only mode + Developer mode on the printer lets third-party clients control it.
     */
    val isCommandRejected: Boolean
        get() = attr == 0x05000500L && code == 0x00010007L
}

data class Nozzle(val index: Int, val temp: Float, val target: Float)

data class PrinterState(
    val gcodeState: GcodeState = GcodeState.IDLE,
    val stageId: Int = -1,
    val progress: Int = 0,
    val remainingMinutes: Int = 0,
    val layer: Int = 0,
    val totalLayers: Int = 0,
    val taskName: String = "",
    val gcodeFile: String = "",
    val nozzleTemp: Float = 0f,
    val nozzleTarget: Float = 0f,
    /** Extra nozzles on multi-extruder printers (index 0 mirrors nozzleTemp). */
    val nozzles: List<Nozzle> = emptyList(),
    val bedTemp: Float = 0f,
    val bedTarget: Float = 0f,
    val chamberTemp: Float? = null,
    val chamberTarget: Float? = null,
    /** Percent, 0..100 */
    val partFan: Int = 0,
    val auxFan: Int = 0,
    val chamberFan: Int = 0,
    val heatbreakFan: Int = 0,
    val speed: SpeedLevel = SpeedLevel.STANDARD,
    val chamberLight: Boolean? = null,
    val printError: Long = 0,
    val hms: List<HmsAlert> = emptyList(),
    val ams: AmsState = AmsState(),
    val wifiSignal: String = "",
    val nozzleDiameter: String = "",
    val nozzleType: String = "",
    val sdCard: Boolean? = null,
    val timelapse: Boolean? = null,
    val recording: Boolean? = null,
    val firmware: String = "",
    val reportedModel: String = "",
    val hasReport: Boolean = false,
    /**
     * Identifies the current job across reports: `subtask_id`, else `gcode_start_time`, else the
     * task name (P1 firmware sends "0" ids for LAN prints). Used to de-duplicate notifications.
     */
    val jobKey: String = "",
) {
    /** The printer reported the "cancelled by user" print error (what P1/X1 send after Stop). */
    val isUserCancel: Boolean get() = printError == PRINT_ERROR_CANCELLED
    /** Label of the current print stage, or null for unknown ids. */
    @get:StringRes
    val stageLabelRes: Int? get() = STAGES[stageId]
    val printErrorFormatted: String?
        get() = if (printError == 0L) null
        else "%04X_%04X".format((printError shr 16) and 0xFFFF, printError and 0xFFFF)

    companion object {
        /** `print_error` 0x0300400C: "the task was cancelled". */
        const val PRINT_ERROR_CANCELLED = 0x0300400CL

        /** Stage id (`stg_cur`) to label; 12 and 18 are both micro lidar calibration. */
        val STAGES: Map<Int, Int> = mapOf(
            0 to R.string.stage_0,
            1 to R.string.stage_1,
            2 to R.string.stage_2,
            3 to R.string.stage_3,
            4 to R.string.stage_4,
            5 to R.string.stage_5,
            6 to R.string.stage_6,
            7 to R.string.stage_7,
            8 to R.string.stage_8,
            9 to R.string.stage_9,
            10 to R.string.stage_10,
            11 to R.string.stage_11,
            12 to R.string.stage_12,
            13 to R.string.stage_13,
            14 to R.string.stage_14,
            15 to R.string.stage_15,
            16 to R.string.stage_16,
            17 to R.string.stage_17,
            18 to R.string.stage_12,
            19 to R.string.stage_19,
            20 to R.string.stage_20,
            21 to R.string.stage_21,
            22 to R.string.stage_22,
            23 to R.string.stage_23,
            24 to R.string.stage_24,
            25 to R.string.stage_25,
            26 to R.string.stage_26,
            27 to R.string.stage_27,
            28 to R.string.stage_28,
            29 to R.string.stage_29,
            30 to R.string.stage_30,
            31 to R.string.stage_31,
            32 to R.string.stage_32,
            33 to R.string.stage_33,
            34 to R.string.stage_34,
            35 to R.string.stage_35,
        )
    }
}
