package com.swiftprint.pro.ui.components

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swiftprint.pro.data.prefs.BusinessSettings
import com.swiftprint.pro.domain.ColorMode
import com.swiftprint.pro.domain.DuplexMode
import com.swiftprint.pro.domain.ImageFitMode
import com.swiftprint.pro.domain.MediaType
import com.swiftprint.pro.domain.NupLayout
import com.swiftprint.pro.domain.PrintOptions
import com.swiftprint.pro.domain.WatermarkType
import com.swiftprint.pro.engine.pdf.PageThumbnail
import com.swiftprint.pro.ui.theme.AmberWarning
import com.swiftprint.pro.ui.theme.CoralError
import com.swiftprint.pro.ui.theme.EmeraldSuccess
import com.swiftprint.pro.ui.theme.IndigoPrimary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Live WYSIWYG Final-Print Preview Studio:
 * Reflects EVERY One-Click Preset and EVERY setting change in real time:
 * - True B&W grayscale filter vs Color vs Vivid Glossy Photo boost + Glossy sheen
 * - Exact Paper Size aspect ratio (A4, Letter, Legal, A5, 4x6, Landscape 2-in-1)
 * - N-up 1-up / 2-in-1 / 4-in-1 & Passport 6-up grid & Borderless vs Margins
 * - Real Watermark (CONFIDENTIAL/COPY/PAID) & Footer Stamp (Date + Page X of Y)
 * - Per-page rotation & excluded page filtering
 * - Live estimated cost using user's configured B&W / Color printing rates
 */
