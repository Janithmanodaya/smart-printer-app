package com.swiftprint.pro.engine.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.swiftprint.pro.domain.ColorMode
import com.swiftprint.pro.domain.CompressionProfile
import com.swiftprint.pro.domain.NupLayout
import com.swiftprint.pro.domain.PageRangeMode
import com.swiftprint.pro.domain.PaperSize
import com.swiftprint.pro.domain.PrintOptions
import com.swiftprint.pro.domain.WatermarkType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

data class PdfOptimizationResult(
    val outputFile: File,
    val originalBytes: Long,
    val optimizedBytes: Long,
    val outputPageCount: Int,
    val wasCompressed: Boolean
) {
    val savingsPercent: Int
        get() = if (originalBytes <= 0L) 0
        else (((originalBytes - optimizedBytes).toDouble() / originalBytes.toDouble()) * 100.0)
            .roundToInt()
            .coerceIn(0, 99)

    val estimatedSecondsSaved: Int
        get() {
            val savedKb = ((originalBytes - optimizedBytes).coerceAtLeast(0L)) / 1024L
            return (savedKb / 180L).toInt()
        }
}

data class PageThumbnail(
    val pageIndex: Int,
    val bitmap: Bitmap
)

data class PipelinedRasterPage(
    val pageIndex: Int,
    val totalPages: Int,
    val bitmap: Bitmap
)

class PdfOptimizerEngine(private val cache: PdfDocumentCache) {

    /**
     * Resolves 0-based page indices clamped strictly within `0 until totalPages`.
     */
    fun resolvePageIndices(
        totalPages: Int,
        mode: PageRangeMode,
        customRange: String,
        explicitSelectedZeroBased: List<Int> = emptyList()
    ): List<Int> {
        if (totalPages <= 0) return emptyList()
        val basePages = if (explicitSelectedZeroBased.isNotEmpty()) {
            explicitSelectedZeroBased.filter { it in 0 until totalPages }.distinct()
        } else {
            (0 until totalPages).toList()
        }
        val filtered = when (mode) {
            PageRangeMode.ALL -> basePages
            PageRangeMode.ODD_ONLY -> basePages.filter { (it + 1) % 2 == 1 }
            PageRangeMode.EVEN_ONLY -> basePages.filter { (it + 1) % 2 == 0 }
            PageRangeMode.CUSTOM -> {
                val parsed = parseCustomPageRange(customRange, totalPages)
                if (parsed.isEmpty()) basePages else parsed.filter { it in basePages }
            }
        }
        return if (filtered.isEmpty()) listOf(0.coerceIn(0, totalPages - 1)) else filtered
    }

    fun parseCustomPageRange(expr: String, totalPages: Int): List<Int> {
        if (expr.isBlank() || totalPages <= 0) return emptyList()
        val result = LinkedHashSet<Int>()
        expr.split(",", ";").forEach { rawToken ->
            val token = rawToken.trim()
            if (token.contains("-")) {
                val parts = token.split("-")
                val start = parts.getOrNull(0)?.trim()?.toIntOrNull()
                val end = parts.getOrNull(1)?.trim()?.toIntOrNull()
                if (start != null && end != null) {
                    val s = start.coerceIn(1, totalPages)
                    val e = end.coerceIn(1, totalPages)
                    if (s <= e) {
                        for (p in s..e) result.add(p - 1)
                    } else {
                        for (p in s downTo e) result.add(p - 1)
                    }
                }
            } else {
                val single = token.toIntOrNull()
                if (single != null && single in 1..totalPages) {
                    result.add(single - 1)
                }
            }
        }
        return result.toList()
    }

