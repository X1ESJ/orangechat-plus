// SPDX-License-Identifier: AGPL-3.0-only
/*
 * orangechat-plus
 * 表情包数据仓库：通过 Supabase Storage REST API 列出存储桶中的图片
 * 安全说明：仅携带 anon public key（apikey / Authorization 头），不含任何服务端密钥
 */
package me.rerere.rikkahub.data.sticker

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

private const val TAG = "StickerRepository"

/** 允许作为表情包的图片扩展名（小写） */
private val STICKER_IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp")

class StickerRepository(
    private val client: OkHttpClient,
    private val json: Json,
) {
    private val jsonMediaType = "application/json; charset=UTF-8".toMediaType()

    /**
     * 从 Supabase Storage 列出存储桶 [config.bucketName] 根目录下的全部图片文件。
     *
     * 调用 Supabase Storage REST API：
     *   POST {supabaseUrl}/storage/v1/object/list/{bucket}
     * 请求头仅使用 anon key。
     *
     * @return 成功时返回表情包列表；失败或未配置时返回失败结果（不抛异常）。
     */
    suspend fun listStickers(config: StickerSetting): Result<List<Sticker>> = withContext(Dispatchers.IO) {
        if (!config.isConfigured()) {
            return@withContext Result.failure(
                IllegalArgumentException("表情包未配置：请在 设置 → 表情包设置 中填写 Supabase 信息")
            )
        }
        val baseUrl = config.supabaseUrl.trimEnd('/')
        val request = Request.Builder()
            .url("$baseUrl/storage/v1/object/list/${config.bucketName.trim('/')}")
            .post(
                json.encodeToString(
                    StickerListRequest(prefix = "", limit = 1000, offset = 0)
                ).toRequestBody(jsonMediaType)
            )
            .header("apikey", config.anonKey)
            .header("Authorization", "Bearer ${config.anonKey}")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "Supabase list failed: ${response.code} ${response.message}")
                    return@withContext Result.failure(
                        IOException("Supabase 返回错误码 ${response.code}")
                    )
                }
                val body = response.body?.string().orEmpty()
                val stickers = parseStickerList(body, config) ?: return@withContext Result.failure(
                    IOException("Supabase 返回了无效数据")
                )
                Result.success(stickers)
            }
        } catch (e: Exception) {
            Log.w(TAG, "listStickers error", e)
            Result.failure(e)
        }
    }

    internal fun parseStickerList(body: String, config: StickerSetting): List<Sticker>? {
        val elements: JsonArray = json.parseToJsonElement(body) as? JsonArray
            ?: return null // 非数组（如错误对象）视为无效数据
        val baseUrl = config.supabaseUrl.trimEnd('/')
        val bucket = config.bucketName.trim('/')

        return elements.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val lower = name.lowercase()
            val extension = lower.substringAfterLast('.', "")
            if (extension !in STICKER_IMAGE_EXTENSIONS) return@mapNotNull null

            val stickerName = name.substringBeforeLast('.', name)
            val publicUrl = "$baseUrl/storage/v1/object/public/$bucket/${name.encodeUrlPathSegment()}"
            Sticker(name = stickerName, url = publicUrl)
        }
    }
}

/** 对 URL 路径段做百分号编码（保留 / 与 - _ . ~ 及 ASCII 字母数字） */
internal fun String.encodeUrlPathSegment(): String {
    val sb = StringBuilder()
    for (ch in this) {
        when {
            ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch in "/-_.~" -> sb.append(ch)
            else -> {
                val bytes = ch.toString().toByteArray(Charsets.UTF_8)
                bytes.forEach { b ->
                    sb.append('%')
                    sb.append("%02X".format(b.toInt() and 0xFF))
                }
            }
        }
    }
    return sb.toString()
}

@kotlinx.serialization.Serializable
private data class StickerListRequest(
    val prefix: String = "",
    val limit: Int = 1000,
    val offset: Int = 0,
)
