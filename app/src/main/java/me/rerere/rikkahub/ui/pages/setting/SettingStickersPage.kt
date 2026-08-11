// SPDX-License-Identifier: AGPL-3.0-only
/*
 * orangechat-plus
 * 表情包设置页：配置 Supabase Storage 来源（仅 anon public key）
 */
package me.rerere.rikkahub.ui.pages.setting

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Upload01
import me.rerere.hugeicons.stroke.View
import me.rerere.hugeicons.stroke.ViewOff
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.sticker.StickerRepository
import me.rerere.rikkahub.data.sticker.StickerSetting
import me.rerere.rikkahub.data.sticker.sanitizeAnonKey
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus
import org.koin.compose.koinInject

/** 输入停顿多久后自动落盘（毫秒），避免每敲一个字符就写一次 DataStore 导致卡顿 */
private const val STICKER_SETTING_SAVE_DEBOUNCE_MS = 400L

@Composable
fun SettingStickersPage() {
    val settingsStore = koinInject<SettingsStore>()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    val stickerSetting = settings.stickerSetting
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var anonKeyVisible by remember { mutableStateOf(false) }

    // 本地编辑状态：输入只改内存，不触写盘与全局 settingsFlow 重组，彻底消除输入卡顿
    var url by remember { mutableStateOf(stickerSetting.supabaseUrl) }
    var anonKey by remember { mutableStateOf(stickerSetting.anonKey) }
    var bucket by remember { mutableStateOf(stickerSetting.bucketName) }

    // 上传表情包
    val repository = koinInject<StickerRepository>()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var uploading by remember { mutableStateOf(false) }
    var uploadMessage by remember { mutableStateOf<String?>(null) }
    var uploadFailed by remember { mutableStateOf(false) }
    val uploadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            uploading = true
            uploadMessage = null
            try {
                val displayName = context.contentResolver
                    .query(uri, null, null, null, null)
                    ?.use { cursor ->
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (cursor.moveToFirst() && idx >= 0) cursor.getString(idx) else null
                    } ?: "sticker_${System.currentTimeMillis()}.png"
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: byteArrayOf()
                if (bytes.isEmpty()) {
                    uploadMessage = context.getString(R.string.setting_sticker_upload_failed) + "文件为空"
                    uploadFailed = true
                } else {
                    // 先确保最新配置落盘，再按当前输入上传
                    val cleaned = anonKey.sanitizeAnonKey()
                    settingsStore.update {
                        it.copy(stickerSetting = StickerSetting(supabaseUrl = url, anonKey = cleaned, bucketName = bucket))
                    }
                    repository.uploadSticker(
                        StickerSetting(supabaseUrl = url, anonKey = cleaned, bucketName = bucket),
                        displayName,
                        bytes,
                    ).onSuccess {
                        uploadMessage = context.getString(R.string.setting_sticker_upload_success)
                        uploadFailed = false
                    }.onFailure {
                        uploadMessage = context.getString(R.string.setting_sticker_upload_failed) + (it.message ?: "未知错误")
                        uploadFailed = true
                    }
                }
            } catch (e: Exception) {
                uploadMessage = context.getString(R.string.setting_sticker_upload_failed) + (e.message ?: "未知错误")
                uploadFailed = true
            } finally {
                uploading = false
            }
        }
    }

    // 外部变化（自愈、其他页面修改）同步到本地编辑态
    LaunchedEffect(stickerSetting) {
        url = stickerSetting.supabaseUrl
        anonKey = stickerSetting.anonKey
        bucket = stickerSetting.bucketName
    }

    // 防抖自动保存：停止输入 400ms 后一次性写盘；同时规避快速输入时的并发写竞态
    LaunchedEffect(url, anonKey, bucket) {
        if (url == stickerSetting.supabaseUrl &&
            anonKey == stickerSetting.anonKey &&
            bucket == stickerSetting.bucketName
        ) {
            return@LaunchedEffect
        }
        delay(STICKER_SETTING_SAVE_DEBOUNCE_MS)
        val cleaned = anonKey.sanitizeAnonKey()
        settingsStore.update { it.copy(stickerSetting = StickerSetting(supabaseUrl = url, anonKey = cleaned, bucketName = bucket)) }
    }

    // Supabase 对象名仅允许 ASCII 安全字符（中文等会导致 400 InvalidKey），本地先拦截并提示
    fun isValidStickerName(name: String): Boolean {
        val n = name.trim().trim('/')
        if (n.isBlank() || n.contains("..") || n.endsWith('/')) return false
        return n.all { ch ->
            ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' ||
                ch in "/-_.!*'() &$@=;:+,?"
        }
    }

    // ── 分组管理状态 ──
    var groups by remember { mutableStateOf<List<String>>(emptyList()) }
    var groupsReloadKey by remember { mutableIntStateOf(0) }
    var groupBusy by remember { mutableStateOf(false) }
    var showCreateGroup by remember { mutableStateOf(false) }
    var renameGroupTarget by remember { mutableStateOf<String?>(null) }
    var deleteGroupTarget by remember { mutableStateOf<String?>(null) }

    // 加载分组列表（基于全部对象 key 的顶层前缀，含 .keep 占位）
    LaunchedEffect(groupsReloadKey, url, anonKey, bucket) {
        val config = StickerSetting(supabaseUrl = url, anonKey = anonKey.sanitizeAnonKey(), bucketName = bucket)
        if (config.validationError() != null) return@LaunchedEffect
        repository.listAllKeys(config)
            .onSuccess { keys ->
                groups = keys.mapNotNull { key ->
                    key.substringBefore('/', "").takeIf { it.isNotBlank() }
                }.distinct().sorted()
            }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_sticker_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.setting_sticker_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                CardGroup {
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_sticker_supabase_url)) },
                        supportingContent = {
                            OutlinedTextField(
                                modifier = Modifier.fillMaxWidth(),
                                value = url,
                                onValueChange = { url = it.trim() },
                                placeholder = { Text("https://xxxx.supabase.co") },
                                singleLine = true
                            )
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_sticker_anon_key)) },
                        supportingContent = {
                            OutlinedTextField(
                                modifier = Modifier.fillMaxWidth(),
                                value = anonKey,
                                onValueChange = { anonKey = it.sanitizeAnonKey() },
                                visualTransformation = if (anonKeyVisible) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailingIcon = {
                                    IconButton(onClick = { anonKeyVisible = !anonKeyVisible }) {
                                        Icon(
                                            imageVector = if (anonKeyVisible) HugeIcons.ViewOff else HugeIcons.View,
                                            contentDescription = null
                                        )
                                    }
                                },
                                placeholder = { Text("eyJhbGciOi...") },
                                singleLine = true
                            )
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_sticker_bucket)) },
                        supportingContent = {
                            OutlinedTextField(
                                modifier = Modifier.fillMaxWidth(),
                                value = bucket,
                                onValueChange = { bucket = it.trim() },
                                placeholder = { Text("stickers") },
                                singleLine = true
                            )
                        },
                    )
                }
            }
            item {
                CardGroup {
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_sticker_upload_title)) },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = uploadMessage ?: stringResource(R.string.setting_sticker_upload_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (uploadFailed) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                                Button(
                                    onClick = { uploadLauncher.launch("image/*") },
                                    enabled = !uploading,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    if (uploading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = HugeIcons.Upload01,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                    androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
                                    Text(
                                        if (uploading) {
                                            stringResource(R.string.setting_sticker_upload_uploading)
                                        } else {
                                            stringResource(R.string.setting_sticker_upload_btn)
                                        }
                                    )
                                }
                            }
                        },
                    )
                }
            }
            item {
                CardGroup {
                    item(
                        headlineContent = { Text("分组管理") },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (groups.isEmpty()) {
                                    Text(
                                        text = "暂无分组，可新建分组并把表情包移动到对应分组",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    groups.forEach { group ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = "📁 $group",
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.weight(1f),
                                            )
                                            TextButton(
                                                enabled = !groupBusy,
                                                onClick = { renameGroupTarget = group },
                                            ) { Text("重命名") }
                                            TextButton(
                                                enabled = !groupBusy,
                                                onClick = { deleteGroupTarget = group },
                                            ) { Text("删除") }
                                        }
                                    }
                                }
                                TextButton(
                                    enabled = !groupBusy,
                                    onClick = { showCreateGroup = true },
                                    modifier = Modifier.align(Alignment.End),
                                ) { Text("＋ 新建分组") }
                            }
                        },
                    )
                }
            }
            item {
                Text(
                    text = stringResource(R.string.setting_sticker_security_tip),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    // 新建分组对话框
    if (showCreateGroup) {
        var groupName by remember { mutableStateOf("") }
        val groupNameValid = isValidStickerName(groupName)
        AlertDialog(
            onDismissRequest = { showCreateGroup = false },
            title = { Text("新建分组") },
            text = {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it.trim() },
                    label = { Text("分组名称") },
                    singleLine = true,
                    isError = groupName.isNotBlank() && !groupNameValid,
                    supportingText = {
                        if (groupName.isNotBlank() && !groupNameValid) {
                            Text("仅支持字母、数字、- _ . 空格及部分符号（不支持中文）")
                        }
                    },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = groupNameValid && !groupBusy,
                    onClick = {
                        groupBusy = true
                        scope.launch {
                            val config = StickerSetting(
                                supabaseUrl = url,
                                anonKey = anonKey.sanitizeAnonKey(),
                                bucketName = bucket,
                            )
                            repository.createGroup(config, groupName)
                                .onSuccess { groupsReloadKey++ }
                                .onFailure { e -> android.widget.Toast.makeText(context, "新建分组失败：${e.message}", android.widget.Toast.LENGTH_SHORT).show() }
                            groupBusy = false
                            showCreateGroup = false
                        }
                    },
                ) { Text("创建") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateGroup = false }) { Text("取消") }
            },
        )
    }

    // 重命名分组对话框
    renameGroupTarget?.let { oldGroup ->
        var groupName by remember(oldGroup) { mutableStateOf(oldGroup) }
        val groupNameValid = isValidStickerName(groupName)
        AlertDialog(
            onDismissRequest = { renameGroupTarget = null },
            title = { Text("重命名分组") },
            text = {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it.trim() },
                    label = { Text("新分组名称") },
                    singleLine = true,
                    isError = groupName.isNotBlank() && !groupNameValid,
                    supportingText = {
                        if (groupName.isNotBlank() && !groupNameValid) {
                            Text("仅支持字母、数字、- _ . 空格及部分符号（不支持中文）")
                        }
                    },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = groupNameValid && !groupBusy,
                    onClick = {
                        groupBusy = true
                        scope.launch {
                            val config = StickerSetting(
                                supabaseUrl = url,
                                anonKey = anonKey.sanitizeAnonKey(),
                                bucketName = bucket,
                            )
                            repository.renameGroup(config, oldGroup, groupName)
                                .onSuccess { groupsReloadKey++ }
                                .onFailure { e -> android.widget.Toast.makeText(context, "重命名分组失败：${e.message}", android.widget.Toast.LENGTH_SHORT).show() }
                            groupBusy = false
                            renameGroupTarget = null
                        }
                    },
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { renameGroupTarget = null }) { Text("取消") }
            },
        )
    }

    // 删除分组确认对话框
    deleteGroupTarget?.let { group ->
        AlertDialog(
            onDismissRequest = { deleteGroupTarget = null },
            title = { Text("删除分组") },
            text = { Text("确定要删除分组「$group」吗？组内全部表情包将被彻底删除，此操作不可恢复。") },
            confirmButton = {
                TextButton(
                    enabled = !groupBusy,
                    onClick = {
                        groupBusy = true
                        scope.launch {
                            val config = StickerSetting(
                                supabaseUrl = url,
                                anonKey = anonKey.sanitizeAnonKey(),
                                bucketName = bucket,
                            )
                            repository.deleteGroup(config, group)
                                .onSuccess { groupsReloadKey++ }
                                .onFailure { }
                            groupBusy = false
                            deleteGroupTarget = null
                        }
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteGroupTarget = null }) { Text("取消") }
            },
        )
    }
}
