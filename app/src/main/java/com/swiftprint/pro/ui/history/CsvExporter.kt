package com.swiftprint.pro.ui.history

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.swiftprint.pro.data.db.ErrorLogEntity
import com.swiftprint.pro.data.db.PrintHistoryEntity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CsvExporter {

    fun exportErrorLogsAndShare(context: Context, logs: List<ErrorLogEntity>): Boolean {
        return try {
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val exportFile = File(context.cacheDir, "SwiftPrintPro_ErrorLog_$timestamp.txt")
            val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

            val sb = StringBuilder()
            sb.appendLine("SwiftPrint Pro — Diagnostic & Error Log")
            sb.appendLine("Entries: ${logs.size}")
            sb.appendLine("====================================================")
            logs.forEach { e ->
                sb.appendLine("[${dateFmt.format(Date(e.timestamp))}] [${e.severity}] [${e.category}] ${e.title}")
                if (e.printerName.isNotBlank() || e.documentName.isNotBlank()) {
                    sb.appendLine("  Printer: ${e.printerName.ifBlank { "-" }} | Doc: ${e.documentName.ifBlank { "-" }}")
                }
                sb.appendLine("  Details: ${e.details}")
                sb.appendLine()
            }
            exportFile.writeText(sb.toString(), Charsets.UTF_8)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                exportFile
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "SwiftPrint Pro Error Log")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Share Error Log").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun exportHistoryAndShare(context: Context, entries: List<PrintHistoryEntity>): Boolean {
        return try {
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val exportFile = File(context.cacheDir, "SwiftPrintPro_Audit_$timestamp.csv")
            val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

            val sb = StringBuilder()
            sb.appendLine(
                "Timestamp,Document,Printer,Preset,Pages,Copies,Mode,Status,Cost,Revenue,Currency,OriginalKB,OptimizedKB,DurationSec,FaultsRecovered"
            )
            entries.forEach { e ->
                sb.appendLine(
                    listOf(
                        escapeCsv(dateFmt.format(Date(e.timestamp))),
                        escapeCsv(e.documentName),
                        escapeCsv(e.printerName),
                        escapeCsv(e.presetName),
                        e.pagesPrinted.toString(),
                        e.copies.toString(),
                        if (e.isColor) "Color" else "B&W",
                        escapeCsv(e.status),
                        String.format(Locale.US, "%.2f", e.estimatedCost),
                        String.format(Locale.US, "%.2f", e.estimatedRevenue),
                        escapeCsv(e.currencySymbol),
                        (e.originalSizeBytes / 1024L).toString(),
                        (e.optimizedSizeBytes / 1024L).toString(),
                        e.durationSeconds.toString(),
                        e.faultsRecovered.toString()
                    ).joinToString(",")
                )
            }
            exportFile.writeText(sb.toString(), Charsets.UTF_8)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                exportFile
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "SwiftPrint Pro Print Audit Log")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Export Print Audit CSV").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun escapeCsv(raw: String): String {
        val escaped = raw.replace("\"", "\"\"")
        return "\"$escaped\""
    }
}
