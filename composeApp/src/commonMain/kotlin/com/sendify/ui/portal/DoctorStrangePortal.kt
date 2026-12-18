package com.sendify.ui.portal

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sendify.model.PortalDirection
import com.sendify.model.PortalPhase
import com.sendify.model.TransferKind
import com.sendify.ui.theme.AccentPalette
import com.sendify.ui.theme.LocalAccentPalette
import com.sendify.ui.theme.SendifyColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

private data class BallisticSpark(
    val startPhase: Float,
    val speed: Float,
    val length: Float,
    val radialLift: Float,
    val thickness: Float,
    val hot: Boolean
)

/**
 * 3-Layer 3D Perspective Portal:
 *  Layer 1 (Back): Dimensional elliptical aperture void, receding depth rings, and back half of the rim (180°..360°).
 *  Layer 2 (Mid):  File/text card physically clipped against the portal plane so it visibly enters INTO (Sender)
 *                  or emerges OUT OF (Receiver) the spatial opening along a smooth cubic/spring curve.
 *  Layer 3 (Front): Front lip of the elliptical rim (0°..180°), crisp progress arc, and fine tangential sparks.
 */
@Composable
fun DoctorStrangePortal(
    direction: PortalDirection,
    phase: PortalPhase,
    progress: Float,
    speedBytesPerSec: Long,
    itemName: String,
    itemKind: TransferKind,
    previewText: String?,
    modifier: Modifier = Modifier
) {
    var animTime by remember { mutableFloatStateOf(0f) }
    var completionRipple by remember { mutableFloatStateOf(0f) }
    val palette = LocalAccentPalette.current

    val sparks = remember {
        List(52) { i ->
            val h = ((i * 1103515245 + 12345) ushr 16) and 0x7FFF
            val f1 = (h % 100) / 100f
            val f2 = ((h / 100) % 100) / 100f
            BallisticSpark(
                startPhase = (i.toFloat() / 52f) * (2f * PI.toFloat()),
                speed = 0.7f + f1 * 0.85f,
                length = 7f + f2 * 15f,
                radialLift = 4f + f1 * 12f,
                thickness = 1.1f + f2 * 1.4f,
                hot = i % 4 == 0
            )
        }
    }

    val speedFactor = remember(speedBytesPerSec, phase) {
        when (phase) {
            PortalPhase.OPENING -> 0.85f
            PortalPhase.TRANSFERRING -> {
                val mbps = (speedBytesPerSec / (1024f * 1024f)).coerceIn(0f, 120f)
                1.0f + (mbps / 45f).coerceIn(0f, 1.8f)
            }
            PortalPhase.COMPLETED -> 0.35f
            else -> 0.2f
        }
    }

    LaunchedEffect(phase, speedFactor) {
        var lastNanos = 0L
        completionRipple = if (phase == PortalPhase.COMPLETED) 0.01f else 0f
        while (true) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    animTime += dt * speedFactor
                    if (phase == PortalPhase.COMPLETED && completionRipple < 1f) {
                        completionRipple = (completionRipple + dt * 1.5f).coerceAtMost(1f)
                    }
                }
                lastNanos = now
            }
        }
    }

    val targetOpen = when (phase) {
        PortalPhase.OPENING -> 0.85f
        PortalPhase.TRANSFERRING -> 1.0f
        PortalPhase.COMPLETED -> 0.0f
        PortalPhase.FAILED, PortalPhase.CANCELLED -> 0.0f
    }

    val openScale by animateFloatAsState(
        targetValue = targetOpen,
        animationSpec = spring(
            dampingRatio = 0.78f,
            stiffness = Spring.StiffnessLow
        )
    )

    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)
    )

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        // LAYER 1: Back depth void + receding spatial rings + back rim (upper arc 180°..360°)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val portalCenter = Offset(size.width / 2f, size.height * 0.62f)
            val rx = size.width * 0.40f * openScale
            val ry = rx * 0.34f

            if (rx > 3f) {
                val ovalRect = Rect(
                    left = portalCenter.x - rx,
                    top = portalCenter.y - ry,
                    right = portalCenter.x + rx,
                    bottom = portalCenter.y + ry
                )
                val ovalPath = Path().apply { addOval(ovalRect) }

                // Deep clean spatial interior (zero muddy glow)
                drawPath(
                    path = ovalPath,
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF141118),
                            Color(0xFF07070A),
                            Color(0xFF000000)
                        ),
                        center = portalCenter,
                        radius = rx
                    )
                )

                // Receding 3D depth rings inside the clipped aperture
                clipPath(ovalPath) {
                    val ringCount = 5
                    for (rIdx in 0 until ringCount) {
                        val rawT = (animTime * 0.55f + rIdx.toFloat() / ringCount) % 1f
                        val depthT = if (direction == PortalDirection.SENDING) rawT else (1f - rawT)
                        val scale = 1.0f - depthT * 0.78f
                        val depthOffsetY = depthT * ry * 0.55f
                        val ringAlpha = (sin(depthT * PI.toFloat()) * 0.36f).coerceIn(0f, 0.36f)
                        drawOval(
                            color = palette.primaryDark.copy(alpha = ringAlpha),
                            topLeft = Offset(
                                portalCenter.x - rx * scale,
                                portalCenter.y - ry * scale + depthOffsetY
                            ),
                            size = Size(rx * 2f * scale, ry * 2f * scale),
                            style = Stroke(width = 1.25f)
                        )
                    }
                }

                // Back half of the crisp rim (180° to 360° — sits BEHIND the traversing file card)
                drawArc(
                    color = palette.portalRim.copy(alpha = 0.88f),
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(ovalRect.left, ovalRect.top),
                    size = ovalRect.size,
                    style = Stroke(width = 3.2f, cap = StrokeCap.Round)
                )
                drawArc(
                    color = palette.portalCore.copy(alpha = 0.9f),
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(ovalRect.left, ovalRect.top),
                    size = ovalRect.size,
                    style = Stroke(width = 1.2f, cap = StrokeCap.Round)
                )

                // Fine sparks on the BACK rim
                drawRimSparks(
                    sparks = sparks,
                    center = portalCenter,
                    rx = rx,
                    ry = ry,
                    animTime = animTime,
                    direction = direction,
                    frontHalf = false,
                    palette = palette
                )
            }

            // Crisp expanding completion ring (no glow cloud)
            if (phase == PortalPhase.COMPLETED && completionRipple > 0f && completionRipple < 1f) {
                val rr = size.minDimension * (0.14f + 0.32f * easeOutCubic(completionRipple))
                val alpha = (1f - completionRipple).coerceIn(0f, 1f) * 0.75f
                drawCircle(
                    color = palette.primaryDark.copy(alpha = alpha),
                    radius = rr,
                    center = Offset(size.width / 2f, size.height * 0.50f),
                    style = Stroke(width = 2.2f * (1f - completionRipple) + 0.8f)
                )
            }
        }

        // LAYER 2: Clipped file card physically crossing the portal mouth!
        if (phase == PortalPhase.OPENING || phase == PortalPhase.TRANSFERRING) {
            // Smooth 1.75s cycle per crossing with natural ease-in (suction) or ease-out (emergence)
            val cycleDuration = 1.75f
            val u = if (phase == PortalPhase.OPENING) 0.0f else ((animTime / cycleDuration) % 1f)

            val cardOffsetY: Float
            val cardScale: Float
            val cardTiltX: Float
            val cardAlpha: Float

            if (direction == PortalDirection.SENDING) {
                // Starts poised above the portal, pauses briefly (0..0.15), then smoothly dives INTO the mouth (0.15..0.88)
                val moveT = ((u - 0.12f) / 0.76f).coerceIn(0f, 1f)
                val eased = easeInOutCubic(moveT)
                // From -88px above portal down to +96px inside portal mouth (clipped cleanly at the front lip!)
                cardOffsetY = -88f + eased * 184f
                cardScale = 1.0f - eased * 0.24f
                cardTiltX = eased * 24f
                cardAlpha = when {
                    u < 0.12f -> easeOutCubic(u / 0.12f)
                    u > 0.88f -> 0f
                    else -> 1f
                }
            } else {
                // Receiver: starts hidden inside the portal mouth, smoothly RISES OUT with fluid spring deceleration!
                val moveT = (u / 0.74f).coerceIn(0f, 1f)
                val eased = easeOutCubic(moveT)
                // From +96px inside portal mouth up to -84px poised clearly above the portal
                cardOffsetY = 96f - eased * 180f
                cardScale = 0.76f + eased * 0.24f
                cardTiltX = (1f - eased) * -22f
                cardAlpha = when {
                    u > 0.82f -> (1f - (u - 0.82f) / 0.18f).coerceIn(0f, 1f)
                    else -> 1f
                }
            }

            // Clip everything BELOW the front elliptical lip of the portal so the card truly enters/exits the opening!
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        val portalCenterY = size.height * 0.62f
                        val rx = size.width * 0.40f * openScale
                        val ry = rx * 0.34f
                        val clipRegion = Path().apply {
                            // Top open area above the portal + the front curved bowl of the ellipse
                            moveTo(0f, 0f)
                            lineTo(size.width, 0f)
                            lineTo(size.width, portalCenterY)
                            lineTo(size.width / 2f + rx, portalCenterY)
                            arcTo(
                                rect = Rect(
                                    left = size.width / 2f - rx,
                                    top = portalCenterY - ry,
                                    right = size.width / 2f + rx,
                                    bottom = portalCenterY + ry
                                ),
                                startAngleDegrees = 0f,
                                sweepAngleDegrees = 180f,
                                forceMoveTo = false
                            )
                            lineTo(0f, portalCenterY)
                            close()
                        }
                        clipPath(clipRegion) {
                            this@drawWithContent.drawContent()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                PortalPayloadCard(
                    name = itemName,
                    kind = itemKind,
                    previewText = previewText,
                    direction = direction,
                    modifier = Modifier.graphicsLayer {
                        // Position centered over the portal mouth (offset slightly down to align with 0.62f)
                        translationY = (size.height * 0.12f) + cardOffsetY
                        scaleX = cardScale
                        scaleY = cardScale
                        rotationX = cardTiltX
                        cameraDistance = 14f * density
                        alpha = cardAlpha
                    }
                )
            }
        }

        // LAYER 3: Front lip of the rim (0°..180° — sits IN FRONT of the crossing card) + progress + front sparks
        Canvas(modifier = Modifier.fillMaxSize()) {
            val portalCenter = Offset(size.width / 2f, size.height * 0.62f)
            val rx = size.width * 0.40f * openScale
            val ry = rx * 0.34f

            if (rx > 3f) {
                val ovalRect = Rect(
                    left = portalCenter.x - rx,
                    top = portalCenter.y - ry,
                    right = portalCenter.x + rx,
                    bottom = portalCenter.y + ry
                )

                // Front half of the fiery rim
                drawArc(
                    color = palette.portalRim,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(ovalRect.left, ovalRect.top),
                    size = ovalRect.size,
                    style = Stroke(width = 3.8f, cap = StrokeCap.Round)
                )
                drawArc(
                    color = palette.portalCore,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(ovalRect.left, ovalRect.top),
                    size = ovalRect.size,
                    style = Stroke(width = 1.4f, cap = StrokeCap.Round)
                )

                // Crisp progress sweep around the full ellipse
                drawArc(
                    color = palette.primaryDark,
                    startAngle = -90f,
                    sweepAngle = 360f * animatedProgress,
                    useCenter = false,
                    topLeft = Offset(ovalRect.left - 5f, ovalRect.top - 5f),
                    size = Size(ovalRect.width + 10f, ovalRect.height + 10f),
                    style = Stroke(width = 2.0f, cap = StrokeCap.Round)
                )

                // Fine sparks on the FRONT rim
                drawRimSparks(
                    sparks = sparks,
                    center = portalCenter,
                    rx = rx,
                    ry = ry,
                    animTime = animTime,
                    direction = direction,
                    frontHalf = true,
                    palette = palette
                )
            }
        }

        // Completed / Error crisp badge
        if (phase == PortalPhase.COMPLETED) {
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(palette.primaryDark),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Terminé",
                    tint = palette.onPrimaryDark,
                    modifier = Modifier.size(34.dp)
                )
            }
        } else if (phase == PortalPhase.FAILED || phase == PortalPhase.CANCELLED) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(SendifyColors.DangerRed.copy(alpha = 0.16f))
                    .border(1.dp, SendifyColors.DangerRed, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = "Annulé",
                    tint = SendifyColors.DangerRed,
                    modifier = Modifier.size(32.dp)
                )
            }
        }
    }
}

