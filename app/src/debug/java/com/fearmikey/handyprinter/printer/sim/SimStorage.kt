package com.fearmikey.handyprinter.printer.sim

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.fearmikey.handyprinter.net.FtpException
import com.fearmikey.handyprinter.net.PrinterStorage
import com.fearmikey.handyprinter.net.RemoteFile
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Debug-only in-memory printer storage, seeded with sliced projects (generated here: slice_info
 * and plate thumbnails, so the print dialog has real data), a G-code file and a timelapse.
 * Transfers are throttled a little so progress UI is visible.
 */
internal class SimStorage : PrinterStorage {
    private class Entry(val bytes: ByteArray, val modified: String)

    private val files = sortedMapOf<String, Entry>()
    private val dirs = mutableSetOf("/", "/cache", "/model", "/timelapse")

    init {
        put("/cache/Calibration_Cube.3mf", project(listOf(Plate(1, 2580, 12.4, listOf(Fil(1, "PLA", "#FF6A13", 12.4))))), "Nov 30 14:12")
        put(
            "/cache/Phone_Stand_2_colors.3mf",
            project(listOf(
                Plate(1, 7340, 41.8, listOf(Fil(1, "PLA", "#101010", 35.2), Fil(2, "PLA", "#F26A1B", 6.6))),
                Plate(2, 2210, 9.1, listOf(Fil(3, "PETG", "#FFFFFF", 9.1))),
            )),
            "Dec 01 09:40",
        )
        put("/model/Cable_Clip.gcode", "; simulated G-code\nG28\nM104 S220\nM140 S55\n".repeat(200).toByteArray(), "Nov 21 18:03")
        put("/timelapse/video_2026-11-28_19-04-12.mp4", ByteArray(1_500_000), "Nov 28 21:47")
    }

    private fun put(path: String, bytes: ByteArray, modified: String) {
        files[path] = Entry(bytes, modified)
    }

    override fun list(dir: String): List<RemoteFile> = synchronized(this) {
        val d = norm(dir)
        if (d !in dirs) throw FtpException(550, "550 No such directory")
        val base = d.trimEnd('/')
        val subdirs = dirs.filter { it != "/" && parent(it) == d }
            .map { RemoteFile(it.substringAfterLast('/'), it, true, 0, "Jan 01 00:00") }
        val here = files.filterKeys { parent(it) == d }
            .map { (p, e) -> RemoteFile(p.substringAfterLast('/'), "$base/${p.substringAfterLast('/')}", false, e.bytes.size.toLong(), e.modified) }
        (subdirs + here).sortedWith(compareByDescending<RemoteFile> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    override fun download(path: String, out: OutputStream, onProgress: (Long) -> Unit) {
        val bytes = synchronized(this) { files[norm(path)]?.bytes } ?: throw FtpException(550, "550 File not found")
        var done = 0
        while (done < bytes.size) {
            val n = minOf(CHUNK, bytes.size - done)
            out.write(bytes, done, n)
            done += n
            onProgress(done.toLong())
            Thread.sleep(15)
        }
        out.flush()
    }

    override fun upload(path: String, input: InputStream, onProgress: (Long) -> Unit) {
        val buf = ByteArrayOutputStream()
        val chunk = ByteArray(CHUNK)
        var total = 0L
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            buf.write(chunk, 0, n)
            total += n
            onProgress(total)
            Thread.sleep(15)
        }
        synchronized(this) {
            val p = norm(path)
            dirs += parent(p)
            put(p, buf.toByteArray(), SimpleDateFormat("MMM dd HH:mm", Locale.US).format(Date()))
        }
    }

    override fun delete(path: String) = synchronized(this) {
        if (files.remove(norm(path)) == null) throw FtpException(550, "550 File not found")
    }

    override fun close() = Unit

    // Transfers here are short loops that call onProgress per chunk; the cancellable wrappers
    // (uploadCancellable / downloadCancellable) stop them from that callback.
    override fun abort() = Unit

    private fun norm(p: String) = ("/" + p.trim('/')).let { if (it.length > 1) it.trimEnd('/') else it }
    private fun parent(p: String) = p.substringBeforeLast('/').ifEmpty { "/" }

    // ---------------------------------------------------------------- 3MF generation

    private data class Fil(val id: Int, val type: String, val color: String, val grams: Double)
    private data class Plate(val index: Int, val seconds: Int, val grams: Double, val filaments: List<Fil>)

    private fun project(plates: List<Plate>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun entry(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
            entry(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="model" ContentType="application/vnd.ms-package.3dmanufacturing-3dmodel+xml"/><Default Extension="png" ContentType="image/png"/></Types>""".toByteArray(),
            )
            val xml = buildString {
                append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n').append("<config>\n")
                plates.forEach { p ->
                    append("  <plate>\n")
                    append("""    <metadata key="index" value="${p.index}"/>""").append('\n')
                    append("""    <metadata key="prediction" value="${p.seconds}"/>""").append('\n')
                    append("""    <metadata key="weight" value="${p.grams}"/>""").append('\n')
                    p.filaments.forEach { f ->
                        append("""    <filament id="${f.id}" type="${f.type}" color="${f.color}" used_m="${f.grams / 3}" used_g="${f.grams}"/>""").append('\n')
                    }
                    append("  </plate>\n")
                }
                append("</config>\n")
            }
            entry("Metadata/slice_info.config", xml.toByteArray())
            plates.forEach { p ->
                entry("Metadata/plate_${p.index}.png", thumbnail(p.filaments.map { it.color }))
                entry("Metadata/plate_${p.index}.gcode", "; simulated plate ${p.index}\n".toByteArray())
            }
        }
        return out.toByteArray()
    }

    /** A simple isometric-ish block per filament color, like a slicer plate preview. */
    private fun thumbnail(colors: List<String>): ByteArray {
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val n = colors.size.coerceAtLeast(1)
        colors.forEachIndexed { i, hex ->
            paint.color = runCatching { Color.parseColor(hex) }.getOrDefault(Color.GRAY)
            val w = 160f / n
            val left = 48f + i * w
            c.drawRect(left, 70f + i * 20f, left + w - 6f, 200f, paint)
        }
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private companion object {
        const val CHUNK = 32 * 1024
    }
}
