package com.fearmikey.handyprinter.printer

enum class GcodeState(val label: String) {
    IDLE("Idle"),
    PREPARE("Preparing"),
    SLICING("Slicing"),
    RUNNING("Printing"),
    PAUSE("Paused"),
    FINISH("Finished"),
    FAILED("Failed"),
    UNKNOWN("Unknown");

    val isActive get() = this == PREPARE || this == RUNNING || this == PAUSE || this == SLICING

    companion object {
        fun parse(s: String?): GcodeState =
            entries.firstOrNull { it.name.equals(s, ignoreCase = true) } ?: if (s.isNullOrBlank()) IDLE else UNKNOWN
    }
}

enum class SpeedLevel(val level: Int, val label: String, val percent: Int) {
    SILENT(1, "Silent", 50),
    STANDARD(2, "Standard", 100),
    SPORT(3, "Sport", 124),
    LUDICROUS(4, "Ludicrous", 166);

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

    val severity: String
        get() = when ((code shr 16).toInt()) {
            1 -> "Fatal"
            2 -> "Serious"
            3 -> "Common"
            4 -> "Info"
            else -> "Notice"
        }

    val module: String
        get() = when (((attr shr 24) and 0xFF).toInt()) {
            0x03 -> "Motion controller"
            0x05 -> "Mainboard"
            0x07 -> "AMS"
            0x08 -> "Toolhead"
            0x0C -> "Camera / sensors"
            0x12 -> "AMS Lite"
            else -> "System"
        }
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
) {
    val stageLabel: String? get() = STAGES[stageId]
    val printErrorFormatted: String?
        get() = if (printError == 0L) null
        else "%04X_%04X".format((printError shr 16) and 0xFFFF, printError and 0xFFFF)

    companion object {
        val STAGES = mapOf(
            0 to "Printing",
            1 to "Auto bed leveling",
            2 to "Heatbed preheating",
            3 to "Vibration compensation",
            4 to "Changing filament",
            5 to "M400 pause",
            6 to "Paused: filament runout",
            7 to "Heating hotend",
            8 to "Calibrating extrusion",
            9 to "Scanning bed surface",
            10 to "Inspecting first layer",
            11 to "Identifying build plate",
            12 to "Calibrating micro lidar",
            13 to "Homing toolhead",
            14 to "Cleaning nozzle tip",
            15 to "Checking extruder temperature",
            16 to "Paused by user",
            17 to "Paused: front cover falling",
            18 to "Calibrating micro lidar",
            19 to "Calibrating extrusion flow",
            20 to "Paused: nozzle temperature malfunction",
            21 to "Paused: heatbed temperature malfunction",
            22 to "Unloading filament",
            23 to "Paused: skipped step",
            24 to "Loading filament",
            25 to "Calibrating motor noise",
            26 to "Paused: AMS lost",
            27 to "Paused: low heatbreak fan speed",
            28 to "Paused: chamber temperature control error",
            29 to "Cooling chamber",
            30 to "Paused by G-code",
            31 to "Motor noise showoff",
            32 to "Paused: nozzle filament covered",
            33 to "Paused: cutter error",
            34 to "Paused: first layer error",
            35 to "Paused: nozzle clog",
        )
    }
}
