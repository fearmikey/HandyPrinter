package com.fearmikey.handyprinter.net

import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream

/** The printer's file storage: [FtpsClient] on real printers, in-memory on the debug simulator. */
interface PrinterStorage : Closeable {
    fun list(dir: String): List<RemoteFile>
    fun download(path: String, out: OutputStream, onProgress: (Long) -> Unit = {})
    fun upload(path: String, input: InputStream, onProgress: (Long) -> Unit = {})
    fun delete(path: String)
}
