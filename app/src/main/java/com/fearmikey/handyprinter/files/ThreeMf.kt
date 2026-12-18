package com.fearmikey.handyprinter.files

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile

/** A filament slot used by a sliced plate. [id] is 1-based as in the project. */
data class ProjectFilament(val id: Int, val type: String, val color: String, val usedGrams: Double)

data class ProjectPlate(
    val index: Int,
    val filaments: List<ProjectFilament>,
    val predictionSeconds: Int,
    val weightGrams: Double,
    val thumbnail: Bitmap?,
)

/**
 * What a sliced .3mf contains, read from `Metadata/slice_info.config` and the plate PNGs.
 * [sliced] is false for project files without plate G-code (`Metadata/plate_<n>.gcode`),
 * which the printer can't run until they are sliced.
 */
data class ProjectInfo(val plates: List<ProjectPlate>, val sliced: Boolean = true) {
    /** Highest filament id across the project; ams_mapping needs one entry per id. */
    val filamentCount get() = plates.flatMap { it.filaments }.maxOfOrNull { it.id } ?: 0
}

object ThreeMf {
    private const val MAX_SLICE_INFO_BYTES = 4 * 1024 * 1024
    private const val MAX_THUMB_PX = 1024
    private val PLATE_GCODE = Regex("Metadata/plate_\\d+\\.gcode")
    private val PLATE_GCODE_INDEX = Regex("Metadata/plate_(\\d+)\\.gcode")
    private const val MAX_PNG_BYTES = 4 * 1024 * 1024

    /**
     * The plate a running job prints: [hint] (from the report or from this app's own Print) when
     * the file has that plate, else the only sliced plate ([gcodePlates]), else the only plate in
     * slice_info. Null when it can't be told (several plates, no hint): better no picture than
     * the wrong one.
     */
    fun choosePlate(hint: Int?, gcodePlates: Set<Int>, slicePlates: List<Int>): Int? {
        val known = gcodePlates.ifEmpty { slicePlates.toSet() }
        if (hint != null && (known.isEmpty() || hint in known)) return hint
        if (hint != null) return null
        if (gcodePlates.size == 1) return gcodePlates.first()
        if (gcodePlates.isEmpty() && slicePlates.size == 1) return slicePlates.first()
        return null
    }

    /** The running job's plate in a project: thumbnail PNG bytes (for the disk cache) and weight. */
    class JobPlate(val plate: Int?, val png: ByteArray?, val weightGrams: Double?)

    fun readJobPlate(file: File, plateHint: Int?): JobPlate = ZipFile(file).use { zip ->
        val slice = zip.getEntry("Metadata/slice_info.config")?.let { e ->
            zip.getInputStream(e).use { parseSliceInfo(readLimited(it, MAX_SLICE_INFO_BYTES).toString(Charsets.UTF_8)) }
        }.orEmpty()
        val gcodePlates = zip.entries().asSequence()
            .mapNotNull { PLATE_GCODE_INDEX.matchEntire(it.name)?.groupValues?.get(1)?.toIntOrNull() }.toSet()
        val plate = choosePlate(plateHint, gcodePlates, slice.map { it.index })
            ?: return@use JobPlate(null, null, null)
        val png = zip.getEntry("Metadata/plate_$plate.png")?.let { e ->
            zip.getInputStream(e).use { readLimited(it, MAX_PNG_BYTES) }
        }
        JobPlate(plate, png, slice.firstOrNull { it.index == plate }?.weightGrams?.takeIf { it > 0 })
    }

    /** Decodes a cached plate PNG, downsampled like the print sheet's thumbnails. */
    fun decodeThumbnail(png: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(png, 0, png.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > MAX_THUMB_PX || bounds.outHeight / sample > MAX_THUMB_PX) sample *= 2
        return BitmapFactory.decodeByteArray(png, 0, png.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    // Files may come from the internet (shared in), so reads are bounded and thumbnails downsampled.
    fun read(file: File): ProjectInfo = ZipFile(file).use { zip ->
        val slice = zip.getEntry("Metadata/slice_info.config")
        val plates = if (slice != null) {
            zip.getInputStream(slice).use { parseSliceInfo(readLimited(it, MAX_SLICE_INFO_BYTES).toString(Charsets.UTF_8)) }
        } else emptyList()
        val withThumbs = plates.map { p -> p.copy(thumbnail = decodePng(zip, "Metadata/plate_${p.index}.png")) }
        val sliced = zip.entries().asSequence().any { PLATE_GCODE.matches(it.name) }
        // Unsliced or unusual project: offer plate 1 without filament info.
        ProjectInfo(
            withThumbs.ifEmpty { listOf(ProjectPlate(1, emptyList(), 0, 0.0, decodePng(zip, "Metadata/plate_1.png"))) },
            sliced,
        )
    }

    private fun decodePng(zip: ZipFile, name: String): Bitmap? {
        val entry = zip.getEntry(name) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > MAX_THUMB_PX || bounds.outHeight / sample > MAX_THUMB_PX) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun readLimited(input: InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > max) throw IOException("Project metadata is too large")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    internal fun parseSliceInfo(xml: String): List<ProjectPlate> {
        val parser = Xml.newPullParser()
        parser.setInput(xml.reader())
        val plates = mutableListOf<ProjectPlate>()
        var inPlate = false
        var index = 0
        var prediction = 0
        var weight = 0.0
        var filaments = mutableListOf<ProjectFilament>()
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "plate" -> {
                        inPlate = true; index = 0; prediction = 0; weight = 0.0; filaments = mutableListOf()
                    }
                    "metadata" -> if (inPlate) {
                        val key = parser.getAttributeValue(null, "key")
                        val value = parser.getAttributeValue(null, "value").orEmpty()
                        when (key) {
                            "index" -> index = value.toIntOrNull() ?: 0
                            "prediction" -> prediction = value.toIntOrNull() ?: 0
                            "weight" -> weight = value.toDoubleOrNull() ?: 0.0
                        }
                    }
                    "filament" -> if (inPlate) {
                        val id = parser.getAttributeValue(null, "id")?.toIntOrNull()
                        if (id != null) filaments += ProjectFilament(
                            id = id,
                            type = parser.getAttributeValue(null, "type").orEmpty(),
                            color = parser.getAttributeValue(null, "color").orEmpty(),
                            usedGrams = parser.getAttributeValue(null, "used_g")?.toDoubleOrNull() ?: 0.0,
                        )
                    }
                }
                XmlPullParser.END_TAG -> if (parser.name == "plate" && inPlate) {
                    inPlate = false
                    if (index > 0) plates += ProjectPlate(index, filaments.toList(), prediction, weight, null)
                }
            }
        }
        return plates
    }
}
