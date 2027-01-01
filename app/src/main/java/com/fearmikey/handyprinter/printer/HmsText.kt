package com.fearmikey.handyprinter.printer

import androidx.annotation.StringRes
import com.fearmikey.handyprinter.R
import java.util.Locale

/**
 * A plain-language description for an HMS alert or a `print_error` code.
 * [amsUnit] (0 = A) and [amsSlot] (0 = slot 1) are set for AMS codes that name a slot.
 */
data class ErrorDescription(
    @param:StringRes val textRes: Int,
    val amsUnit: Int? = null,
    val amsSlot: Int? = null,
)

/**
 * Short explanations for the most common P1/X1 HMS and print error codes, in our own words.
 * Only the meaning of each code was taken from public code lists; unknown codes return null and
 * the UI keeps showing just the code.
 *
 * Codes from the AMS (module 0x07) and AMS Lite (0x12) carry the unit index and, for slot alerts,
 * a part number whose low digit is the slot (0x20 + slot for filament, 0x60 + slot for overload...,
 * see [SLOT_PARTS]). Those are folded to unit 0 / slot 0 before the lookup, so one entry covers
 * every unit and slot.
 */
object HmsText {
    /** `HMS_AAAA_BBBB_CCCC_DDDD`, the form the printer screen and public code lists use. */
    fun hmsKey(attr: Long, code: Long): String = String.format(Locale.ROOT, "HMS_%04X_%04X_%04X_%04X",
        (attr shr 16) and 0xFFFF, attr and 0xFFFF, (code shr 16) and 0xFFFF, code and 0xFFFF,
    )

    /** `print_error` as `AAAA_BBBB`. */
    fun printErrorKey(error: Long): String = String.format(Locale.ROOT, "%04X_%04X", (error shr 16) and 0xFFFF, error and 0xFFFF)

    /** AMS unit letter: 0 = A, 1 = B, ... Ids that aren't a letter (AMS HT starts at 128) stay numbers, as before. */
    fun amsLetter(unit: Int): String = if (unit in 0..25) ('A' + unit).toString() else (unit + 1).toString()

    fun describe(alert: HmsAlert): ErrorDescription? = describeHms(alert.attr, alert.code)

    fun describeHms(attr: Long, code: Long): ErrorDescription? {
        val module = ((attr shr 24) and 0xFF).toInt()
        val isAms = module == MODULE_AMS || module == MODULE_AMS_LITE
        var unit: Int? = null
        var slot: Int? = null
        var a = attr and 0xFFFFFFFFL
        if (isAms) {
            unit = ((attr shr 16) and 0xFF).toInt().takeIf { it in 0..3 }
            a = a and 0xFF00FFFFL
            val part = ((attr shr 8) and 0xFF).toInt()
            val base = part and 0xF0
            if (base in SLOT_PARTS && part - base in 0..3) {
                // P1/X1 firmware sends 0x70 for feed problems in any slot, so it doesn't mean slot 1.
                slot = (part - base).takeIf { part != PART_FEED }
                a = (a and 0xFFFF00FFL) or (base.toLong() shl 8)
            }
        }
        val key = hmsKey(a, code and 0xFFFFFFFFL)
        val res = HMS[key] ?: HMS_BY_PREFIX.entries.firstOrNull { key.startsWith(it.key) }?.value ?: return null
        return ErrorDescription(res, unit, slot)
    }

    fun describePrintError(error: Long): ErrorDescription? {
        if (error == 0L) return null
        val module = ((error shr 24) and 0xFF).toInt()
        val isAms = module == MODULE_AMS || module == MODULE_AMS_LITE
        // 07xx / 12xx: xx is the AMS unit (FF = no particular unit); fold it away.
        val e = if (isAms) error and 0xFF00FFFFL else error and 0xFFFFFFFFL
        val res = PRINT_ERRORS[printErrorKey(e)] ?: return null
        return ErrorDescription(res)
    }

    private const val MODULE_AMS = 0x07
    private const val MODULE_AMS_LITE = 0x12

    private const val PART_FEED = 0x70

    /** AMS part numbers followed by the slot: slot motor, filament, RFID tag, overload, feeding. */
    private val SLOT_PARTS = setOf(0x10, 0x20, 0x30, 0x60, PART_FEED)

