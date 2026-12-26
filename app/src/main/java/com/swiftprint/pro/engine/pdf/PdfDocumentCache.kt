package com.swiftprint.pro.engine.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.swiftprint.pro.domain.ImageFitMode
import com.swiftprint.pro.domain.PaperSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

data class CachedDocumentInfo(
    val displayName: String,
    val sourceUri: String,
    val cachedFile: File,
    val contentHash: String = "",
    val mimeType: String,
    val isImageSource: Boolean = false,
    val pageCount: Int,
    val fileSizeBytes: Long
)

class PdfDocumentCache(private val context: Context) {

    private val cacheRoot: File
        get() = File(context.filesDir, "print_cache").apply { if (!exists()) mkdirs() }

    suspend fun ingestUri(
        uri: Uri,
        targetPaper: PaperSize = PaperSize.A4,
        imageFitMode: ImageFitMode = ImageFitMode.FIT_WITH_MARGINS,
        vividBoost: Boolean = false
    ): CachedDocumentInfo =
        withContext(Dispatchers.IO) {
            val mimeType = context.contentResolver.getType(uri) ?: guessMimeFromUri(uri)
            val rawName = resolveDisplayName(uri) ?: "Document_${System.currentTimeMillis()}"
            val safeId = UUID.randomUUID().toString().take(8)

            if (mimeType.startsWith("image/")) {
                val outPdf = File(cacheRoot, "${safeId}_photo.pdf")
                val pdfName = if (rawName.endsWith(".pdf", ignoreCase = true)) {
                    rawName
                } else {
                    "${rawName.substringBeforeLast('.')}.pdf"
                }
                convertImageUriToPdf(
                    uri = uri,
                    outputPdf = outPdf,
                    paperSize = targetPaper,
                    fitMode = imageFitMode,
                    vividBoost = vividBoost
                )
                CachedDocumentInfo(
                    displayName = pdfName,
                    sourceUri = uri.toString(),
                    cachedFile = outPdf,
                    contentHash = computeFileSha256(outPdf),
                    mimeType = "application/pdf",
                    isImageSource = true,
                    pageCount = 1,
                    fileSizeBytes = outPdf.length()
                )
            } else {
                val outPdf = File(cacheRoot, "${safeId}_src.pdf")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(outPdf).use { output ->
                        input.copyTo(output, bufferSize = 32 * 1024)
                    }
                } ?: throw IllegalStateException("Cannot read selected file: $uri")

                val pageCount = countPdfPagesSafe(outPdf)
                val pdfName = if (rawName.endsWith(".pdf", ignoreCase = true)) rawName else "$rawName.pdf"
                CachedDocumentInfo(
                    displayName = pdfName,
                    sourceUri = uri.toString(),
                    cachedFile = outPdf,
                    contentHash = computeFileSha256(outPdf),
                    mimeType = "application/pdf",
                    isImageSource = false,
                    pageCount = pageCount,
                    fileSizeBytes = outPdf.length()
                )
            }
        }

    fun createWorkingFile(prefix: String, extension: String = "pdf"): File {
        val id = UUID.randomUUID().toString().take(8)
        return File(cacheRoot, "${prefix}_${System.currentTimeMillis()}_${id}.$extension")
    }

    fun computeFileSha256(file: File): String {
        if (!file.exists()) return ""
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { fis ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = fis.read(buf)
                    if (read <= 0) break
                    md.update(buf, 0, read)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }.take(32)
        } catch (_: Exception) {
            "${file.length()}_${file.name.hashCode()}"
        }
    }

    fun countPdfPagesSafe(pdfFile: File): Int {
        if (!pdfFile.exists() || pdfFile.length() == 0L) return 0
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        return try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            renderer.pageCount.coerceAtLeast(1)
        } catch (_: Exception) {
            1
        } finally {
            try {
                renderer?.close()
            } catch (_: Exception) {
            }
            try {
                pfd?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun convertImageUriToPdf(
        uri: Uri,
        outputPdf: File,
        paperSize: PaperSize,
        fitMode: ImageFitMode,
        vividBoost: Boolean
    ) {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        val maxDim = 2800 // High-res for crisp glossy photo printing
        var sampleSize = 1
        while (boundsOpts.outWidth / sampleSize > maxDim || boundsOpts.outHeight / sampleSize > maxDim) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: throw IllegalStateException("Failed to decode image for printing")

        val effectivePaper = if (fitMode == ImageFitMode.TRUE_PHOTO_4X6) PaperSize.PHOTO_4X6 else paperSize
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            if (vividBoost) {
                // Glossy photo paper vibrancy boost (+12% saturation, +5% contrast)
                val sat = ColorMatrix().apply { setSaturation(1.12f) }
                val contrast = 1.05f
                val offset = (-0.5f * contrast + 0.5f) * 255f
                val contrastMatrix = ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, offset,
                        0f, contrast, 0f, 0f, offset,
                        0f, 0f, contrast, 0f, offset,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                sat.postConcat(contrastMatrix)
                colorFilter = ColorMatrixColorFilter(sat)
            }
        }

        val document = PdfDocument()
        try {
            if (fitMode == ImageFitMode.PASSPORT_GRID) {
                // 6-up ISO Passport Photo Grid (35mm x 45mm = 99pt x 128pt) on A4 or 4x6 Glossy
                val pageW = effectivePaper.widthPt
                val pageH = effectivePaper.heightPt
                val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, 1).create()
                val page = document.startPage(pageInfo)
                val canvas: Canvas = page.canvas
                canvas.drawColor(Color.WHITE)

                val photoW = 99f
                val photoH = 128f
                val cols = if (effectivePaper == PaperSize.PHOTO_4X6) 2 else 3
                val rows = 2
                val gap = 14f
                val gridW = cols * photoW + (cols - 1) * gap
                val startX = (pageW - gridW) / 2f
                val startY = 48f

                val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(110, 100, 116, 139)
                    style = Paint.Style.STROKE
                    strokeWidth = 0.7f
                    pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
                }

                for (r in 0 until rows) {
                    for (c in 0 until cols) {
                        val x = startX + c * (photoW + gap)
                        val y = startY + r * (photoH + gap)
                        val dst = RectF(x, y, x + photoW, y + photoH)
                        drawBitmapCenterCrop(canvas, bitmap, dst, paint)
                        canvas.drawRect(dst, guidePaint)
                    }
                }
                document.finishPage(page)
            } else {
                val landscapeImage = bitmap.width > bitmap.height
                val pageW = if (landscapeImage) effectivePaper.heightPt else effectivePaper.widthPt
                val pageH = if (landscapeImage) effectivePaper.widthPt else effectivePaper.heightPt
                val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, 1).create()
                val page = document.startPage(pageInfo)
                val canvas: Canvas = page.canvas
                canvas.drawColor(Color.WHITE)

                if (fitMode == ImageFitMode.BORDERLESS_FILL) {
                    // Full edge-to-edge borderless glossy bleed
                    val dst = RectF(0f, 0f, pageW.toFloat(), pageH.toFloat())
                    drawBitmapCenterCrop(canvas, bitmap, dst, paint)
                } else {
                    val margin = 18f
                    val availW = pageW - margin * 2f
                    val availH = pageH - margin * 2f
                    val scale = minOf(availW / bitmap.width.toFloat(), availH / bitmap.height.toFloat())
                    val drawW = bitmap.width * scale
                    val drawH = bitmap.height * scale
                    val left = (pageW - drawW) / 2f
                    val top = (pageH - drawH) / 2f
                    val dstRect = RectF(left, top, left + drawW, top + drawH)
                    canvas.drawBitmap(bitmap, null, dstRect, paint)
                }
                document.finishPage(page)
            }

            FileOutputStream(outputPdf).use { out ->
                document.writeTo(out)
            }
        } finally {
            bitmap.recycle()
            document.close()
        }
    }

    private fun drawBitmapCenterCrop(canvas: Canvas, bmp: Bitmap, dst: RectF, paint: Paint) {
        val srcAspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
        val dstAspect = dst.width() / dst.height()
        val srcRect = if (srcAspect > dstAspect) {
            val targetW = (bmp.height * dstAspect).toInt()
            val xOff = (bmp.width - targetW) / 2
            Rect(xOff, 0, xOff + targetW, bmp.height)
        } else {
            val targetH = (bmp.width / dstAspect).toInt()
            val yOff = (bmp.height - targetH) / 2
            Rect(0, yOff, bmp.width, yOff + targetH)
        }
        canvas.drawBitmap(bmp, srcRect, dst, paint)
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else {
                        null
                    }
                }
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }

    private fun guessMimeFromUri(uri: Uri): String {
        val s = uri.toString().lowercase()
        return when {
            s.endsWith(".jpg") || s.endsWith(".jpeg") -> "image/jpeg"
            s.endsWith(".png") -> "image/png"
            s.endsWith(".webp") -> "image/webp"
            else -> "application/pdf"
        }
    }
}
