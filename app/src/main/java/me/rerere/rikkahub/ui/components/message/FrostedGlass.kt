/*
 * DeepSky
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package me.rerere.rikkahub.ui.components.message

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * 聊天背景（壁纸）的模糊位图，由 ChatPage 生成一次后经 CompositionLocal 提供给
 * 所有消息气泡共享，避免每个气泡各自重复模糊（缓存优化，长消息列表不卡顿）。
 */
val LocalFrostedWallpaper = staticCompositionLocalOf<ImageBitmap?> { null }

/** 模糊位图全局缓存：同一背景只模糊一次，滚动/重组直接命中 */
internal val frostedBlurCache = ConcurrentHashMap<String, ImageBitmap>()

/**
 * 生成聊天壁纸的模糊位图（IO 线程，全局缓存）。
 * 背景为本地路径或 http(s) URL 均可（URL 先下载到缓存文件）。
 * 返回 null 表示无壁纸或加载失败（调用方自动降级为纯半透明玻璃）。
 */
@Composable
fun rememberFrostedWallpaper(path: String?): ImageBitmap? {
    val key = path?.trim().orEmpty()
    val cached = if (key.isNotBlank()) frostedBlurCache[key] else null
    var bitmap by remember(key) { mutableStateOf(cached) }

    LaunchedEffect(key) {
        if (key.isBlank() || bitmap != null) return@LaunchedEffect
        val blurred = withContext(Dispatchers.IO) {
            runCatching { loadAndBlur(key) }.getOrNull()
        }
        if (blurred != null) {
            frostedBlurCache[key] = blurred
            bitmap = blurred
        }
    }
    return bitmap
}

/** IO 线程：加载背景位图（限制解码尺寸）并模糊 */
private fun loadAndBlur(source: String): ImageBitmap? {
    val src = if (source.startsWith("http://") || source.startsWith("https://")) {
        // URL 壁纸：下载到临时文件再解码（与 AsyncImage 使用相同网络栈的简化路径）
        val tmp = java.io.File.createTempFile("ds_wall", ".img")
        try {
            val conn = java.net.URL(source).openConnection()
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.getInputStream().use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            tmp
        } catch (e: Exception) {
            tmp.delete()
            return null
        }
    } else {
        java.io.File(source)
    }
    if (!src.exists() || src.length() == 0L) return null

    val options = BitmapFactory.Options().apply {
        // 限制解码尺寸：最长边不超过 1280px，避免大图 OOM/模糊卡顿
        inJustDecodeBounds = true
    }
    BitmapFactory.decodeFile(src.absolutePath, options)
    var sample = 1
    val maxDim = maxOf(options.outWidth, options.outHeight)
    while (maxDim / (sample * 2) >= 1280) sample *= 2
    val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sample }
    val raw = BitmapFactory.decodeFile(src.absolutePath, decodeOptions) ?: return null
    val blurred = blurBitmap(raw, 20f)
    if (source.startsWith("http")) src.delete()
    return blurred
}

/** 生成模糊位图：API 31+ 用 RenderEffect 高斯模糊；低版本降级为缩小放大（不会崩溃） */
internal fun blurBitmap(src: Bitmap, radius: Float): ImageBitmap {
    if (Build.VERSION.SDK_INT >= 31) {
        val renderNode = RenderNode("frosted_blur")
        renderNode.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.MIRROR))
        val recording = renderNode.beginRecording(src.width, src.height)
        recording.drawBitmap(src, 0f, 0f, null)
        renderNode.endRecording()
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawRenderNode(renderNode)
        src.recycle()
        return out.asImageBitmap()
    }
    // 降级：1/4 缩小再放大（廉价模糊）
    val small = Bitmap.createScaledBitmap(
        src,
        (src.width / 4).coerceAtLeast(1),
        (src.height / 4).coerceAtLeast(1),
        true
    )
    val upscaled = Bitmap.createScaledBitmap(small, src.width, src.height, true)
    src.recycle()
    return upscaled.asImageBitmap()
}