private fun DrawScope.drawRimSparks(
    sparks: List<BallisticSpark>,
    center: Offset,
    rx: Float,
    ry: Float,
    animTime: Float,
    direction: PortalDirection,
    frontHalf: Boolean,
    palette: AccentPalette
) {
    val dir = if (direction == PortalDirection.SENDING) 1f else -1f
    val twoPi = (2.0 * PI).toFloat()

    for (spark in sparks) {
        val theta = (spark.startPhase + animTime * 2.4f * spark.speed * dir) % twoPi
        val normTheta = if (theta < 0f) theta + twoPi else theta
        val isFront = normTheta in 0f..PI.toFloat()
        if (isFront != frontHalf) continue

        val cosT = cos(normTheta)
        val sinT = sin(normTheta)

        // Point on the 3D perspective ellipse
        val px = center.x + cosT * rx
        val py = center.y + sinT * ry

        // Tangent to ellipse: dx = -rx * sin(t), dy = ry * cos(t)
        val dx = -rx * sinT * dir
        val dy = ry * cosT * dir
        val mag = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
        val tx = dx / mag
        val ty = dy / mag

        // Subtle outward centrifugal arc + slight lift
        val outX = cosT * 0.25f
        val outY = sinT * 0.25f - 0.12f

        val ex = px + (tx + outX) * spark.length
        val ey = py + (ty + outY) * spark.length

        val flicker = 0.45f + 0.55f * ((sin(animTime * 9f + spark.startPhase * 3f) + 1f) / 2f)
        val color = if (spark.hot) palette.portalCore else palette.portalSpark

        drawLine(
            color = color.copy(alpha = flicker.coerceIn(0.25f, 0.95f)),
            start = Offset(px, py),
            end = Offset(ex, ey),
            strokeWidth = spark.thickness,
            cap = StrokeCap.Round
        )
    }
}

