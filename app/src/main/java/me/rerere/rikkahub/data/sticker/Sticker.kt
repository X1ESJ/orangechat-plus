// SPDX-License-Identifier: AGPL-3.0-only
/*
 * orangechat-plus
 * 表情包数据模型与 Supabase Storage 来源配置
 */
package me.rerere.rikkahub.data.sticker

import kotlinx.serialization.Serializable

/**
 * 一个表情包。
 *
 * [name] 为展示名称（取图片文件名去扩展名），[url] 为可通过公开链接访问的图片地址，
 * 发送时构造成 Markdown 图片链接 `![name](url)`，复用橘瓣现有的 Markdown 渲染能力。
 */
@Serializable
data class Sticker(
    val name: String,
    val url: String,
)

/**
 * 表情包来源配置（Supabase Storage）。
 *
 * 仅使用 Supabase 的 anon public key，绝不包含 service_role 等敏感密钥。
 * 存储桶必须开启 RLS 并只允许 anon 角色 SELECT（见 docs/supabase-setup.md）。
 */
@Serializable
data class StickerSetting(
    val supabaseUrl: String = "",
    val anonKey: String = "",
    val bucketName: String = "",
) {
    /** 三个配置项都填写后视为已配置，才能拉取表情包列表。 */
    fun isConfigured(): Boolean =
        supabaseUrl.isNotBlank() && anonKey.isNotBlank() && bucketName.isNotBlank()
}

/**
 * 将表情包构造成可发送的 Markdown 图片链接。
 * 接收方/自身渲染时复用橘瓣现有 Markdown 渲染能力。
 *
 * 对名称中的 Markdown 元字符做转义，防止恶意文件名提前闭合图片语法、
 * 注入任意 Markdown 链接（安全审查项）。
 */
fun Sticker.toMarkdown(): String {
    val escapedName = name
        .replace("\\", "\\\\")
        .replace("[", "\\[")
        .replace("]", "\\]")
        .replace("(", "\\(")
        .replace(")", "\\)")
    return "![$escapedName]($url)"
}
