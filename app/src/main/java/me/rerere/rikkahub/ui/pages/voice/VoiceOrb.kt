/*
 * DeepSky
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package me.rerere.rikkahub.ui.pages.voice

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 声波光晕 + 双星公转 (DeepSky 语音通话主视觉)
 *
 * - 中心：声波光晕（多层扩散圆环 + 中心光斑），随声音强度明暗呼吸
 * - 两颗星：沿轨道缓慢公转（180° 对称），亮度与大小随声音强度呼吸
 * - 说话/聆听时呼吸更快更亮，Processing 时公转更快
 */
@Composable
fun VoiceOrb(
    modifier: Modifier = Modifier,
    amplitudes: List<Float> = emptyList(),
    status: VoiceCallStatus = VoiceCallStatus.Idle,
    baseColor: Color = Color(0xFF4FC3F7), // 天蓝色
    accentColor: Color = Color.White,
    size: Dp = 240.dp,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "voice_orb")

    // 公转速度: Processing 时更快, 营造"在思考"的感觉
    val rotationDurationMs = when (status) {
        VoiceCallStatus.Processing -> 4000
        VoiceCallStatus.Speaking -> 6000
        VoiceCallStatus.Listening -> 10000
        else -> 14000
    }
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(rotationDurationMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "rotation"
    )

    // 呼吸缩放
    val breatheDurationMs = when (status) {
        VoiceCallStatus.Processing -> 1200
        VoiceCallStatus.Speaking -> 1800
        VoiceCallStatus.Listening -> 2400
        else -> 4000
    }
    val breathe by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(breatheDurationMs, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathe"
    )

    // 振幅 -> 强度
    val currentAmplitude = if (amplitudes.isNotEmpty()) {
        amplitudes.takeLast(4).average().toFloat()
    } else {
        0f
    }
    val intensity = when (status) {
        VoiceCallStatus.Listening -> (currentAmplitude * 0.8f + 0.15f).coerceIn(0.15f, 0.8f)
        VoiceCallStatus.Speaking -> 0.5f + (currentAmplitude * 0.3f)
        VoiceCallStatus.Processing -> 0.25f
        VoiceCallStatus.Error -> 0.1f
        VoiceCallStatus.Idle -> 0.08f
    }

    // 随声音明暗呼吸：振幅越高越亮越大
    val glow = (intensity * breathe).coerceIn(0f, 1f)

    Canvas(
        modifier = modifier.size(size)
    ) {
        val canvasSize = this.size.minDimension
        val center = Offset(canvasSize / 2, canvasSize / 2)
        val baseRadius = canvasSize / 2 * 0.62f

        // ── 声波光晕：多层扩散圆环 + 中心光斑 ──
        // 中心光斑（径向渐变，随声音呼吸）
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    accentColor.copy(alpha = 0.5f * (0.4f + glow)),
                    accentColor.copy(alpha = 0.15f),
                    Color.Transparent
                ),
                center = center,
                radius = baseRadius * (0.55f + glow * 0.2f) * breathe
            ),
            radius = baseRadius * (0.55f + glow * 0.2f) * breathe,
            center = center
        )

        // 声波扩散环（3 层，从中心向外扩散，随声音增强）
        val ringCount = 3
        for (i in 0 until ringCount) {
            val phase = ((rotation / 360f + i.toFloat() / ringCount) % 1f)
            val ringRadius = baseRadius * (0.4f + phase * 0.85f + glow * 0.25f) * breathe
            val ringAlpha = (1f - phase) * 0.45f * (0.3f + glow)
            drawCircle(
                color = baseColor.copy(alpha = ringAlpha.coerceIn(0f, 0.45f)),
                radius = ringRadius,
                center = center,
                style = Stroke(width = 2.5f)
            )
        }

        // 底层柔光（极淡，保持整体发光感）
        drawCircle(
            color = baseColor.copy(alpha = (0.04f + glow * 0.10f).coerceAtMost(0.18f)),
            radius = baseRadius * (1.4f + glow * 0.2f),
            center = center
        )

        // ── 两颗星：沿轨道缓慢公转（180° 对称），随声音明暗呼吸 ──
        val orbitRadius = baseRadius * (0.78f + glow * 0.12f) * breathe
        val starSize = (canvasSize * (0.022f + glow * 0.030f)).coerceAtLeast(4f)
        for (i in 0 until 2) {
            val angleDeg = rotation + i * 180f
            val rad = Math.toRadians(angleDeg.toDouble())
            val pos = Offset(
                center.x + (cos(rad) * orbitRadius).toFloat(),
                center.y + (sin(rad) * orbitRadius).toFloat()
            )
            drawStar(
                center = pos,
                radius = starSize,
                color = accentColor.copy(alpha = (0.55f + glow * 0.45f).coerceIn(0f, 1f)),
                rotationDeg = angleDeg
            )
        }
    }
}

/** 绘制五角星（尖角朝上，可旋转） */
private fun DrawScope.drawStar(
    center: Offset,
    radius: Float,
    color: Color,
    rotationDeg: Float,
) {
    val path = Path()
    val points = 5
    val innerRadius = radius * 0.5f
    for (i in 0 until points * 2) {
        val r = if (i % 2 == 0) radius else innerRadius
        val a = Math.toRadians((rotationDeg + i * 180.0 / points).toDouble())
        val x = center.x + (cos(a) * r).toFloat()
        val y = center.y + (sin(a) * r).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, color)
}
