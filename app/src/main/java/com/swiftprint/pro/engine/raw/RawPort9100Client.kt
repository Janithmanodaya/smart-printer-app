package com.swiftprint.pro.engine.raw

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * High-Speed RAW Port 9100 TCP streaming transport for direct JetDirect / PDL-datastream printing.
 */
class RawPort9100Client {

    suspend fun streamFile(
        ipAddress: String,
        port: Int = 9100,
        file: File,
        connectTimeoutMs: Int = 6000,
        onProgress: (bytesSent: Long, totalBytes: Long, speedKbps: Int) -> Unit = { _, _, _ -> }
    ) = withContext(Dispatchers.IO) {
        val totalBytes = file.length().coerceAtLeast(1L)
        Socket().use { socket ->
            socket.tcpNoDelay = true
            socket.soTimeout = 30_000
            socket.connect(InetSocketAddress(ipAddress.trim(), port), connectTimeoutMs)

            BufferedOutputStream(socket.getOutputStream(), 32 * 1024).use { out ->
                FileInputStream(file).use { input ->
                    val buffer = ByteArray(16 * 1024)
                    var totalSent = 0L
                    val startTime = System.currentTimeMillis()
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        totalSent += read
                        val elapsedMs = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                        val kbps = ((totalSent * 1000L) / (elapsedMs * 1024L)).toInt()
                        onProgress(totalSent, totalBytes, kbps)
                    }
                    out.flush()
                }
            }
        }
    }
}

/**
 * Optional Android System PrintManager fallback for proprietary printer plugins.
 * Invokes [onPrintWritten] when Android writes the PDF to the print spooler so
 * page counts, cost, and revenue stay accurately tracked.
 */
object SystemPrintFallbackHelper {
    fun launchSystemPrint(
        context: Context,
        pdfFile: File,
        jobName: String,
        onPrintWritten: () -> Unit = {}
    ) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        var reported = false
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback?,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(jobName)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                    .build()
                callback?.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor?,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback?
            ) {
                if (destination == null) {
                    callback?.onWriteFailed("Missing print destination")
                    return
                }
                try {
                    FileInputStream(pdfFile).use { input ->
                        FileOutputStream(destination.fileDescriptor).use { output ->
                            input.copyTo(output)
                        }
                    }
                    callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    if (!reported) {
                        reported = true
                        onPrintWritten()
                    }
                } catch (e: Exception) {
                    callback?.onWriteFailed(e.message ?: "Failed writing PDF")
                }
            }
        }
        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
    }
}
