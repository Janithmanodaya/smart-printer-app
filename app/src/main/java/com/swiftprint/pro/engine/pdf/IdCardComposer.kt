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
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import com.swiftprint.pro.domain.PaperSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Composes Front and Back ID card / NIC photos at true-to-scale ISO/IEC 7810 ID-1 size
 * (85.6mm x 53.98mm = 243pt x 153pt at 72 DPI) onto a single A4 page for 1-tap printing.
 */
class IdCardComposer(
    private val context: Context,
    private val cache: PdfDocumentCache
) {
    suspend fun composeIdCardPdf(
        frontUri: Uri,
        backUri: Uri?,
        grayscale: Boolean = false,
        drawCutGuides: Boolean = true
    ): CachedDocumentInfo = withContext(Dispatchers.Default) {
        val frontBmp = decodeScaledBitmap(frontUri, 1400)
            ?: throw IllegalStateException("Could not decode Front ID image")
        val backBmp = backUri?.let { decodeScaledBitmap(it, 1400) }

        val outFile: File = cache.createWorkingFile("idcard_2in1")
        val pdfDoc = PdfDocument()
        try {
            val pageW = PaperSize.A4.widthPt
            val pageH = PaperSize.A4.heightPt
            val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, 1).create()
            val page = pdfDoc.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            // True-to-scale ID-1 physical card dimensions (85.6mm x 53.98mm -> 243pt x 153pt)
            val cardW = 243f
            val cardH = 153f
            val left = (pageW - cardW) / 2f
            val topFront = 110f
            val gap = 46f
            val topBack = topFront + cardH + gap

            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                if (grayscale) {
                    val cm = ColorMatrix().apply { setSaturation(0f) }
                    colorFilter = ColorMatrixColorFilter(cm)
                }
            }
            val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(120, 100, 116, 139)
                style = Paint.Style.STROKE
                strokeWidth = 0.8f
                pathEffect = DashPathEffect(floatArrayOf(5f, 4f), 0f)
            }
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(140, 100, 116, 139)
                textSize = 9f
                textAlign = Paint.Align.CENTER
            }

            // Front Card
            val frontSlot = RectF(left, topFront, left + cardW, topFront + cardH)
            drawBitmapCenterCrop(canvas, frontBmp, frontSlot, paint)
            if (drawCutGuides) {
                canvas.drawRoundRect(frontSlot, 6f, 6f, guidePaint)
                canvas.drawText("FRONT", pageW / 2f, topFront - 8f, labelPaint)
            }

            // Back Card
            if (backBmp != null) {
                val backSlot = RectF(left, topBack, left + cardW, topBack + cardH)
                drawBitmapCenterCrop(canvas, backBmp, backSlot, paint)
                if (drawCutGuides) {
                    canvas.drawRoundRect(backSlot, 6f, 6f, guidePaint)
                    canvas.drawText("BACK", pageW / 2f, topBack - 8f, labelPaint)
                }
            }

            pdfDoc.finishPage(page)
            FileOutputStream(outFile).use { fos ->
                pdfDoc.writeTo(fos)
            }
        } finally {
            frontBmp.recycle()
            backBmp?.recycle()
            pdfDoc.close()
        }

        CachedDocumentInfo(
            displayName = "ID_Card_2in1_${System.currentTimeMillis() % 10000}.pdf",
            sourceUri = frontUri.toString(),
            cachedFile = outFile,
            mimeType = "application/pdf",
            pageCount = 1,
            fileSizeBytes = outFile.length()
        )
    }

    private fun drawBitmapCenterCrop(canvas: Canvas, bmp: Bitmap, dst: RectF, paint: Paint) {
        val srcAspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
        val dstAspect = dst.width() / dst.height()
        val srcRect = if (srcAspect > dstAspect) {
            val targetW = (bmp.height * dstAspect).toInt()
            val xOff = (bmp.width - targetW) / 2
            android.graphics.Rect(xOff, 0, xOff + targetW, bmp.height)
        } else {
            val targetH = (bmp.width / dstAspect).toInt()
            val yOff = (bmp.height - targetH) / 2
            android.graphics.Rect(0, yOff, bmp.width, yOff + targetH)
        }
        canvas.drawBitmap(bmp, srcRect, dst, paint)
    }

    private fun decodeScaledBitmap(uri: Uri, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
    }
}