    suspend fun generateThumbnails(
        pdfFile: File,
        maxThumbWidth: Int = 220,
        maxCount: Int = 60
    ): List<PageThumbnail> = withContext(Dispatchers.Default) {
        if (!pdfFile.exists() || pdfFile.length() == 0L) return@withContext emptyList()
        val thumbnails = mutableListOf<PageThumbnail>()
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val totalPages = renderer.pageCount
            val count = minOf(totalPages, maxCount)
            for (i in 0 until count) {
                var page: PdfRenderer.Page? = null
                try {
                    page = renderer.openPage(i)
                    val ratio = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.414f
                    val thumbW = maxThumbWidth.coerceAtLeast(80)
                    val thumbH = (thumbW * ratio).roundToInt().coerceIn(80, 420)
                    val bmp = Bitmap.createBitmap(thumbW, thumbH, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    thumbnails.add(PageThumbnail(i, bmp))
                } finally {
                    page?.close()
                }
            }
        } catch (_: Exception) {
            // Return whatever thumbnails succeeded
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
        thumbnails
    }

    /**
     * Renders a single page safely for live active-job printing preview in Queue / Dashboard.
     */
    suspend fun renderSinglePagePreview(
        pdfFile: File,
        pageIndexZeroBased: Int,
        maxWidth: Int = 320
    ): Bitmap? = withContext(Dispatchers.Default) {
        if (!pdfFile.exists() || pdfFile.length() == 0L) return@withContext null
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val total = renderer.pageCount
            if (total <= 0) return@withContext null
            val safeIdx = pageIndexZeroBased.coerceIn(0, total - 1)
            page = renderer.openPage(safeIdx)
            val ratio = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.414f
            val w = maxWidth.coerceIn(100, 520)
            val h = (w * ratio).roundToInt().coerceIn(100, 740)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        } catch (_: Exception) {
            null
        } finally {
            try { page?.close() } catch (_: Exception) {}
            try { renderer?.close() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
        }
    }

    /**
     * Optimizes, downsamples, strips color (for B&W), applies N-up layout, rotation,
     * page selection, and watermarks into a compact output PDF.
     */
    suspend fun optimizePdf(
        sourceFile: File,
        options: PrintOptions,
        autoCompressThresholdMb: Float = 2.0f,
        selectedPagesZeroBased: List<Int> = emptyList(),
        rotationsByPage: Map<Int, Int> = emptyMap(),
        onProgress: (percent: Int) -> Unit = {}
    ): PdfOptimizationResult = withContext(Dispatchers.Default) {
        val originalBytes = sourceFile.length()
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = ParcelFileDescriptor.open(sourceFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val totalPages = renderer.pageCount
            if (totalPages <= 0) {
                return@withContext PdfOptimizationResult(sourceFile, originalBytes, originalBytes, 0, false)
            }

            val pageIndices = resolvePageIndices(
                totalPages = totalPages,
                mode = options.pageRangeMode,
                customRange = options.customPageRange,
                explicitSelectedZeroBased = selectedPagesZeroBased
            )

            val hasStructuralEdits = pageIndices.size != totalPages ||
                pageIndices != (0 until totalPages).toList() ||
                rotationsByPage.values.any { it % 360 != 0 } ||
                options.nupLayout != NupLayout.ONE_UP ||
                options.watermark != WatermarkType.NONE ||
                options.colorMode == ColorMode.BLACK_AND_WHITE

            val bytesPerPage = originalBytes / totalPages.coerceAtLeast(1)
            val thresholdBytes = (autoCompressThresholdMb * 1024f * 1024f).toLong()
            val shouldCompress = when (options.compression) {
                CompressionProfile.ORIGINAL -> hasStructuralEdits
                CompressionProfile.AUTO_COMPRESS ->
                    hasStructuralEdits || originalBytes > thresholdBytes || bytesPerPage > 400_000L
                CompressionProfile.TURBO_150,
                CompressionProfile.BALANCED_200,
                CompressionProfile.HIGH_300 -> true
            }

            if (!shouldCompress) {
                onProgress(100)
                return@withContext PdfOptimizationResult(
                    outputFile = sourceFile,
                    originalBytes = originalBytes,
                    optimizedBytes = originalBytes,
                    outputPageCount = totalPages,
                    wasCompressed = false
                )
            }

            val dpi = options.compression.dpi
            val jpegQuality = options.compression.jpegQuality.coerceIn(50, 95)
            val isGrayscale = options.colorMode == ColorMode.BLACK_AND_WHITE
            val nup = options.nupLayout.pagesPerSheet
            val totalSheets = ceil(pageIndices.size.toDouble() / nup.toDouble()).toInt().coerceAtLeast(1)
            val outputFile = cache.createWorkingFile("opt")
            val pdfDoc = PdfDocument()
            val stampDate = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())

            try {
                for (sheetIndex in 0 until totalSheets) {
                    val sheetPages = pageIndices.subList(
                        sheetIndex * nup,
                        minOf((sheetIndex + 1) * nup, pageIndices.size)
                    )
                    val isLandscapeSheet = options.nupLayout == NupLayout.TWO_UP
                    val sheetWidthPt = if (isLandscapeSheet) options.paperSize.heightPt else options.paperSize.widthPt
                    val sheetHeightPt = if (isLandscapeSheet) options.paperSize.widthPt else options.paperSize.heightPt

                    val pageInfo = PdfDocument.PageInfo.Builder(
                        sheetWidthPt,
                        sheetHeightPt,
                        sheetIndex + 1
                    ).create()
                    val outPage = pdfDoc.startPage(pageInfo)
                    val canvas = outPage.canvas
                    canvas.drawColor(Color.WHITE)

                    val slots = computeNupSlots(sheetWidthPt.toFloat(), sheetHeightPt.toFloat(), options.nupLayout)

                    sheetPages.forEachIndexed { slotIdx, sourcePageIdx ->
                        val slotRect = slots[slotIdx]
                        val rotationDeg = (rotationsByPage[sourcePageIdx] ?: 0) % 360
                        val compressedBmp = renderAndCompressSinglePage(
                            renderer = renderer,
                            pageIndex = sourcePageIdx.coerceIn(0, totalPages - 1),
                            targetWidthPt = slotRect.width(),
                            targetHeightPt = slotRect.height(),
                            dpi = dpi,
                            jpegQuality = jpegQuality,
                            grayscale = isGrayscale,
                            rotationDegrees = rotationDeg
                        )
                        try {
                            val drawRect = fitCenterRect(
                                compressedBmp.width.toFloat(),
                                compressedBmp.height.toFloat(),
                                slotRect
                            )
                            canvas.drawBitmap(compressedBmp, null, drawRect, null)
                        } finally {
                            compressedBmp.recycle()
                        }
                    }

                    if (options.watermark != WatermarkType.NONE) {
                        drawWatermarkOrFooter(
                            canvas = canvas,
                            widthPt = sheetWidthPt.toFloat(),
                            heightPt = sheetHeightPt.toFloat(),
                            watermark = options.watermark,
                            pageNumber = sheetIndex + 1,
                            totalPages = totalSheets,
                            timestamp = stampDate
                        )
                    }

                    pdfDoc.finishPage(outPage)
                    val pct = (((sheetIndex + 1) * 100) / totalSheets).coerceIn(5, 99)
                    onProgress(pct)
                }

                FileOutputStream(outputFile).use { fos ->
                    pdfDoc.writeTo(fos)
                }
            } finally {
                pdfDoc.close()
            }

            onProgress(100)
            val finalFile = if (!hasStructuralEdits &&
                options.compression == CompressionProfile.AUTO_COMPRESS &&
                outputFile.length() >= originalBytes
            ) {
                outputFile.delete()
                sourceFile
            } else {
                outputFile
            }

            PdfOptimizationResult(
                outputFile = finalFile,
                originalBytes = originalBytes,
                optimizedBytes = finalFile.length(),
                outputPageCount = totalSheets,
                wasCompressed = finalFile != sourceFile
            )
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

    /**
     * Extracts a specific ordered list of 0-based pages into a standalone PDF file
     * (used for exact-page checkpoint resume and Smart Manual Duplex Pass 1 / Pass 2).
     */
    suspend fun extractSubsetPdf(
        sourcePdf: File,
        pageIndicesZeroBased: List<Int>,
        paperSize: PaperSize,
        dpi: Int = 200,
        grayscale: Boolean = false
    ): File = withContext(Dispatchers.Default) {
        val outputFile = cache.createWorkingFile("subset")
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        val pdfDoc = PdfDocument()
        try {
            pfd = ParcelFileDescriptor.open(sourcePdf, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val total = renderer.pageCount
            val safeIndices = pageIndicesZeroBased
                .map { it.coerceIn(0, (total - 1).coerceAtLeast(0)) }
                .ifEmpty { listOf(0) }

            safeIndices.forEachIndexed { outIdx, srcIdx ->
                val bmp = renderAndCompressSinglePage(
                    renderer = renderer,
                    pageIndex = srcIdx,
                    targetWidthPt = paperSize.widthPt.toFloat(),
                    targetHeightPt = paperSize.heightPt.toFloat(),
                    dpi = dpi,
                    jpegQuality = 82,
                    grayscale = grayscale,
                    rotationDegrees = 0
                )
                try {
                    val info = PdfDocument.PageInfo.Builder(
                        paperSize.widthPt,
                        paperSize.heightPt,
                        outIdx + 1
                    ).create()
                    val page = pdfDoc.startPage(info)
                    page.canvas.drawColor(Color.WHITE)
                    val dst = fitCenterRect(
                        bmp.width.toFloat(),
                        bmp.height.toFloat(),
                        RectF(0f, 0f, paperSize.widthPt.toFloat(), paperSize.heightPt.toFloat())
                    )
                    page.canvas.drawBitmap(bmp, null, dst, null)
                    pdfDoc.finishPage(page)
                } finally {
                    bmp.recycle()
                }
            }
            FileOutputStream(outputFile).use { fos ->
                pdfDoc.writeTo(fos)
            }
        } finally {
            pdfDoc.close()
            try {
                renderer?.close()
            } catch (_: Exception) {
            }
            try {
                pfd?.close()
            } catch (_: Exception) {
            }
        }
        outputFile
    }

    /**
     * Bounded pipelined raster producer (Channel capacity = 2):
     * While Page N is being streamed over Wi-Fi, Page N+1 is rasterized in parallel on Dispatchers.Default.
     * Caller MUST recycle each received [PipelinedRasterPage.bitmap] after encoding!
     */
    fun streamRasterPagesPipelined(
        scope: CoroutineScope,
        pdfFile: File,
        pageIndicesZeroBased: List<Int>,
        paperSize: PaperSize,
        dpi: Int,
        grayscale: Boolean
    ): ReceiveChannel<PipelinedRasterPage> {
        val channel = Channel<PipelinedRasterPage>(capacity = 2)
        scope.launch(Dispatchers.Default) {
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                val total = renderer.pageCount
                val safeIndices = pageIndicesZeroBased.filter { it in 0 until total }
                val targetW = ((paperSize.widthPt / 72f) * dpi).roundToInt().coerceIn(200, 3500)
                val targetH = ((paperSize.heightPt / 72f) * dpi).roundToInt().coerceIn(200, 4800)

                for ((pos, pageIdx) in safeIndices.withIndex()) {
                    if (!isActive) break
                    var page: PdfRenderer.Page? = null
                    var rendered: Bitmap? = null
                    try {
                        page = renderer.openPage(pageIdx)
                        val raw = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        raw.eraseColor(Color.WHITE)

                        val scale = minOf(
                            targetW.toFloat() / page.width.coerceAtLeast(1).toFloat(),
                            targetH.toFloat() / page.height.coerceAtLeast(1).toFloat()
                        )
                        val dx = (targetW - page.width * scale) / 2f
                        val dy = (targetH - page.height * scale) / 2f
                        val matrix = Matrix().apply {
                            postScale(scale, scale)
                            postTranslate(dx, dy)
                        }
                        page.render(raw, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        rendered = if (grayscale) {
                            convertToGrayscaleAndRecycle(raw)
                        } else {
                            raw
                        }
                        channel.send(
                            PipelinedRasterPage(
                                pageIndex = pageIdx,
                                totalPages = safeIndices.size,
                                bitmap = rendered
                            )
                        )
                        rendered = null // Ownership transferred to consumer
                    } finally {
                        rendered?.recycle()
                        page?.close()
                    }
                }
            } finally {
                try {
                    renderer?.close()
                } catch (_: Exception) {
                }
                try {
                    pfd?.close()
                } catch (_: Exception) {
                }
                channel.close()
            }
        }
        return channel
    }

    private fun renderAndCompressSinglePage(
        renderer: PdfRenderer,
        pageIndex: Int,
        targetWidthPt: Float,
        targetHeightPt: Float,
        dpi: Int,
        jpegQuality: Int,
        grayscale: Boolean,
        rotationDegrees: Int
    ): Bitmap {
        var page: PdfRenderer.Page? = null
        var rawBmp: Bitmap? = null
        var processedBmp: Bitmap? = null
        try {
            page = renderer.openPage(pageIndex)
            val pixelW = ((targetWidthPt / 72f) * dpi).roundToInt().coerceIn(150, 2600)
            val pixelH = ((targetHeightPt / 72f) * dpi).roundToInt().coerceIn(150, 3600)

            val pageW = page.width.coerceAtLeast(1).toFloat()
            val pageH = page.height.coerceAtLeast(1).toFloat()
            val rotated = (rotationDegrees == 90 || rotationDegrees == 270)
            val effW = if (rotated) pageH else pageW
            val effH = if (rotated) pageW else pageH
            val scale = minOf(pixelW / effW, pixelH / effH)
            val renderW = (pageW * scale).roundToInt().coerceAtLeast(1)
            val renderH = (pageH * scale).roundToInt().coerceAtLeast(1)

            rawBmp = Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888)
            rawBmp.eraseColor(Color.WHITE)
            page.render(rawBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

            var current: Bitmap = rawBmp
            rawBmp = null

            if (rotationDegrees % 360 != 0) {
                val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                val rotatedBmp = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
                if (rotatedBmp != current) current.recycle()
                current = rotatedBmp
            }

            if (grayscale) {
                current = convertToGrayscaleAndRecycle(current)
            }

            processedBmp = current
            val baos = ByteArrayOutputStream()
            processedBmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality, baos)
            val jpegBytes = baos.toByteArray()
            processedBmp.recycle()
            processedBmp = null

            return BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
                ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        } finally {
            rawBmp?.recycle()
            processedBmp?.recycle()
            page?.close()
        }
    }

    private fun convertToGrayscaleAndRecycle(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint().apply {
            val cm = ColorMatrix().apply { setSaturation(0f) }
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        src.recycle()
        return out
    }

    private fun computeNupSlots(widthPt: Float, heightPt: Float, layout: NupLayout): List<RectF> {
        val margin = 14f
        val gap = 10f
        return when (layout) {
            NupLayout.ONE_UP -> listOf(RectF(margin, margin, widthPt - margin, heightPt - margin))
            NupLayout.TWO_UP -> {
                val cellW = (widthPt - margin * 2f - gap) / 2f
                val cellH = heightPt - margin * 2f
                listOf(
                    RectF(margin, margin, margin + cellW, margin + cellH),
                    RectF(margin + cellW + gap, margin, widthPt - margin, margin + cellH)
                )
            }
            NupLayout.FOUR_UP -> {
                val cellW = (widthPt - margin * 2f - gap) / 2f
                val cellH = (heightPt - margin * 2f - gap) / 2f
                listOf(
                    RectF(margin, margin, margin + cellW, margin + cellH),
                    RectF(margin + cellW + gap, margin, widthPt - margin, margin + cellH),
                    RectF(margin, margin + cellH + gap, margin + cellW, heightPt - margin),
                    RectF(margin + cellW + gap, margin + cellH + gap, widthPt - margin, heightPt - margin)
                )
            }
        }
    }

    private fun fitCenterRect(srcW: Float, srcH: Float, bounds: RectF): RectF {
        if (srcW <= 0f || srcH <= 0f) return bounds
        val scale = minOf(bounds.width() / srcW, bounds.height() / srcH)
        val drawW = srcW * scale
        val drawH = srcH * scale
        val left = bounds.left + (bounds.width() - drawW) / 2f
        val top = bounds.top + (bounds.height() - drawH) / 2f
        return RectF(left, top, left + drawW, top + drawH)
    }

    private fun drawWatermarkOrFooter(
        canvas: Canvas,
        widthPt: Float,
        heightPt: Float,
        watermark: WatermarkType,
        pageNumber: Int,
        totalPages: Int,
        timestamp: String
    ) {
        if (watermark == WatermarkType.FOOTER_STAMP) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(180, 71, 85, 105)
                textSize = 9.5f
                textAlign = Paint.Align.RIGHT
            }
            val text = "$timestamp  •  Page $pageNumber of $totalPages"
            canvas.drawText(text, widthPt - 18f, heightPt - 10f, paint)
        } else {
            val label = watermark.stampText ?: return
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(46, 220, 38, 38)
                textSize = (minOf(widthPt, heightPt) * 0.12f).coerceIn(36f, 84f)
                isFakeBoldText = true
                textAlign = Paint.Align.CENTER
            }
            canvas.save()
            canvas.rotate(-35f, widthPt / 2f, heightPt / 2f)
            canvas.drawText(label, widthPt / 2f, heightPt / 2f, paint)
            canvas.restore()
        }
    }
}
