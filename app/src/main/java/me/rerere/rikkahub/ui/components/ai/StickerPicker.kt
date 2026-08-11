// SPDX-License-Identifier: AGPL-3.0-only
/*
 * orangechat-plus
 * 表情包选择面板：从 Supabase Storage 拉取图片并以网格展示
 */
package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.sticker.Sticker
import me.rerere.rikkahub.data.sticker.StickerConfigError
import me.rerere.rikkahub.data.sticker.StickerConfigException
import me.rerere.rikkahub.data.sticker.StickerLoadException
import me.rerere.rikkahub.data.sticker.StickerRepository
import me.rerere.rikkahub.data.sticker.StickerSetting
import me.rerere.rikkahub.ui.context.LocalNavController
import org.koin.compose.koinInject

private val STICKER_GRID_HEIGHT = 280.dp

private sealed interface StickerPickerUiState {
    data object Loading : StickerPickerUiState
    data class Ready(val stickers: List<Sticker>) : StickerPickerUiState
    data class Error(
        val message: String,
        val action: StickerPickerAction,
    ) : StickerPickerUiState
}

private enum class StickerPickerAction {
    OpenSettings,
    Retry,
}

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
    val scope = rememberCoroutineScope()
    var reloadKey by remember { mutableIntStateOf(0) }
    var selectedGroup by remember { mutableStateOf("") }
    // 长按管理：重命名 / 移动 / 删除
    var menuSticker by remember { mutableStateOf<Sticker?>(null) }
    var renameTarget by remember { mutableStateOf<Sticker?>(null) }
    var moveTarget by remember { mutableStateOf<Sticker?>(null) }
    var deleteTarget by remember { mutableStateOf<Sticker?>(null) }
    var managing by remember { mutableStateOf(false) }
    var uiState by remember {
        mutableStateOf<StickerPickerUiState>(StickerPickerUiState.Loading)
    }

    LaunchedEffect(config, reloadKey) {
        // 静默刷新：首次加载（reloadKey==0）才显示 Loading；
        // 重命名/删除/分组切换等后续刷新保持当前列表，避免面板闪回
        if (reloadKey == 0) {
            uiState = StickerPickerUiState.Loading
        }
        config.validationError()?.let { error ->
            uiState = StickerPickerUiState.Error(
                message = when (error) {
                    StickerConfigError.MissingUrl -> context.getString(R.string.sticker_error_missing_url)
                    StickerConfigError.MissingAnonKey -> context.getString(R.string.sticker_error_missing_anon_key)
                    StickerConfigError.MissingBucket -> context.getString(R.string.sticker_error_missing_bucket)
                    StickerConfigError.InvalidUrl -> context.getString(R.string.sticker_error_invalid_url)
                    StickerConfigError.InvalidAnonKey -> context.getString(R.string.sticker_error_invalid_anon_key)
                    StickerConfigError.InvalidBucket -> context.getString(R.string.sticker_error_invalid_bucket)
                },
                action = StickerPickerAction.OpenSettings,
            )
            return@LaunchedEffect
        }
        repository.listStickers(config)
            .onSuccess { uiState = StickerPickerUiState.Ready(it) }
            .onFailure {
                // 已有数据时静默失败（保留旧列表，避免闪回），首次加载失败才显示错误
                if (uiState is StickerPickerUiState.Ready) return@onFailure
                uiState = StickerPickerUiState.Error(
                    message = when (it) {
                        is StickerConfigException -> when (it.error) {
                            StickerConfigError.MissingUrl -> context.getString(R.string.sticker_error_missing_url)
                            StickerConfigError.MissingAnonKey -> context.getString(R.string.sticker_error_missing_anon_key)
                            StickerConfigError.MissingBucket -> context.getString(R.string.sticker_error_missing_bucket)
                            StickerConfigError.InvalidUrl -> context.getString(R.string.sticker_error_invalid_url)
                            StickerConfigError.InvalidAnonKey -> context.getString(R.string.sticker_error_invalid_anon_key)
                            StickerConfigError.InvalidBucket -> context.getString(R.string.sticker_error_invalid_bucket)
                        }
                        is StickerLoadException.NetworkUnavailable -> context.getString(R.string.sticker_error_network_unavailable)
                        is StickerLoadException.Timeout -> context.getString(R.string.sticker_error_timeout)
                        is StickerLoadException.RequestFailed -> context.getString(R.string.sticker_panel_load_failed)
                        else -> context.getString(R.string.sticker_panel_load_failed)
                    },
                    action = if (it is StickerConfigException) {
                        StickerPickerAction.OpenSettings
                    } else {
                        StickerPickerAction.Retry
                    },
                )
            }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        when (val state = uiState) {
            StickerPickerUiState.Loading -> {
                CircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(vertical = 40.dp)
                        .size(28.dp),
                    strokeWidth = 3.dp,
                )
            }

            is StickerPickerUiState.Error -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(vertical = 24.dp, horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    when (state.action) {
                        StickerPickerAction.OpenSettings -> {
                            TextButton(onClick = { navController.navigate(Screen.SettingStickers) }) {
                                Text(stringResource(R.string.sticker_action_open_settings))
                            }
                        }
                        StickerPickerAction.Retry -> {
                            Button(onClick = { reloadKey++ }) {
                                Text(stringResource(R.string.sticker_action_retry))
                            }
                        }
                    }
                }
            }

            is StickerPickerUiState.Ready -> {
                if (state.stickers.isEmpty()) {
                    Text(
                        text = stringResource(R.string.sticker_panel_empty),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(vertical = 32.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    // 分组 tab：全部 + 各顶层文件夹，切换只过滤本地数据、不重新加载（不增加点击步骤）
                    val groups = remember(state.stickers) {
                        listOf("") + state.stickers.map { it.group }.distinct().filter { it.isNotBlank() }
                    }
                    LaunchedEffect(groups) {
                        if (selectedGroup !in groups) selectedGroup = ""
                    }
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        items(groups, key = { it }) { group ->
                            val label = if (group.isEmpty()) {
                                stringResource(R.string.sticker_group_all)
                            } else {
                                group
                            }
                            Surface(
                                onClick = { selectedGroup = group },
                                shape = RoundedCornerShape(50),
                                color = if (selectedGroup == group) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selectedGroup == group) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    val visible = if (selectedGroup.isEmpty()) {
                        state.stickers
                    } else {
                        state.stickers.filter { it.group == selectedGroup }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier.height(STICKER_GRID_HEIGHT),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(visible, key = { it.url }) { sticker ->
                            Box {
                                AsyncImage(
                                    model = sticker.url,
                                    contentDescription = sticker.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .combinedClickable(
                                            onClick = { onStickerSelected(sticker) },
                                            onLongClick = { menuSticker = sticker },
                                        ),
                                )
                                DropdownMenu(
                                    expanded = menuSticker == sticker,
                                    onDismissRequest = { menuSticker = null },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("重命名") },
                                        onClick = {
                                            renameTarget = menuSticker
                                            menuSticker = null
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("移动到分组") },
                                        onClick = {
                                            moveTarget = menuSticker
                                            menuSticker = null
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("删除") },
                                        onClick = {
                                            deleteTarget = menuSticker
                                            menuSticker = null
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 重命名对话框
    renameTarget?.let { target ->
        var newName by remember(target) { mutableStateOf(target.name.substringBeforeLast('.')) }
        val newNameValid = newName.isNotBlank() && newName.all { ch ->
            ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' ||
                ch in "-_.!*'() &$@=;:+,?"
        }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("重命名表情包") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("新名称") },
                    singleLine = true,
                    isError = newName.isNotBlank() && !newNameValid,
                    supportingText = {
                        if (newName.isNotBlank() && !newNameValid) {
                            Text("仅支持字母、数字、- _ . 空格及部分符号（不支持中文）")
                        }
                    },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newNameValid && !managing,
                    onClick = {
                        managing = true
                        scope.launch {
                            repository.renameSticker(config, target.key, newName)
                                .onSuccess {
                                    reloadKey++
                                }
                                .onFailure {
                                    // 失败不覆盖列表（避免面板闪成错误页），仅 Toast 提示
                                    android.widget.Toast.makeText(
                                        context, "重命名失败：${it.message}",
                                        android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            managing = false
                            renameTarget = null
                        }
                    },
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("取消") }
            },
        )
    }

    // 删除确认对话框
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除表情包") },
            text = { Text("确定要从存储桶中彻底删除「${target.name}」吗？此操作不可恢复。") },
            confirmButton = {
                TextButton(
                    enabled = !managing,
                    onClick = {
                        managing = true
                        scope.launch {
                            repository.deleteSticker(config, target.key)
                                .onSuccess {
                                    reloadKey++
                                }
                                .onFailure {
                                    // 失败不覆盖列表（避免面板闪成错误页），仅 Toast 提示
                                    android.widget.Toast.makeText(
                                        context, "删除失败：${it.message}",
                                        android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            managing = false
                            deleteTarget = null
                        }
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }

    // 移动到分组对话框
    moveTarget?.let { target ->
        val groups = remember((uiState as? StickerPickerUiState.Ready)?.stickers) {
            listOf("") + ((uiState as? StickerPickerUiState.Ready)?.stickers
                ?.map { it.group }?.distinct()?.filter { it.isNotBlank() } ?: emptyList())
        }
        AlertDialog(
            onDismissRequest = { moveTarget = null },
            title = { Text("移动到分组") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "「${target.name}」当前分组：${target.group.ifBlank { "根目录" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    groups.forEach { group ->
                        Surface(
                            onClick = {
                                managing = true
                                scope.launch {
                                    repository.moveSticker(config, target.key, group)
                                        .onSuccess { reloadKey++ }
                                        .onFailure {
                                            // 失败不覆盖列表（避免面板闪成错误页），仅 Toast 提示
                                            android.widget.Toast.makeText(
                                                context, "移动失败：${it.message}",
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    managing = false
                                    moveTarget = null
                                }
                            },
                            shape = RoundedCornerShape(50),
                            color = if (target.group == group) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            enabled = !managing,
                        ) {
                            Text(
                                text = group.ifBlank { "根目录" },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (target.group == group) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { moveTarget = null }) { Text("取消") }
            },
        )
    }
}
