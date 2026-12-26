package com.swiftprint.pro.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.swiftprint.pro.ui.theme.AmberWarning
import com.swiftprint.pro.ui.theme.CoralError
import com.swiftprint.pro.ui.theme.EmeraldSuccess
import com.swiftprint.pro.ui.theme.IndigoPrimary

/**
 * Smooth Compose Canvas pulsing radar rings + rotating sweep beam for Wi-Fi mDNS printer scanning.
 */
@Composable
fun DiscoveryRadarAnimation(
    modifier: Modifier = Modifier,
    size: Dp = 112.dp,
    accentColor: Color = IndigoPrimary
) {
    val transition = rememberInfiniteTransition(label = "radar")
    val pulse1 by transition.animateFloat(
        initialValue = 0.15f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse1"
    )
    val pulse2 by transition.animateFloat(
        initialValue = 0.15f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1800, delayMillis = 900, easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "pulse2"
    )
    val sweepAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep"
    )

    Canvas(modifier = modifier.size(size)) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val maxRadius = this.size.minDimension / 2f

        // Static reference rings
        drawCircle(color = accentColor.copy(alpha = 0.14f), radius = maxRadius * 0.95f, style = Stroke(2f))
        drawCircle(color = accentColor.copy(alpha = 0.18f), radius = maxRadius * 0.62f, style = Stroke(2f))

        // Expanding radar ripples
        drawCircle(
            color = accentColor.copy(alpha = (1f - pulse1) * 0.55f),
            radius = maxRadius * pulse1,
            style = Stroke(width = 3.5f)
        )
        drawCircle(
            color = accentColor.copy(alpha = (1f - pulse2) * 0.55f),
            radius = maxRadius * pulse2,
            style = Stroke(width = 3.5f)
        )

        // Rotating sweep arc
        rotate(degrees = sweepAngle, pivot = center) {
            drawArc(
                brush = Brush.sweepGradient(
                    0.0f to Color.Transparent,
                    0.75f to Color.Transparent,
                    1.0f to accentColor.copy(alpha = 0.45f)
                ),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = true,
                topLeft = Offset(center.x - maxRadius, center.y - maxRadius),
                size = Size(maxRadius * 2f, maxRadius * 2f)
            )
        }

        // Center beacon dot
        drawCircle(color = accentColor, radius = maxRadius * 0.14f, center = center)
        drawCircle(color = Color.White, radius = maxRadius * 0.05f, center = center)
    }
}

/**
 * Animated circular gauge for PDF optimization & compression progress.
 */
@Composable
fun OptimizationProgressRing(
    progressPercent: Int,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    accentColor: Color = IndigoPrimary
) {
    val animatedProgress by animateFloatAsState(
        targetValue = (progressPercent.coerceIn(0, 100)) / 100f,
        animationSpec = tween(450, easing = FastOutSlowInEasing),
        label = "optProgress"
    )
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(size)) {
            val stroke = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
            val pad = 4.dp.toPx()
            val arcSize = Size(this.size.width - pad * 2, this.size.height - pad * 2)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(pad, pad),
                size = arcSize,
                style = stroke
            )
            drawArc(
                color = accentColor,
                startAngle = -90f,
                sweepAngle = animatedProgress * 360f,
                useCenter = false,
                topLeft = Offset(pad, pad),
                size = arcSize,
                style = stroke
            )
        }
        Text(
            text = "${progressPercent.coerceIn(0, 100)}%",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = accentColor
        )
    }
}

/**
 * Animated paper-feed graphic for active printing jobs.
 */
