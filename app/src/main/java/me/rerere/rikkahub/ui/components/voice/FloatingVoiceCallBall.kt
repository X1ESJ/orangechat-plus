/*
 * DeepSky
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package me.rerere.rikkahub.ui.components.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.roundToInt
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Mic01
import me.rerere.rikkahub.service.VoiceCallService

/**
 * 通话缩小化悬浮球：通话进行中（不在通话页时）显示，
 * 可拖动并吸附屏幕左右边缘，点击回到通话页。
 */
@Composable
fun FloatingVoiceCallBall(
    modifier: Modifier = Modifier,
    onOpenCall: (String) -> Unit,
) {
    val activeConvId by VoiceCallService.activeConversationId.collectAsStateWithLifecycle()
    val convId = activeConvId ?: return

    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val screenWidth = with(density) { configuration.screenWidthDp.dp.toPx() }
    val screenHeight = with(density) { configuration.screenHeightDp.dp.toPx() }
    val ballSizePx = with(density) { 56.dp.toPx() }

    var offsetX by remember { mutableFloatStateOf(screenWidth - ballSizePx - with(density) { 12.dp.toPx() }) }
    var offsetY by remember { mutableFloatStateOf(screenHeight * 0.55f) }
    var dragTotal by remember { mutableStateOf(0f) }

    Box(
        modifier = modifier
            .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
            .size(40.dp)
            .clip(CircleShape)
            .background(Color.White)
            .shadow(elevation = 6.dp, shape = CircleShape, clip = false)
            .border(width = 1.dp, color = Color.Black.copy(alpha = 0.12f), shape = CircleShape)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { dragTotal = 0f },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragTotal += abs(dragAmount.x) + abs(dragAmount.y)
                        offsetX = (offsetX + dragAmount.x).coerceIn(0f, screenWidth - ballSizePx)
                        offsetY = (offsetY + dragAmount.y).coerceIn(0f, screenHeight - ballSizePx)
                    },
                    onDragEnd = {
                        // 松手后吸附到最近的屏幕边缘
                        offsetX = if (offsetX < screenWidth / 2f) 0f else screenWidth - ballSizePx
                        // 位移很小视为点击：打开通话页
                        if (dragTotal < 24f) {
                            onOpenCall(convId)
                        }
                    },
                    onDragCancel = {
                        offsetX = if (offsetX < screenWidth / 2f) 0f else screenWidth - ballSizePx
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = HugeIcons.Mic01,
            contentDescription = "打开通话",
            tint = Color.Black,
        )
    }
}