@Composable
fun LiveFinalPrintPreviewCard(
    options: PrintOptions,
    presetName: String,
    thumbnails: List<PageThumbnail>,
    excludedPages: Set<Int>,
    pageRotations: Map<Int, Int>,
    totalDocPages: Int,
    businessSettings: BusinessSettings,
    modifier: Modifier = Modifier
) {
    val activeThumbs = remember(thumbnails, excludedPages) {
        thumbnails.filter { it.pageIndex !in excludedPages }
    }
    val effectivePageCount = remember(totalDocPages, excludedPages) {
        if (totalDocPages <= 0) 1 else (totalDocPages - excludedPages.size).coerceAtLeast(1)
    }
    val nup = options.nupLayout.pagesPerSheet
    val totalSheets = remember(effectivePageCount, nup) {
        ceil(effectivePageCount.toDouble() / nup.toDouble()).toInt().coerceAtLeast(1)
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val currentSheet by remember(totalSheets) {
        derivedStateOf { listState.firstVisibleItemIndex.coerceIn(0, (totalSheets - 1).coerceAtLeast(0)) }
    }

    val isColor = options.colorMode == ColorMode.COLOR
    val unitCost = if (isColor) businessSettings.colorCostPerPage else businessSettings.bwCostPerPage
    val estCost = totalSheets * options.copies.coerceAtLeast(1) * unitCost

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Top bar: Live Preview title + Preset badge + Estimated Cost pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Visibility,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text("Live Final Print Preview", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Preset: $presetName • ${options.mediaType.label}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = EmeraldSuccess.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = "Est. ${FormatUtils.formatMoney(estCost, businessSettings.currencySymbol)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = EmeraldSuccess,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // Horizontally Scrollable Multi-Page Live Sheet Stage (Swipe to inspect EVERY page!)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            )
                        )
                    )
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                ScrollableLiveSheetStrip(
                    options = options,
                    activeThumbs = activeThumbs,
                    pageRotations = pageRotations,
                    totalSheets = totalSheets,
                    listState = listState,
                    sheetHeight = 200.dp
                )
            }

            Spacer(Modifier.height(10.dp))

            // Sheet Flipper + Key Output Specs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PreviewSpecBadge(
                        text = if (isColor) "Color" else "B&W",
                        accent = if (isColor) IndigoPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    PreviewSpecBadge(
                        text = options.paperSize.label,
                        accent = MaterialTheme.colorScheme.primary
                    )
                    if (options.mediaType.isPhotoMedia) {
                        PreviewSpecBadge(text = "Glossy", accent = EmeraldSuccess)
                    } else if (options.duplexMode != DuplexMode.SINGLE_SIDED) {
                        PreviewSpecBadge(text = options.duplexMode.shortLabel, accent = AmberWarning)
                    } else if (options.nupLayout != NupLayout.ONE_UP) {
                        PreviewSpecBadge(text = options.nupLayout.label, accent = AmberWarning)
                    }
                }

                if (totalSheets > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                val target = (currentSheet - 1).coerceAtLeast(0)
                                scope.launch { listState.animateScrollToItem(target) }
                            },
                            enabled = currentSheet > 0,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Default.ChevronLeft, contentDescription = "Previous sheet", modifier = Modifier.size(18.dp))
                        }
                        Text(
                            text = "Swipe ${currentSheet + 1}/$totalSheets",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(
                            onClick = {
                                val target = (currentSheet + 1).coerceAtMost(totalSheets - 1)
                                scope.launch { listState.animateScrollToItem(target) }
                            },
                            enabled = currentSheet < totalSheets - 1,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Default.ChevronRight, contentDescription = "Next sheet", modifier = Modifier.size(18.dp))
                        }
                    }
                } else {
                    Text(
                        text = "$totalSheets sheet × ${options.copies}x",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * Reusable horizontally scrollable multi-page WYSIWYG sheet strip (used in Quick Print AND Quick Share Overlay).
 */
@Composable
fun ScrollableLiveSheetStrip(
    options: PrintOptions,
    activeThumbs: List<PageThumbnail>,
    pageRotations: Map<Int, Int>,
    totalSheets: Int,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    sheetHeight: Dp = 170.dp,
    modifier: Modifier = Modifier
) {
    val nup = options.nupLayout.pagesPerSheet
    val sheetIndices = remember(totalSheets) { (0 until totalSheets.coerceAtLeast(1)).toList() }

    if (totalSheets <= 1) {
        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            PhysicalSheetPreview(
                options = options,
                sheetThumbs = activeThumbs.take(nup),
                pageRotations = pageRotations,
                sheetNumber = 1,
                totalSheets = 1,
                maxHeight = sheetHeight
            )
        }
    } else {
        LazyRow(
            state = listState,
            modifier = modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(sheetIndices, key = { it }) { sheetIdx ->
                val start = (sheetIdx * nup).coerceAtMost(activeThumbs.size)
                val end = (start + nup).coerceAtMost(activeThumbs.size)
                val slice = if (start < end) activeThumbs.subList(start, end) else emptyList()
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    PhysicalSheetPreview(
                        options = options,
                        sheetThumbs = slice,
                        pageRotations = pageRotations,
                        sheetNumber = sheetIdx + 1,
                        totalSheets = totalSheets,
                        maxHeight = sheetHeight
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Sheet ${sheetIdx + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

/**
 * Compact live preview used inside PresetEditorDialog so users see their preset output as they edit.
 */
@Composable
fun PresetMiniPreviewCard(
    options: PrintOptions,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PhysicalSheetPreview(
                options = options,
                sheetThumbs = emptyList(),
                pageRotations = emptyMap(),
                sheetNumber = 1,
                totalSheets = 1,
                maxHeight = 104.dp
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Live Preset Preview", style = MaterialTheme.typography.labelLarge)
                }
                Text(
                    text = "${options.colorMode.label} • ${options.paperSize.label}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${options.mediaType.label} • ${options.quality.label}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${options.duplexMode.shortLabel} • ${options.nupLayout.label} • ${options.imageFitMode.label}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PhysicalSheetPreview(
    options: PrintOptions,
    sheetThumbs: List<PageThumbnail>,
    pageRotations: Map<Int, Int>,
    sheetNumber: Int,
    totalSheets: Int,
    maxHeight: Dp
) {
    val isLandscape = options.nupLayout == NupLayout.TWO_UP
    val baseAspect = options.paperSize.widthPt.toFloat() / options.paperSize.heightPt.toFloat()
    val sheetAspect = if (isLandscape) (1f / baseAspect) else baseAspect
    val isGrayscale = options.colorMode == ColorMode.BLACK_AND_WHITE
    val isBorderless = options.imageFitMode == ImageFitMode.BORDERLESS_FILL
    val isGlossy = options.mediaType == MediaType.PHOTO_GLOSSY || options.mediaType == MediaType.PHOTO_SEMI_GLOSS

    val colorFilter = remember(isGrayscale, options.photoVividBoost) {
        when {
            isGrayscale -> ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
            options.photoVividBoost -> ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.22f) })
            else -> null
        }
    }

    val paddingDp = if (isBorderless && options.nupLayout == NupLayout.ONE_UP) 0.dp else 8.dp
    val dateStamp = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date()) }

    Box(
        modifier = Modifier
            .height(maxHeight)
            .aspectRatio(sheetAspect)
            .shadow(6.dp, RoundedCornerShape(4.dp))
            .clip(RoundedCornerShape(4.dp))
            .background(Color.White)
            .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(4.dp))
    ) {
        // Content layer (1-up, 2-in-1, 4-in-1, or Passport 6-up)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingDp)
        ) {
            when {
                options.imageFitMode == ImageFitMode.PASSPORT_GRID -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        repeat(2) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                repeat(3) {
                                    PageSlotVisual(
                                        thumb = sheetThumbs.firstOrNull(),
                                        rotationDeg = sheetThumbs.firstOrNull()?.let { pageRotations[it.pageIndex] ?: 0 } ?: 0,
                                        colorFilter = colorFilter,
                                        isGrayscale = isGrayscale,
                                        isBorderless = true,
                                        showDashedBorder = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                    )
                                }
                            }
                        }
                    }
                }
                options.nupLayout == NupLayout.TWO_UP -> {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        repeat(2) { idx ->
                            val t = sheetThumbs.getOrNull(idx)
                            PageSlotVisual(
                                thumb = t,
                                rotationDeg = t?.let { pageRotations[it.pageIndex] ?: 0 } ?: 0,
                                colorFilter = colorFilter,
                                isGrayscale = isGrayscale,
                                isBorderless = false,
                                showDashedBorder = false,
                                sampleLabel = "P.${(sheetNumber - 1) * 2 + idx + 1}",
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                    }
                }
                options.nupLayout == NupLayout.FOUR_UP -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        repeat(2) { r ->
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                repeat(2) { c ->
                                    val idx = r * 2 + c
                                    val t = sheetThumbs.getOrNull(idx)
                                    PageSlotVisual(
                                        thumb = t,
                                        rotationDeg = t?.let { pageRotations[it.pageIndex] ?: 0 } ?: 0,
                                        colorFilter = colorFilter,
                                        isGrayscale = isGrayscale,
                                        isBorderless = false,
                                        showDashedBorder = false,
                                        sampleLabel = "P.${(sheetNumber - 1) * 4 + idx + 1}",
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                    )
                                }
                            }
                        }
                    }
                }
                else -> {
                    val t = sheetThumbs.firstOrNull()
                    PageSlotVisual(
                        thumb = t,
                        rotationDeg = t?.let { pageRotations[it.pageIndex] ?: 0 } ?: 0,
                        colorFilter = colorFilter,
                        isGrayscale = isGrayscale,
                        isBorderless = isBorderless,
                        showDashedBorder = false,
                        sampleLabel = "Page $sheetNumber",
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // Diagonal glossy light sheen overlay when Photo Glossy / Semi-Gloss selected
        if (isGlossy) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.28f),
                                Color.Transparent,
                                Color.White.copy(alpha = 0.14f)
                            )
                        )
                    )
            )
        }

        // Watermark or Footer Stamp overlay
        if (options.watermark != WatermarkType.NONE) {
            if (options.watermark == WatermarkType.FOOTER_STAMP) {
                Text(
                    text = "$dateStamp • P.$sheetNumber/$totalSheets",
                    fontSize = 6.sp,
                    color = Color(0xFF475569),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            } else {
                val stamp = options.watermark.stampText ?: ""
                Text(
                    text = stamp,
                    color = CoralError.copy(alpha = 0.30f),
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .rotate(-32f)
                )
            }
        }
    }
}

