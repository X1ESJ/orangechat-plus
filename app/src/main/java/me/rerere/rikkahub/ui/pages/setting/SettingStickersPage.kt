// SPDX-License-Identifier: AGPL-3.0-only
/*
 * orangechat-plus
 * 表情包设置页：配置 Supabase Storage 来源（仅 anon public key）
 */
package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.View
import me.rerere.hugeicons.stroke.ViewOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.sticker.StickerSetting
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus
import org.koin.compose.koinInject

@Composable
fun SettingStickersPage() {
    val settingsStore = koinInject<SettingsStore>()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    val stickerSetting = settings.stickerSetting
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val scope = rememberCoroutineScope()
    var anonKeyVisible by remember { mutableStateOf(false) }

    fun updateStickerSetting(newConfig: StickerSetting) {
        scope.launch {
            settingsStore.update(settings.copy(stickerSetting = newConfig))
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
                                value = stickerSetting.supabaseUrl,
                                onValueChange = { updateStickerSetting(stickerSetting.copy(supabaseUrl = it.trim())) },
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
                                value = stickerSetting.anonKey,
                                onValueChange = { updateStickerSetting(stickerSetting.copy(anonKey = it.trim())) },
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
                                value = stickerSetting.bucketName,
                                onValueChange = { updateStickerSetting(stickerSetting.copy(bucketName = it.trim())) },
                                placeholder = { Text("stickers") },
                                singleLine = true
                            )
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
}
