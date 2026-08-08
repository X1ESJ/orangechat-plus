// SPDX-License-Identifier: AGPL-3.0-only
/*
 * orangechat-plus
 * 表情包选择面板：从 Supabase Storage 拉取图片并以网格展示
 */
package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.sticker.Sticker
import me.rerere.rikkahub.data.sticker.StickerRepository
import me.rerere.rikkahub.data.sticker.StickerSetting
import me.rerere.rikkahub.ui.context.LocalNavController
import org.koin.compose.koinInject

private val STICKER_GRID_HEIGHT = 280.dp

/**
 * 表情包选择面板。
 *
 * @param config 表情包来源配置（Supabase Storage）
 * @param onStickerSelected 点击表情包后的回调（返回选中的表情包）
 */
@Composable
fun StickerPicker(
    config: StickerSetting,
    onStickerSelected: (Sticker) -> Unit,
    modifier: Modifier = Modifier,
) {
    val repository = koinInject<StickerRepository>()
    val navController = LocalNavController.current
    val context = LocalContext.current
    var stickers by remember { mutableStateOf<List<Sticker>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(config) {
        stickers = null
        error = null
        if (!config.isConfigured()) {
            error = context.getString(R.string.sticker_panel_not_configured)
            return@LaunchedEffect
        }
        repository.listStickers(config)
            .onSuccess { stickers = it }
            .onFailure { error = context.getString(R.string.sticker_panel_load_failed) }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        val currentStickers = stickers
        val currentError = error
        when {
            currentError != null -> {
                Text(
                    text = currentError,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(vertical = 32.dp)
                        .clickable {
                            navController.navigate(Screen.SettingStickers)
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }

            currentStickers == null -> {
                CircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(vertical = 40.dp)
                        .size(28.dp),
                    strokeWidth = 3.dp,
                )
            }

            currentStickers.isEmpty() -> {
                Text(
                    text = stringResource(R.string.sticker_panel_empty),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(vertical = 32.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier.height(STICKER_GRID_HEIGHT),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(currentStickers, key = { it.url }) { sticker ->
                        AsyncImage(
                            model = sticker.url,
                            contentDescription = sticker.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable { onStickerSelected(sticker) },
                        )
                    }
                }
            }
        }
    }
}