private fun easeOutCubic(t: Float): Float {
    val inv = 1f - t.coerceIn(0f, 1f)
    return 1f - inv * inv * inv
}

private fun easeInOutCubic(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x < 0.5f) 4f * x * x * x else 1f - ((-2f * x + 2f).pow(3)) / 2f
}

@Composable
private fun PortalPayloadCard(
    name: String,
    kind: TransferKind,
    previewText: String?,
    direction: PortalDirection,
    modifier: Modifier = Modifier
) {
    val palette = LocalAccentPalette.current
    Row(
        modifier = modifier
            .widthIn(min = 160.dp, max = 230.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xF51C1C1E))
            .border(0.75.dp, Color(0x33FFFFFF), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(palette.primaryDark.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (kind == TransferKind.TEXT) {
                    Icons.Rounded.Description
                } else {
                    Icons.AutoMirrored.Rounded.InsertDriveFile
                },
                contentDescription = null,
                tint = palette.primaryDark,
                modifier = Modifier.size(18.dp)
            )
        }
        Column(modifier = Modifier.weight(1f, fill = false)) {
            Text(
                text = if (direction == PortalDirection.SENDING) "Envoi" else "Réception",
                style = MaterialTheme.typography.labelSmall,
                color = palette.primaryDark,
                fontSize = 10.sp
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = if (kind == TransferKind.TEXT && !previewText.isNullOrBlank()) previewText else name,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 13.sp
            )
        }
    }
}