@Composable
fun ActivePrintingPaperFeedAnimation(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp
) {
    val transition = rememberInfiniteTransition(label = "paperFeed")
    val feedShift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1350, easing = FastOutSlowInEasing),
            RepeatMode.Restart
        ),
        label = "feedShift"
    )
    val ledAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(550), RepeatMode.Reverse),
        label = "ledBlink"
    )

    val bodyColor = MaterialTheme.colorScheme.primary
    val slotColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        // Top paper input tray
        drawRoundRect(
            color = Color(0xFFE2E8F0),
            topLeft = Offset(w * 0.28f, h * 0.08f),
            size = Size(w * 0.44f, h * 0.24f),
            cornerRadius = CornerRadius(4f, 4f)
        )

        // Printer body
        drawRoundRect(
            color = bodyColor,
            topLeft = Offset(w * 0.10f, h * 0.28f),
            size = Size(w * 0.80f, h * 0.36f),
            cornerRadius = CornerRadius(10f, 10f)
        )

        // Emerald activity LED
        drawCircle(
            color = EmeraldSuccess.copy(alpha = ledAlpha),
            radius = w * 0.045f,
            center = Offset(w * 0.78f, h * 0.40f)
        )

        // Output slot shadow
        drawRoundRect(
            color = slotColor,
            topLeft = Offset(w * 0.20f, h * 0.56f),
            size = Size(w * 0.60f, h * 0.06f),
            cornerRadius = CornerRadius(3f, 3f)
        )

        // Moving printed sheet emerging from slot
        val sheetH = h * (0.14f + 0.24f * feedShift)
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.25f, h * 0.58f),
            size = Size(w * 0.50f, sheetH),
            cornerRadius = CornerRadius(3f, 3f)
        )
        drawRoundRect(
            color = Color(0xFFCBD5E1),
            topLeft = Offset(w * 0.25f, h * 0.58f),
            size = Size(w * 0.50f, sheetH),
            cornerRadius = CornerRadius(3f, 3f),
            style = Stroke(width = 1.5f)
        )

        // Animated printed text lines on emerging sheet
        if (feedShift > 0.25f) {
            drawLine(
                color = bodyColor.copy(alpha = 0.6f),
                start = Offset(w * 0.32f, h * 0.65f),
                end = Offset(w * 0.68f, h * 0.65f),
                strokeWidth = 2.5f
            )
        }
        if (feedShift > 0.55f) {
            drawLine(
                color = bodyColor.copy(alpha = 0.45f),
                start = Offset(w * 0.32f, h * 0.72f),
                end = Offset(w * 0.58f, h * 0.72f),
                strokeWidth = 2.5f
            )
        }
    }
}

/**
 * Smooth shimmer skeleton while PDF page thumbnails render.
 */
@Composable
fun ShimmerThumbnailPlaceholder(
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val translate by transition.animateFloat(
        initialValue = -200f,
        targetValue = 600f,
        animationSpec = infiniteRepeatable(tween(1150, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerX"
    )
    val base = MaterialTheme.colorScheme.surfaceVariant
    val highlight = MaterialTheme.colorScheme.surface
    val brush = Brush.linearGradient(
        colors = listOf(base, highlight, base),
        start = Offset(translate, 0f),
        end = Offset(translate + 220f, 220f)
    )
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(brush)
    )
}

/**
 * Attention-grabbing pulsing amber/red status pill for faults, paper-out, or Wi-Fi recovery.
 */
@Composable
fun PulsingFaultStatusPill(
    label: String,
    isCritical: Boolean = true,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "faultPulse")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "dotAlpha"
    )
    val accent = if (isCritical) CoralError else AmberWarning
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(accent.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = alpha))
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = accent
        )
    }
}

/**
 * Clear animated diagram illustrating how to flip and reinsert the paper stack for Smart Manual Duplex.
 */
@Composable
fun ManualDuplexFlipIllustration(
    modifier: Modifier = Modifier,
    size: Dp = 84.dp
) {
    val transition = rememberInfiniteTransition(label = "duplexFlip")
    val flipProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1800, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "flipAnim"
    )
    val primary = MaterialTheme.colorScheme.primary
    val accent = EmeraldSuccess

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        // Stack of printed sheets
        val stackOffset = flipProgress * 10f
        drawRoundRect(
            color = primary.copy(alpha = 0.25f),
            topLeft = Offset(w * 0.16f, h * 0.52f),
            size = Size(w * 0.68f, h * 0.24f),
            cornerRadius = CornerRadius(6f, 6f)
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.20f, h * 0.44f - stackOffset),
            size = Size(w * 0.60f, h * 0.22f),
            cornerRadius = CornerRadius(6f, 6f)
        )
        drawRoundRect(
            color = primary,
            topLeft = Offset(w * 0.20f, h * 0.44f - stackOffset),
            size = Size(w * 0.60f, h * 0.22f),
            cornerRadius = CornerRadius(6f, 6f),
            style = Stroke(width = 2.5f)
        )

        // Curved flip arrow above stack
        drawArc(
            color = accent,
            startAngle = 195f,
            sweepAngle = 150f,
            useCenter = false,
            topLeft = Offset(w * 0.22f, h * 0.10f),
            size = Size(w * 0.56f, h * 0.34f),
            style = Stroke(width = 4f, cap = StrokeCap.Round)
        )
        val arrowTip = Offset(w * 0.77f, h * 0.25f)
        val arrowPath = Path().apply {
            moveTo(arrowTip.x, arrowTip.y)
            lineTo(arrowTip.x - 10f, arrowTip.y - 6f)
            lineTo(arrowTip.x - 5f, arrowTip.y + 8f)
            close()
        }
        drawPath(path = arrowPath, color = accent)
    }
}
