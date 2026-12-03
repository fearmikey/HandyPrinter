package com.fearmikey.handyprinter.data

import androidx.annotation.StringRes
import com.fearmikey.handyprinter.R
import org.json.JSONObject

enum class CameraKind { RTSPS, JPEG, NONE }

/** How the user wants the camera handled; AUTO picks by model. */
enum class CameraMode(@param:StringRes val labelRes: Int) {
    AUTO(R.string.camera_mode_auto),
    RTSPS(R.string.camera_mode_rtsps),
    JPEG(R.string.camera_mode_jpeg),
    OFF(R.string.camera_mode_off),
}

/**
 * Known printer models by the model code they announce over SSDP / report in `get_version`.
 * Feature flags drive which controls the UI shows.
 */
enum class PrinterModel(
    val displayName: String,
    val codes: Set<String>,
    val camera: CameraKind,
    val enclosed: Boolean,
    val chamberSensor: Boolean,
    /** Highest nozzle / bed target the printer accepts (published specs), in °C. */
    val maxNozzle: Int,
    val maxBed: Int,
) {
    X1C("X1 Carbon", setOf("BL-P001", "3DPrinter-X1-Carbon"), CameraKind.RTSPS, true, true, 300, 110),
    X1("X1", setOf("BL-P002", "3DPrinter-X1"), CameraKind.RTSPS, true, true, 300, 110),
    X1E("X1E", setOf("C13"), CameraKind.RTSPS, true, true, 320, 120),
    P1P("P1P", setOf("C11"), CameraKind.JPEG, false, false, 300, 100),
    P1S("P1S", setOf("C12"), CameraKind.JPEG, true, false, 300, 100),
    A1_MINI("A1 mini", setOf("N1"), CameraKind.JPEG, false, false, 300, 80),
    A1("A1", setOf("N2S"), CameraKind.JPEG, false, false, 300, 100),
    H2D("H2D", setOf("O1D"), CameraKind.RTSPS, true, true, 350, 120),
    // Unknown: the widest preset range, so nothing valid is blocked.
    UNKNOWN("Unknown model", emptySet(), CameraKind.JPEG, true, false, 300, 120);

    companion object {
        fun fromCode(code: String?): PrinterModel =
            entries.firstOrNull { m -> m.codes.any { it.equals(code, ignoreCase = true) } } ?: UNKNOWN

        /** Serial number prefixes, used when the model code is not known yet. */
        fun fromSerial(serial: String): PrinterModel = when {
            serial.startsWith("00M") -> X1C
            serial.startsWith("00W") -> X1
            serial.startsWith("03W") -> X1E
            serial.startsWith("01S") -> P1P
            serial.startsWith("01P") -> P1S
            serial.startsWith("030") -> A1_MINI
            serial.startsWith("039") -> A1
            serial.startsWith("094") -> H2D
            else -> UNKNOWN
        }
    }
}

data class PrinterConfig(
    val id: String,
    val name: String,
    val host: String,
    val serial: String,
    val accessCode: String,
    val modelCode: String = "",
    val cameraMode: CameraMode = CameraMode.AUTO,
    /** SHA-256 of the printer's TLS certificate, pinned on first successful login. */
    val certFingerprint: String? = null,
) {
    val model: PrinterModel
        get() = PrinterModel.fromCode(modelCode).takeIf { it != PrinterModel.UNKNOWN }
            ?: PrinterModel.fromSerial(serial)

    val cameraKind: CameraKind
        get() = when (cameraMode) {
            CameraMode.AUTO -> model.camera
            CameraMode.RTSPS -> CameraKind.RTSPS
            CameraMode.JPEG -> CameraKind.JPEG
            CameraMode.OFF -> CameraKind.NONE
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("host", host)
        put("serial", serial)
        put("accessCode", accessCode)
        put("modelCode", modelCode)
        put("cameraMode", cameraMode.name)
        certFingerprint?.let { put("certFingerprint", it) }
    }

    companion object {
        fun fromJson(o: JSONObject) = PrinterConfig(
            id = o.getString("id"),
            name = o.optString("name"),
            host = o.optString("host"),
            serial = o.optString("serial"),
            accessCode = o.optString("accessCode"),
            modelCode = o.optString("modelCode"),
            cameraMode = runCatching { CameraMode.valueOf(o.optString("cameraMode")) }
                .getOrDefault(CameraMode.AUTO),
            certFingerprint = o.optString("certFingerprint").ifBlank { null },
        )
    }
}
