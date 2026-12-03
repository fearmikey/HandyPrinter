package com.fearmikey.handyprinter.files

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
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

/** What a sliced .3mf contains, read from `Metadata/slice_info.config` and the plate PNGs. */
data class ProjectInfo(val plates: List<ProjectPlate>) {
    /** Highest filament id across the project; ams_mapping needs one entry per id. */
    val filamentCount get() = plates.flatMap { it.filaments }.maxOfOrNull { it.id } ?: 0
}

object ThreeMf {
    fun read(file: File): ProjectInfo = ZipFile(file).use { zip ->
        val slice = zip.getEntry("Metadata/slice_info.config")
        val plates = if (slice != null) {
            zip.getInputStream(slice).use { parseSliceInfo(it.readBytes().toString(Charsets.UTF_8)) }
        } else emptyList()
        val withThumbs = plates.map { p ->
            val entry = zip.getEntry("Metadata/plate_${p.index}.png")
            val bmp = entry?.let { e -> zip.getInputStream(e).use { BitmapFactory.decodeStream(it) } }
            p.copy(thumbnail = bmp)
        }
        // Unsliced or unusual project: offer plate 1 without filament info.
        ProjectInfo(withThumbs.ifEmpty {
            val bmp = zip.getEntry("Metadata/plate_1.png")?.let { e -> zip.getInputStream(e).use { BitmapFactory.decodeStream(it) } }
            listOf(ProjectPlate(1, emptyList(), 0, 0.0, bmp))
        })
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
