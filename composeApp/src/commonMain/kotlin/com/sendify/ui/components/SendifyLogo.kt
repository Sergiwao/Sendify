package com.sendify.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import com.sendify.ui.theme.SendifyColors

/**
 * Geometric Sendify aperture logo:
 * Two precision counter-balanced portal arcs framing a minimal directional core.
 * Crisp at all sizes (20dp toolbar, 64dp launch mark, 108dp adaptive icon).
 */
@Composable
fun SendifyLogo(
    modifier: Modifier = Modifier,
    accentColor: Color = SendifyColors.AccentAmber,
    coreColor: Color = Color.White,
    animateOnMount: Boolean = false
) {
    val progress = remember { Animatable(if (animateOnMount) 0f else 1f) }
    val spin = remember { Animatable(if (animateOnMount) -42f else 0f) }

    LaunchedEffect(animateOnMount) {
        if (animateOnMount) {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    LaunchedEffect(animateOnMount) {
        if (animateOnMount) {
            spin.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.78f,
                    stiffness = Spring.StiffnessLow
                )
            )
        }
    }

    Canvas(modifier = modifier) {
        val w = size.minDimension
        val center = Offset(size.width / 2f, size.height / 2f)
        val strokeWidth = w * 0.105f
        val outerR = (w * 0.42f)
        val innerR = (w * 0.27f)
        val p = progress.value.coerceIn(0f, 1f)

        rotate(degrees = spin.value, pivot = center) {
            // Outer upper-right aperture arc
            drawArc(
                color = accentColor,
                startAngle = -55f,
                sweepAngle = 155f * p,
                useCenter = false,
                topLeft = Offset(center.x - outerR, center.y - outerR),
                size = Size(outerR * 2f, outerR * 2f),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )

            // Outer lower-left aperture arc
            drawArc(
                color = accentColor,
                startAngle = 125f,
                sweepAngle = 155f * p,
                useCenter = false,
                topLeft = Offset(center.x - outerR, center.y - outerR),
                size = Size(outerR * 2f, outerR * 2f),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )

            // Subtle inner precision ring segment
            drawArc(
                color = coreColor.copy(alpha = 0.88f * p),
                startAngle = 210f,
                sweepAngle = 110f * p,
                useCenter = false,
                topLeft = Offset(center.x - innerR, center.y - innerR),
                size = Size(innerR * 2f, innerR * 2f),
                style = Stroke(width = strokeWidth * 0.68f, cap = StrokeCap.Round)
            )

            drawArc(
                color = coreColor.copy(alpha = 0.88f * p),
                startAngle = 30f,
                sweepAngle = 110f * p,
                useCenter = false,
                topLeft = Offset(center.x - innerR, center.y - innerR),
                size = Size(innerR * 2f, innerR * 2f),
                style = Stroke(width = strokeWidth * 0.68f, cap = StrokeCap.Round)
            )
        }

        // Minimal central portal dot
        drawCircle(
            color = accentColor.copy(alpha = p),
            radius = w * 0.085f * p,
            center = center
        )
    }
}

/**
 * Apple-style immediate physical press compression (scale 0.97 on touch-down).
 */
fun Modifier.tactilePress(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.965f
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = 620f
        )
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