@Composable
private fun PageSlotVisual(
    thumb: PageThumbnail?,
    rotationDeg: Int,
    colorFilter: ColorFilter?,
    isGrayscale: Boolean,
    isBorderless: Boolean,
    showDashedBorder: Boolean,
    sampleLabel: String = "",
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(2.dp))
            .background(Color(0xFFF8FAFC)),
        contentAlignment = Alignment.Center
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb.bitmap.asImageBitmap(),
                contentDescription = "Preview page",
                contentScale = if (isBorderless) ContentScale.Crop else ContentScale.Fit,
                colorFilter = colorFilter,
                modifier = Modifier
                    .fillMaxSize()
                    .rotate(rotationDeg.toFloat())
            )
        } else {
            // Crisp sample document visualization when previewing presets before picking a PDF
            Canvas(modifier = Modifier.fillMaxSize()) {
                val accent = if (isGrayscale) Color(0xFF475569) else IndigoPrimary
                val secondary = if (isGrayscale) Color(0xFF94A3B8) else EmeraldSuccess
                val w = size.width
                val h = size.height
                // Header banner
                drawRect(
                    color = accent.copy(alpha = 0.82f),
                    topLeft = Offset(w * 0.08f, h * 0.08f),
                    size = androidx.compose.ui.geometry.Size(w * 0.84f, h * 0.14f)
                )
                // Chart / photo block
                drawRect(
                    color = secondary.copy(alpha = 0.25f),
                    topLeft = Offset(w * 0.08f, h * 0.28f),
                    size = androidx.compose.ui.geometry.Size(w * 0.42f, h * 0.26f)
                )
                // Simulated crisp text lines
                val lineColor = Color(0xFF64748B)
                for (i in 0..3) {
                    val y = h * (0.31f + i * 0.06f)
                    drawLine(lineColor, Offset(w * 0.56f, y), Offset(w * 0.90f, y), strokeWidth = 2.2f)
                }
                for (i in 0..4) {
                    val y = h * (0.62f + i * 0.065f)
                    val endX = if (i == 4) w * 0.62f else w * 0.90f
                    drawLine(lineColor.copy(alpha = 0.7f), Offset(w * 0.08f, y), Offset(endX, y), strokeWidth = 2.2f)
                }
            }
            if (sampleLabel.isNotEmpty()) {
                Text(
                    text = sampleLabel,
                    fontSize = 7.sp,
                    color = Color(0xFF64748B),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 2.dp)
                )
            }
        }

        if (showDashedBorder) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    color = Color(0xFF64748B),
                    style = Stroke(
                        width = 1.5f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                    )
                )
            }
        }
    }
}