    /** Exact HMS codes (AMS ones folded to unit 0 / slot 0). */
    private val HMS: Map<String, Int> = buildMap {
        // Fans
        put("HMS_0300_0300_0001_0001", R.string.err_hotend_fan)
        put("HMS_0300_0300_0002_0002", R.string.err_hotend_fan)
        put("HMS_0300_1700_0001_0001", R.string.err_hotend_fan)
        put("HMS_0300_1700_0002_0002", R.string.err_hotend_fan)
        put("HMS_0300_0400_0002_0001", R.string.err_part_fan)
        // Extrusion
        put("HMS_0300_0900_0002_0002", R.string.err_extrusion)
        put("HMS_0300_0900_0002_0003", R.string.err_extrusion)
        put("HMS_0300_0900_0002_0004", R.string.err_extrusion)
        put("HMS_0300_0900_0002_0005", R.string.err_extrusion)
        put("HMS_0300_0900_0002_0007", R.string.err_extrusion)
        put("HMS_0300_1A00_0002_0001", R.string.err_nozzle_blob)
        put("HMS_0300_1A00_0002_0002", R.string.err_nozzle_clog)
        // Toolhead, motion, bed
        put("HMS_0300_1200_0002_0001", R.string.err_front_cover)
        put("HMS_0300_1000_0002_0001", R.string.err_belt_loose)
        put("HMS_0300_1100_0002_0001", R.string.err_belt_loose)
        put("HMS_0300_0D00_0002_0001", R.string.err_bed_leveling)
        put("HMS_0300_9600_0001_0001", R.string.err_door_open)
        // AI / lidar detections
        put("HMS_0C00_0300_0003_0006", R.string.err_waste_pileup)
        put("HMS_0C00_0300_0003_0007", R.string.err_first_layer)
        put("HMS_0C00_0300_0003_0008", R.string.err_spaghetti)
        put("HMS_0C00_0300_0003_001B", R.string.err_spaghetti)
        // AMS (unit 0, slot 0 after folding)
        for (m in listOf("0700", "1200")) {
            put("HMS_${m}_2000_0002_0001", R.string.err_runout_ams)
            put("HMS_${m}_2000_0002_0002", R.string.err_ams_slot_empty)
            put("HMS_${m}_2000_0002_0003", R.string.err_filament_broken)
            put("HMS_${m}_2000_0002_0004", R.string.err_filament_broken)
            put("HMS_${m}_2000_0002_0005", R.string.err_purge_timeout)
            put("HMS_${m}_2000_0003_0001", R.string.err_runout_purging)
            put("HMS_${m}_2000_0003_0002", R.string.err_runout_switched)
            put("HMS_${m}_0100_0002_0002", R.string.err_ams_motor_overload)
            put("HMS_${m}_1000_0001_0001", R.string.err_ams_motor_slip)
            put("HMS_${m}_1000_0002_0002", R.string.err_ams_overload)
            put("HMS_${m}_3000_0002_0002", R.string.err_ams_rfid)
            put("HMS_${m}_4500_0002_0002", R.string.err_cutter)
            put("HMS_${m}_4500_0002_0003", R.string.err_cutter)
            put("HMS_${m}_5000_0002_0001", R.string.err_ams_connection)
            put("HMS_${m}_7000_0002_0001", R.string.err_ams_retract)
        }
        put("HMS_0700_6000_0002_0001", R.string.err_ams_overload)
        put("HMS_0700_0100_0001_0001", R.string.err_ams_motor_slip)
        put("HMS_0700_2000_0002_0016", R.string.err_ams_motor_slip)
        // 0012 / 0024: the spool doesn't turn; 0017-0022, 0025: too much drag in the tubes.
        for (c in listOf("0012", "0017", "0018", "0019", "0020", "0021", "0022", "0024", "0025")) {
            put("HMS_0700_2000_0002_$c", R.string.err_ams_overload)
        }
        put("HMS_0700_2000_0002_0006", R.string.err_ams_tube)
        put("HMS_0700_2000_0002_000A", R.string.err_ams_buffer)
        put("HMS_0700_4000_0002_0004", R.string.err_ams_buffer)
        put("HMS_0700_2000_0002_0015", R.string.err_filament_broken)
        for (c in listOf("0001_0082", "0001_0083", "0001_0084", "0001_0085", "0002_0057")) {
            put("HMS_0700_2000_$c", R.string.err_ams_rfid)
        }
        put("HMS_0700_4000_0002_0003", R.string.err_ams_connection)
        put("HMS_0700_5000_0002_0002", R.string.err_ams_connection)
        put("HMS_0700_7000_0002_0002", R.string.err_ams_feed)
        put("HMS_0700_7000_0002_0003", R.string.err_extrusion)
        put("HMS_0700_7000_0002_0004", R.string.err_ams_retract)
        put("HMS_0700_7000_0002_0005", R.string.err_ams_feed)
        put("HMS_0700_7000_0002_0006", R.string.err_purge_timeout)
        put("HMS_0700_7000_0002_0008", R.string.err_ams_mapping)
        put("HMS_0700_2000_0002_0009", R.string.err_extrusion)
        put("HMS_1200_2000_0002_0006", R.string.err_extrusion)
        put("HMS_0700_2000_0002_0010", R.string.err_ams_feed)
        put("HMS_0700_2000_0002_0011", R.string.err_ams_retract)
        put("HMS_0700_7000_0002_0007", R.string.err_runout_ams)
        // Authorization control refused an unsigned LAN command (HmsAlert.isCommandRejected);
        // the app reports the refusal itself, and the monitor doesn't notify it.
        put("HMS_0500_0500_0001_0007", R.string.err_command_rejected)
    }

