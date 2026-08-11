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
import java.net.SocketTimeoutException
import java.net.UnknownHostException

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
        config.validationError()?.let { error ->
            return@withContext Result.failure(StickerConfigException(error))
        }
        // 即便历史配置里已存了带换行/控制字符的脏 key（例如粘贴时混入多余内容），
        // 也先清理再构造请求头，避免 OkHttp 对非法 header 值抛 IllegalArgumentException 导致崩溃。
        val anonKey = config.anonKey.sanitizeAnonKey()
        if (anonKey.isBlank()) {
            return@withContext Result.failure(StickerConfigException(StickerConfigError.InvalidAnonKey))
        }
        val baseUrl = config.supabaseUrl.trimEnd('/')
        val request = try {
            Request.Builder()
                .url("$baseUrl/storage/v1/object/list/${config.bucketName.trim('/')}")
                .post(
                    json.encodeToString(
                        StickerListRequest(prefix = "", limit = 1000, offset = 0)
                    ).toRequestBody(jsonMediaType)
                )
                .header("apikey", anonKey)
                .header("Authorization", "Bearer $anonKey")
                .build()
        } catch (e: Exception) {
            Log.w(TAG, "build sticker request failed", e)
            return@withContext Result.failure(StickerLoadException.Unknown(e))
        }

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
            Result.failure(
                when (e) {
                    is StickerConfigException -> e
                    is UnknownHostException -> StickerLoadException.NetworkUnavailable(e)
                    is SocketTimeoutException -> StickerLoadException.Timeout(e)
                    is IOException -> StickerLoadException.RequestFailed(e)
                    else -> StickerLoadException.Unknown(e)
                }
            )
        }
    }

    /**
     * 上传一张表情包图片到 Storage 桶根目录（anon key + RLS INSERT 权限）。
     *
     * @param fileName 仅取文件名部分（忽略路径），用于 Storage 中的对象名
     * @param bytes 图片文件内容
     * @return 成功时返回公开访问 URL
     */
    suspend fun uploadSticker(config: StickerSetting, fileName: String, bytes: ByteArray): Result<String> =
        withContext(Dispatchers.IO) {
            config.validationError()?.let { error ->
                return@withContext Result.failure(StickerConfigException(error))
            }
            val anonKey = config.anonKey.sanitizeAnonKey()
            if (anonKey.isBlank()) {
                return@withContext Result.failure(StickerConfigException(StickerConfigError.InvalidAnonKey))
            }
            // 只取文件名，剥离任何路径段，防止构造非法对象名
            val safeName = fileName.trim().replace('\\', '/').substringAfterLast('/')
                .map { ch ->
                    if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch in "-_.!*'() &$@=;:+,?") ch else '_'
                }
                .joinToString("")
            if (safeName.isBlank() || safeName.contains("..") || safeName.contains('/')) {
                return@withContext Result.failure(IllegalArgumentException("Invalid file name"))
            }
            val contentType = contentTypeFor(safeName) ?: "application/octet-stream"
            val baseUrl = config.supabaseUrl.trimEnd('/')
            val bucket = config.bucketName.trim('/')
            val request = try {
                Request.Builder()
                    .url("$baseUrl/storage/v1/object/$bucket/$safeName")
                    .put(bytes.toRequestBody(contentType.toMediaType()))
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $anonKey")
                    .build()
            } catch (e: Exception) {
                Log.w(TAG, "build upload request failed", e)
                return@withContext Result.failure(StickerLoadException.Unknown(e))
            }

            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "Supabase upload failed: ${response.code} ${response.message}")
                        return@withContext Result.failure(
                            IOException("Supabase 上传返回错误码 ${response.code}")
                        )
                    }
                    Result.success(
                        "$baseUrl/storage/v1/object/public/$bucket/${safeName.encodeUrlPathSegment()}"
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "uploadSticker error", e)
                Result.failure(
                    when (e) {
                        is UnknownHostException -> StickerLoadException.NetworkUnavailable(e)
                        is SocketTimeoutException -> StickerLoadException.Timeout(e)
                        is IOException -> StickerLoadException.RequestFailed(e)
                        else -> StickerLoadException.Unknown(e)
                    }
                )
            }
        }

    /** 根据扩展名推断图片 Content-Type */
    private fun contentTypeFor(fileName: String): String? = when (fileName.substringAfterLast('.').lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        else -> null
    }

    // ── 分组管理 ────────────────────────────────────────────────

    /** 列出存储桶中的全部对象 key（含 .keep 占位与非图片文件），用于分组管理 */
    suspend fun listAllKeys(config: StickerSetting): Result<List<String>> = withContext(Dispatchers.IO) {
        config.validationError()?.let { error ->
            return@withContext Result.failure(StickerConfigException(error))
        }
        val anonKey = config.anonKey.sanitizeAnonKey()
        if (anonKey.isBlank()) {
            return@withContext Result.failure(StickerConfigException(StickerConfigError.InvalidAnonKey))
        }
        val baseUrl = config.supabaseUrl.trimEnd('/')
        val request = try {
            Request.Builder()
                .url("$baseUrl/storage/v1/object/list/${config.bucketName.trim('/')}")
                .post(
                    json.encodeToString(StickerListRequest(prefix = "", limit = 1000, offset = 0))
                        .toRequestBody(jsonMediaType)
                )
                .header("apikey", anonKey)
                .header("Authorization", "Bearer $anonKey")
                .build()
        } catch (e: Exception) {
            return@withContext Result.failure(StickerLoadException.Unknown(e))
        }
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(IOException("Supabase 返回错误码 ${response.code}"))
                }
                val elements = json.parseToJsonElement(response.body?.string().orEmpty()) as? JsonArray
                    ?: return@withContext Result.failure(IOException("Supabase 返回了无效数据"))
                Result.success(
                    elements.mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }
                )
            }
        } catch (e: Exception) {
            Result.failure(
                when (e) {
                    is UnknownHostException -> StickerLoadException.NetworkUnavailable(e)
                    is SocketTimeoutException -> StickerLoadException.Timeout(e)
                    is IOException -> StickerLoadException.RequestFailed(e)
                    else -> StickerLoadException.Unknown(e)
                }
            )
        }
    }

    /** 校验分组名：非空、不含路径分隔与 .. */
    private fun validGroupName(name: String): Boolean {
        val n = name.trim().trim('/')
        return n.isNotBlank() && !n.contains('/') && !n.contains("..") && isValidStickerName(n)
    }

    /** 读取响应 body 用于诊断（截断 200 字符，防止超长 JSON 刷屏） */
    private fun errorBodyOf(response: okhttp3.Response): String {
        val body = try {
            response.body?.string()?.take(200)
        } catch (e: Exception) {
            null
        }
        return body?.takeIf { it.isNotBlank() } ?: ""
    }

    /**
     * Supabase Storage 对象名校验（isValidKey 字符集）：
     * 只允许 ASCII 安全字符；中文、emoji、空格以外的字符会被服务端以 400 InvalidKey 拒绝。
     */
    private fun isValidStickerName(name: String): Boolean {
        val n = name.trim().trim('/')
        if (n.isBlank() || n.contains("..") || n.endsWith('/')) return false
        return n.all { ch ->
            ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' ||
                ch in "/-_.!*'() &$@=;:+,?"
        }
    }

    /** 创建分组：上传 0 字节占位对象 {group}/.keep（列表即可见，面板过滤非图片） */
    suspend fun createGroup(config: StickerSetting, groupName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            config.validationError()?.let { error ->
                return@withContext Result.failure(StickerConfigException(error))
            }
            val anonKey = config.anonKey.sanitizeAnonKey()
            if (anonKey.isBlank()) {
                return@withContext Result.failure(StickerConfigException(StickerConfigError.InvalidAnonKey))
            }
            val group = groupName.trim().trim('/')
            if (!validGroupName(group)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid group name"))
            }
            val baseUrl = config.supabaseUrl.trimEnd('/')
            val bucket = config.bucketName.trim('/')
            val request = try {
                Request.Builder()
                    .url("$baseUrl/storage/v1/object/$bucket/${"$group/.keep".encodeUrlPathSegment()}")
                    // Supabase Storage 拒绝 0 字节上传，占位文件写入 1 字节内容
                    .put(byteArrayOf(' '.code.toByte()).toRequestBody("text/plain".toMediaType()))
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $anonKey")
                    .build()
            } catch (e: Exception) {
                return@withContext Result.failure(StickerLoadException.Unknown(e))
            }
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(IOException("创建分组失败（${response.code}）"))
                    }
                    Result.success(Unit)
                }
            } catch (e: Exception) {
                Result.failure(
                    when (e) {
                        is UnknownHostException -> StickerLoadException.NetworkUnavailable(e)
                        is SocketTimeoutException -> StickerLoadException.Timeout(e)
                        is IOException -> StickerLoadException.RequestFailed(e)
                        else -> StickerLoadException.Unknown(e)
                    }
                )
            }
        }

    /** 重命名分组：把组内全部对象（含 .keep）逐个 move 到新前缀 */
    suspend fun renameGroup(config: StickerSetting, oldGroup: String, newGroup: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val old = oldGroup.trim().trim('/')
            val new = newGroup.trim().trim('/')
            if (!validGroupName(old) || !validGroupName(new)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid group name"))
            }
            val keys = listAllKeys(config).getOrElse { return@withContext Result.failure(it) }
            val members = keys.filter { it.startsWith("$old/") }
            if (members.isEmpty()) return@withContext Result.success(Unit)
            val anonKey = config.anonKey.sanitizeAnonKey()
            if (anonKey.isBlank()) {
                return@withContext Result.failure(StickerConfigException(StickerConfigError.InvalidAnonKey))
            }
            val baseUrl = config.supabaseUrl.trimEnd('/')
            val bucket = config.bucketName.trim('/')
            for (key in members) {
                val dest = "$new/${key.substringAfter('/')}"
                val request = try {
                    Request.Builder()
                        .url("$baseUrl/storage/v1/object/move/$bucket")
                        .post(json.encodeToString(mapOf("sourceKey" to key, "destinationKey" to dest))
                            .toRequestBody(jsonMediaType))
                        .header("apikey", anonKey)
                        .header("Authorization", "Bearer $anonKey")
                        .build()
                } catch (e: Exception) {
                    return@withContext Result.failure(StickerLoadException.Unknown(e))
                }
                try {
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            return@withContext Result.failure(IOException("重命名分组失败（${response.code}）${errorBodyOf(response)}"))
                        }
                    }
                } catch (e: Exception) {
                    return@withContext Result.failure(
                        when (e) {
                            is UnknownHostException -> StickerLoadException.NetworkUnavailable(e)
                            is SocketTimeoutException -> StickerLoadException.Timeout(e)
                            is IOException -> StickerLoadException.RequestFailed(e)
                            else -> StickerLoadException.Unknown(e)
                        }
                    )
                }
            }
            Result.success(Unit)
        }

    /** 删除分组：删除组内全部对象（含 .keep） */
    suspend fun deleteGroup(config: StickerSetting, groupName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val group = groupName.trim().trim('/')
            if (!validGroupName(group)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid group name"))
            }
            val keys = listAllKeys(config).getOrElse { return@withContext Result.failure(it) }
            val members = keys.filter { it.startsWith("$group/") }
            if (members.isEmpty()) return@withContext Result.success(Unit)
            val anonKey = config.anonKey.sanitizeAnonKey()
            if (anonKey.isBlank()) {
                return@withContext Result.failure(StickerConfigException(StickerConfigError.InvalidAnonKey))
            }
            val baseUrl = config.supabaseUrl.trimEnd('/')
            val bucket = config.bucketName.trim('/')
            // remove API 批量删除（JSON body，兼容非 ASCII 对象名）
            val request = try {
                Request.Builder()
                    .url("$baseUrl/storage/v1/object/remove")
                    .post(
                        json.encodeToString(
                            mapOf("bucket_id" to bucket, "prefixes" to members)
                        ).toRequestBody(jsonMediaType)
                    )
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $anonKey")
                    .build()
            } catch (e: Exception) {
                return@withContext Result.failure(StickerLoadException.Unknown(e))
            }
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(
                            IOException("删除分组失败（${response.code}）${errorBodyOf(response)}")
                        )
                    }
                }
            } catch (e: Exception) {
                return@withContext Result.failure(
                    when (e) {
                        is UnknownHostException -> StickerLoadException.NetworkUnavailable(e)
                        is SocketTimeoutException -> StickerLoadException.Timeout(e)
                        is IOException -> StickerLoadException.RequestFailed(e)
                        else -> StickerLoadException.Unknown(e)
                    }
                )
            }
            Result.success(Unit)
        }

    /** 移动表情包到指定分组（move API；分组为空串表示移动到根目录） */
    suspend fun moveSticker(config: StickerSetting, key: String, targetGroup: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            config.validationError()?.let { error ->
                return@withContext Result.failure(StickerConfigException(error))
            }
            val anonKey = config.anonKey.sanitizeAnonKey()
            if (anonKey.isBlank()) {
                return@withContext Result.failure(StickerConfigException(StickerConfigError.InvalidAnonKey))
            }
            val safeKey = key.trim().replace('\\', '/').trimStart('/')
            if (safeKey.isBlank() || safeKey.contains("..")) {
                return@withContext Result.failure(IllegalArgumentException("Invalid object key"))
            }
            val target = targetGroup.trim().trim('/')
            if (!validGroupName(target)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid group name"))
            }
            val fileName = safeKey.substringAfterLast('/')
            val dest = if (target.isBlank()) fileName else "$target/$fileName"
            if (dest == safeKey) return@withContext Result.success(Unit)
            val baseUrl = config.supabaseUrl.trimEnd('/')
            val bucket = config.bucketName.trim('/')
            val request = try {
                Request.Builder()
                    .url("$baseUrl/storage/v1/object/move/$bucket")
                    .post(json.encodeToString(mapOf("sourceKey" to safeKey, "destinationKey" to dest))
                        .toRequestBody(jsonMediaType))
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $anonKey")
                    .build()
            } catch (e: Exception) {
                return@withContext Result.failure(StickerLoadException.Unknown(e))
            }
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(IOException("移动失败（${response.code}）${errorBodyOf(response)}"))
                    }
                    Result.success(Unit)
                }
            } catch (e: Exception) {
                Result.failure(
                    when (e) {
                        is UnknownHostException -> StickerLoadException.NetworkUnavailable(e)
                        is SocketTimeoutException -> StickerLoadException.Timeout(e)
                        is IOException -> StickerLoadException.RequestFailed(e)
                        else -> StickerLoadException.Unknown(e)
                    }
                )
            }
        }

    /**
     * 重命名存储桶中的表情包（Supabase Storage move API）。
     *
     * [oldKey] 为完整对象路径（可含分组前缀）；[newName] 仅传新文件名，
     * 自动沿用原扩展名并保留原分组目录。成功后旧公开 URL 失效、新 URL 生效。
     */
    suspend fun renameSticker(config: StickerSetting, oldKey: String, newName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            config.validationError()?.let { error ->
                return@withContext Result.failure(StickerConfigException(error))
            }
            val anonKey = config.anonKey.sanitizeAnonKey()
            if (anonKey.isBlank()) {
                return@withContext Result.failure(StickerConfigException(StickerConfigError.InvalidAnonKey))
            }
            // 完整对象路径：保留分组前缀，仅替换文件名部分
            val safeOld = oldKey.trim().replace('\\', '/').trimStart('/')
            val prefix = safeOld.substringBeforeLast('/', "")
            val oldFile = safeOld.substringAfterLast('/', safeOld)
            if (safeOld.isBlank() || safeOld.contains("..") || oldFile.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Invalid object key"))
            }
            var newFile = newName.trim().replace('\\', '/').substringAfterLast('/')
            if (newFile.isBlank() || newFile.contains("..")) {
                return@withContext Result.failure(IllegalArgumentException("Invalid file name"))
            }
            // 保持扩展名：输入不带扩展名时自动沿用原扩展名
            val ext = oldFile.substringAfterLast('.', "")
            if (ext.isNotBlank() && !newFile.substringAfterLast('.', "").equals(ext, ignoreCase = true)) {
                newFile = "$newFile.$ext"
            }
            val safeNew = if (prefix.isBlank()) newFile else "$prefix/$newFile"
            val baseUrl = config.supabaseUrl.trimEnd('/')
            val bucket = config.bucketName.trim('/')
            val request = try {
                Request.Builder()
                    .url("$baseUrl/storage/v1/object/move/$bucket")
                    .post(
                        json.encodeToString(
                            mapOf("sourceKey" to safeOld, "destinationKey" to safeNew)
                        ).toRequestBody(jsonMediaType)
                    )
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $anonKey")
                    .build()
            } catch (e: Exception) {
                Log.w(TAG, "build rename request failed", e)
                return@withContext Result.failure(StickerLoadException.Unknown(e))
            }
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "Supabase rename failed: ${response.code} ${response.message}")
                        return@withContext Result.failure(IOException("重命名失败（${response.code}）${errorBodyOf(response)}"))
                    }
                    Result.success(Unit)
                }
            } catch (e: Exception) {
                Log.w(TAG, "renameSticker error", e)
                Result.failure(
                    when (e) {
                        is UnknownHostException -> StickerLoadException.NetworkUnavailable(e)
                        is SocketTimeoutException -> StickerLoadException.Timeout(e)
                        is IOException -> StickerLoadException.RequestFailed(e)
                        else -> StickerLoadException.Unknown(e)
                    }
                )
            }
        }

    /**
     * 从存储桶中彻底删除一个表情包（Supabase Storage remove API，即对象 DELETE）。
     * [key] 为完整对象路径（可含分组前缀）。
     */
    suspend fun deleteSticker(config: StickerSetting, key: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            config.validationError()?.let { error ->
                return@withContext Result.failure(StickerConfigException(error))
            }
            val anonKey = config.anonKey.sanitizeAnonKey()
            if (anonKey.isBlank()) {
                return@withContext Result.failure(StickerConfigException(StickerConfigError.InvalidAnonKey))
            }
            val safeKey = key.trim().replace('\\', '/').trimStart('/')
            if (safeKey.isBlank() || safeKey.contains("..")) {
                return@withContext Result.failure(IllegalArgumentException("Invalid object key"))
            }
            val baseUrl = config.supabaseUrl.trimEnd('/')
            val bucket = config.bucketName.trim('/')
            // 用 remove API（POST /object/remove，JSON body）而非对象 DELETE：
            // 中文等非 ASCII 对象名走 URL 路径会被服务端 400 InvalidKey 拒绝，
            // remove 的 prefixes 走 JSON body，可正常删除任意名字的对象。
            val request = try {
                Request.Builder()
                    .url("$baseUrl/storage/v1/object/remove")
                    .post(
                        json.encodeToString(
                            mapOf("bucket_id" to bucket, "prefixes" to listOf(safeKey))
                        ).toRequestBody(jsonMediaType)
                    )
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $anonKey")
                    .build()
            } catch (e: Exception) {
                Log.w(TAG, "build delete request failed", e)
                return@withContext Result.failure(StickerLoadException.Unknown(e))
            }
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "Supabase delete failed: ${response.code} ${response.message}")
                        return@withContext Result.failure(
                            IOException("删除失败（${response.code}）${errorBodyOf(response)}")
                        )
                    }
                    Result.success(Unit)
                }
            } catch (e: Exception) {
                Log.w(TAG, "deleteSticker error", e)
                Result.failure(
                    when (e) {
                        is UnknownHostException -> StickerLoadException.NetworkUnavailable(e)
                        is SocketTimeoutException -> StickerLoadException.Timeout(e)
                        is IOException -> StickerLoadException.RequestFailed(e)
                        else -> StickerLoadException.Unknown(e)
                    }
                )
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

            // 分组 = 顶层文件夹名；显示名 = 文件名去扩展名；key = 完整对象路径；公开 URL 使用完整路径（含文件夹）
            val pathParts = name.split('/')
            val group = if (pathParts.size > 1) pathParts.first() else ""
            val displayName = pathParts.last().substringBeforeLast('.', pathParts.last())
            val publicUrl = "$baseUrl/storage/v1/object/public/$bucket/${name.encodeUrlPathSegment()}"
            Sticker(key = name, name = displayName, group = group, url = publicUrl)
        }
    }
}

/** 清理 anon key：移除所有控制字符（\r \n \t 等）并 trim，防止历史脏配置引发 OkHttp header 崩溃 */
internal fun String.sanitizeAnonKey(): String {
    val cleaned = buildString {
        for (ch in this@sanitizeAnonKey) {
            if (!ch.isControlCharacter()) append(ch)
        }
    }
    return cleaned.trim()
}

/** 对 URL 路径段做百分号编码（保留 / 与 - _ . ~ 及 ASCII 字母数字） */
internal fun String.encodeUrlPathSegment(): String {    val sb = StringBuilder()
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


sealed class StickerLoadException(cause: Throwable? = null) : Exception(cause) {
    class NetworkUnavailable(cause: Throwable? = null) : StickerLoadException(cause)
    class Timeout(cause: Throwable? = null) : StickerLoadException(cause)
    class RequestFailed(cause: Throwable? = null) : StickerLoadException(cause)
    class Unknown(cause: Throwable? = null) : StickerLoadException(cause)
}

class StickerConfigException(
    val error: StickerConfigError,
) : IllegalArgumentException(error.name)
