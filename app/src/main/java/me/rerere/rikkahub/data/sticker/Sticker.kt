// SPDX-License-Identifier: AGPL-3.0-only
/*
 * orangechat-plus
 * 表情包数据模型与 Supabase Storage 来源配置
 */
package me.rerere.rikkahub.data.sticker

import kotlinx.serialization.Serializable
import java.net.URI

/**
 * 一个表情包。
 *
 * [key] 为 Supabase Storage 中的完整对象路径（可含分组前缀，如 `groupA/cat.png`），
 * 重命名 / 删除 / 公开 URL 均基于它；[name] 为展示名称（文件名去扩展名），
 * [group] 为所在分组（顶层文件夹名，根目录文件为空字符串），[url] 为公开访问地址，
 * 发送时构造成 Markdown 图片链接 `![name](url)`，复用 DeepSky 现有 Markdown 渲染能力。
 */
@Serializable
data class Sticker(
    val key: String = "",
    val name: String,
    val group: String = "",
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

    /**
     * 返回首个配置错误；null 表示通过基础合法性校验。
     */
    fun validationError(): StickerConfigError? {
        if (supabaseUrl.isBlank()) return StickerConfigError.MissingUrl
        if (anonKey.isBlank()) return StickerConfigError.MissingAnonKey
        if (bucketName.isBlank()) return StickerConfigError.MissingBucket

        val parsedUrl = runCatching { URI(supabaseUrl.trim()) }.getOrNull()
            ?: return StickerConfigError.InvalidUrl
        if (parsedUrl.scheme !in setOf("http", "https") || parsedUrl.host.isNullOrBlank()) {
            return StickerConfigError.InvalidUrl
        }

        val bucket = bucketName.trim()
        if (!Regex("^[a-z0-9][a-z0-9._-]{0,62}$").matches(bucket)) {
            return StickerConfigError.InvalidBucket
        }

        val key = anonKey.trim()
        if (!key.startsWith("eyJ") || key.length < 20 || key.any { it.isControlCharacter() }) {
            return StickerConfigError.InvalidAnonKey
        }

        return null
    }
}

/** 是否为 HTTP 头值不允许的控制字符（含 \r \n \t，粘贴 anon key 时常见） */
internal fun Char.isControlCharacter(): Boolean = code < 0x20 || code == 0x7f

enum class StickerConfigError {
    MissingUrl,
    MissingAnonKey,
    MissingBucket,
    InvalidUrl,
    InvalidAnonKey,
    InvalidBucket,
}


/**
 * 将表情包构造成可发送的 Markdown 图片链接。
 * 接收方/自身渲染时复用DeepSky现有 Markdown 渲染能力。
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