    /** Families where every code with this prefix means the same thing (heater/sensor faults). */
    private val HMS_BY_PREFIX: Map<String, Int> = mapOf(
        "HMS_0300_0100_0001_" to R.string.err_bed_temp,
        "HMS_0300_0200_0001_" to R.string.err_nozzle_temp,
        "HMS_0300_2000_0001_" to R.string.err_homing,
    )

    /** `print_error` codes (AMS ones folded to unit 00). */
    private val PRINT_ERRORS: Map<String, Int> = buildMap {
        put("0300_400C", R.string.err_cancelled)
        put("0500_400E", R.string.err_cancelled)
        put("0300_8001", R.string.err_paused_user)
        put("0300_8013", R.string.err_paused_user)
        put("0300_8000", R.string.err_paused_unknown)
        put("0300_8004", R.string.err_runout_spool)
        put("0300_8015", R.string.err_runout_spool)
        put("0300_4006", R.string.err_nozzle_clog)
        put("0300_8016", R.string.err_nozzle_clog)
        put("0300_8014", R.string.err_nozzle_blob)
        put("0300_8003", R.string.err_spaghetti)
        put("0C00_8002", R.string.err_spaghetti)
        put("0C00_C004", R.string.err_spaghetti)
        put("0300_8002", R.string.err_first_layer)
        put("0C00_8001", R.string.err_first_layer)
        put("0C00_C003", R.string.err_first_layer)
        put("0300_800A", R.string.err_waste_pileup)
        put("0C00_8005", R.string.err_waste_pileup)
        put("0C00_C006", R.string.err_waste_pileup)
        put("0300_8008", R.string.err_nozzle_temp)
        put("0300_8009", R.string.err_bed_temp)
        put("0300_4005", R.string.err_hotend_fan)
        put("0300_8010", R.string.err_hotend_fan)
        put("0300_8005", R.string.err_front_cover)
        put("0300_800F", R.string.err_door_open)
        put("0300_4000", R.string.err_homing)
        put("0300_4009", R.string.err_homing)
        put("0300_4002", R.string.err_bed_leveling)
        put("0300_800C", R.string.err_layer_shift)
        put("0300_8007", R.string.err_power_loss)
        put("0300_800D", R.string.err_part_loose)
        put("0300_8011", R.string.err_plate_mismatch)
        put("0C00_800A", R.string.err_plate_mismatch)
        put("0300_800E", R.string.err_file_missing)
        put("0500_8013", R.string.err_file_missing)
        put("0500_4003", R.string.err_file_unreadable)
        put("0500_4004", R.string.err_busy)
        put("0500_400C", R.string.err_no_storage)
        put("0500_4006", R.string.err_storage_full)
        put("0500_4015", R.string.err_storage_full)
        put("0300_4008", R.string.err_ams_feed)
        // AMS / AMS Lite, unit folded to 00
        for (m in listOf("0700", "1200")) {
            put("${m}_8011", R.string.err_runout_ams)
            put("${m}_8005", R.string.err_ams_feed)
            put("${m}_8006", R.string.err_ams_feed)
            put("${m}_8003", R.string.err_ams_retract)
            put("${m}_8004", R.string.err_ams_retract)
            put("${m}_8015", R.string.err_ams_retract)
            put("${m}_8007", R.string.err_extrusion)
            put("${m}_8016", R.string.err_extrusion)
            put("${m}_8010", R.string.err_ams_motor_overload)
            put("${m}_8013", R.string.err_purge_timeout)
            put("${m}_8001", R.string.err_cutter)
            put("${m}_8002", R.string.err_cutter)
            put("${m}_8012", R.string.err_ams_mapping)
        }
        put("0700_800A", R.string.err_ams_tube)
        put("0700_801B", R.string.err_ams_connection)
        put("0700_801C", R.string.err_ams_connection)
        put("0700_C008", R.string.err_ams_connection)
        put("0300_800B", R.string.err_cutter)
    }
}