@Composable
private fun PreviewSpecBadge(text: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.14f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

/**
 * Live Active-Job Page Preview Monitor (used in QueueScreen & Dashboard Active Banner):
 * Renders the exact PDF page currently printing with an animated printhead scan beam!
 */
@Composable
fun LivePrintingPageThumbnail(
    pdfFilePath: String?,
    currentPageZeroBased: Int,
    totalPages: Int,
    isActivelyPrinting: Boolean,
    width: Dp = 74.dp,
    height: Dp = 102.dp,
    modifier: Modifier = Modifier
) {
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(pdfFilePath, currentPageZeroBased) {
        val prev = pageBitmap
        val loaded = if (!pdfFilePath.isNullOrBlank()) {
            loadPdfPageBitmapSafe(File(pdfFilePath), currentPageZeroBased, maxWidth = 240)
        } else null
        pageBitmap = loaded
        if (prev != null && prev != loaded) {
            prev.recycle()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            pageBitmap?.recycle()
            pageBitmap = null
        }
    }

    val transition = rememberInfiniteTransition(label = "scanLine")
    val scanPos by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1600, easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "scanY"
    )

    Box(
        modifier = modifier
            .width(width)
            .height(height)
            .shadow(4.dp, RoundedCornerShape(8.dp))
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White)
            .border(
                width = 1.5.dp,
                color = if (isActivelyPrinting) EmeraldSuccess else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(8.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        val bmp = pageBitmap
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Currently printing page ${currentPageZeroBased + 1}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            ActivePrintingPaperFeedAnimation(size = 52.dp)
        }

        // Animated printhead scan line sweeping across the live page while actively printing
        if (isActivelyPrinting) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val y = size.height * scanPos
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            EmeraldSuccess.copy(alpha = 0.28f),
                            EmeraldSuccess.copy(alpha = 0.75f)
                        ),
                        startY = (y - 24f).coerceAtLeast(0f),
                        endY = y
                    ),
                    topLeft = Offset(0f, (y - 24f).coerceAtLeast(0f)),
                    size = androidx.compose.ui.geometry.Size(size.width, 24f)
                )
                drawLine(
                    color = EmeraldSuccess,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 3f
                )
            }
        }

        // Crisp page badge at bottom
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 4.dp),
            shape = RoundedCornerShape(6.dp),
            color = Color.Black.copy(alpha = 0.74f)
        ) {
            val dispPage = (currentPageZeroBased + 1).coerceIn(1, totalPages.coerceAtLeast(1))
            Text(
                text = "P.$dispPage/$totalPages",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
            )
        }
    }
}

private suspend fun loadPdfPageBitmapSafe(pdfFile: File, pageIndex: Int, maxWidth: Int): Bitmap? =
    withContext(Dispatchers.Default) {
        if (!pdfFile.exists() || pdfFile.length() == 0L) return@withContext null
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val total = renderer.pageCount
            if (total <= 0) return@withContext null
            val safeIdx = pageIndex.coerceIn(0, total - 1)
            page = renderer.openPage(safeIdx)
            val ratio = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.414f
            val w = maxWidth.coerceIn(100, 420)
            val h = (w * ratio).roundToInt().coerceIn(100, 600)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(android.graphics.Color.WHITE)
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
