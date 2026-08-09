// SPDX-License-Identifier: AGPL-3.0-only
/*
 * orangechat-plus
 * 表情包解析/编码/发送格式的单元测试
 */
package me.rerere.rikkahub.data.sticker

import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerRepositoryTest {
    private val repository = StickerRepository(OkHttpClient(), Json { ignoreUnknownKeys = true })
    private val config = StickerSetting(
        supabaseUrl = "https://test.supabase.co",
        anonKey = "test-anon-key",
        bucketName = "stickers",
    )

    @Test
    fun parseStickerList_filtersImagesAndBuildsPublicUrl() {
        val body = """
            [
              {"name":"happy.png","id":"1","metadata":{"size":100}},
              {"name":"cool cat.gif","id":"2"},
              {"name":"readme.txt","id":"3"},
              {"name":"folder/","id":"4"},
              {"name":"banner.jpeg","id":"5"},
              {"name":"anim.webp","id":"6"},
              {"name":"pic.JPG","id":"7"}
            ]
        """.trimIndent()

        val stickers = repository.parseStickerList(body, config)!!

        // 仅图片扩展名被保留：png/gif/jpeg/webp/JPG，txt 与目录项被过滤
        assertEquals(5, stickers.size)
        assertEquals("happy", stickers[0].name)
        assertEquals(
            "https://test.supabase.co/storage/v1/object/public/stickers/happy.png",
            stickers[0].url
        )
        assertEquals("cool cat", stickers[1].name)
        assertTrue(stickers[1].url.contains("cool%20cat.gif"))
        assertEquals("banner", stickers[2].name)
        assertEquals("anim", stickers[3].name)
        assertEquals("pic", stickers[4].name)
    }

    @Test
    fun parseStickerList_nonArrayReturnsNull() {
        assertNull(repository.parseStickerList("""{"error":"not found"}""", config))
        assertNull(repository.parseStickerList("not-json", config))
    }

    @Test
    fun encodeUrlPathSegment_keepsSafeCharsAndEncodesOthers() {
        assertEquals("a/b-c_d.e~f.png", "a/b-c_d.e~f.png".encodeUrlPathSegment())
        assertEquals("cool%20cat%21.png", "cool cat!.png".encodeUrlPathSegment())
        assertEquals("%E7%AC%91.png", "笑.png".encodeUrlPathSegment())
    }

    @Test
    fun stickerSetting_validationError_rejectsControlCharactersInAnonKey() {
        // 崩溃场景回归：粘贴 anon key 时混入换行符（多个片段拼接），
        // 之前会导致 OkHttp header 校验抛异常崩溃
        val dirtyKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSJ9.signature\n" +
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.sign"
        assertEquals(
            StickerConfigError.InvalidAnonKey,
            StickerSetting(
                supabaseUrl = "https://test.supabase.co",
                anonKey = dirtyKey,
                bucketName = "stickers",
            ).validationError()
        )
        // 首尾空白（无控制字符）仍然宽容：
        assertNull(
            StickerSetting(
                supabaseUrl = "https://test.supabase.co",
                anonKey = "  eyJhbGciOiJIUzI1NiJ9.eyJpc3MiOiJzdXBhYmFzZSJ9.signature  ",
                bucketName = "stickers",
            ).validationError()
        )
    }

    @Test
    fun sanitizeAnonKey_removesControlCharactersAndTrims() {
        // 与崩溃日志一致的多行粘贴场景：合法 JWT + 换行 + 残留片段
        val dirty = "eyJhbGciOiJIUzI1NiJ9.eyJpc3MiOiJzdXBhYmFzZSJ9.signature\n" +
            "eyJhbGciOiJIUzI1NiJ9.eyJpc3MiOiJzdXBhYmFzZSJ9.sign"
        val cleaned = dirty.sanitizeAnonKey()
        assertTrue(!cleaned.contains('\n'))
        assertTrue(!cleaned.contains('\r'))
        assertEquals(
            "eyJhbGciOiJIUzI1NiJ9.eyJpc3MiOiJzdXBhYmFzZSJ9.signatureeyJhbGciOiJIUzI1NiJ9.eyJpc3MiOiJzdXBhYmFzZSJ9.sign",
            cleaned
        )
        // 合法 key 保持不变（不含控制字符）
        val valid = "eyJ-valid-anon-key-value"
        assertEquals(valid, valid.sanitizeAnonKey())
    }

    @Test
    fun parseStickerList_groupsByTopLevelFolder() {
        val body = """
            [
              {"name":"meme/cat.png","id":"1"},
              {"name":"meme/dog.png","id":"2"},
              {"name":"emoji/happy.png","id":"3"},
              {"name":"root.png","id":"4"},
              {"name":"meme/deep/nested.png","id":"5"}
            ]
        """.trimIndent()

        val stickers = repository.parseStickerList(body, config)!!

        // meme 组 3 个（含深层路径也归到 meme），emoji 组 1 个，根目录 1 个
        assertEquals(5, stickers.size)
        assertEquals("meme", stickers[0].group)
        assertEquals("cat", stickers[0].name)
        assertEquals("meme", stickers[1].group)
        assertEquals("emoji", stickers[2].group)
        assertEquals("happy", stickers[2].name)
        assertEquals("", stickers[3].group)
        assertEquals("root", stickers[3].name)
        assertEquals("meme", stickers[4].group)
        assertEquals("nested", stickers[4].name)
        // 公开 URL 保留完整路径（含文件夹）
        assertTrue(stickers[0].url.endsWith("/public/stickers/meme/cat.png"))
        assertTrue(stickers[4].url.endsWith("/public/stickers/meme/deep/nested.png"))
    }

    @Test
    fun parseStickerList_encodesSpecialCharactersForMarkdownImageUrl() {
        val body = """
            [
              {"name":"emoji 笑(1)[ok].png","id":"1"}
            ]
        """.trimIndent()

        val stickers = repository.parseStickerList(body, config)!!
        assertEquals(1, stickers.size)
        assertEquals("emoji 笑(1)[ok]", stickers[0].name)
        assertEquals(
            "https://test.supabase.co/storage/v1/object/public/stickers/emoji%20%E7%AC%91%281%29%5Bok%5D.png",
            stickers[0].url
        )
        assertEquals(
            "![emoji 笑\\(1\\)\\[ok\\]](https://test.supabase.co/storage/v1/object/public/stickers/emoji%20%E7%AC%91%281%29%5Bok%5D.png)",
            stickers[0].toMarkdown()
        )
    }

    @Test
    fun toMarkdown_escapesNameMetacharacters() {
        val sticker = Sticker(name = "a]b(c", url = "https://x/y.png")
        assertEquals("![a\\]b\\(c](https://x/y.png)", sticker.toMarkdown())

        // 反斜杠与方括号
        val sticker2 = Sticker(name = "x\\y[z", url = "https://x/z.png")
        assertEquals("![x\\\\y\\[z](https://x/z.png)", sticker2.toMarkdown())
    }

    @Test
    fun stickerSetting_validationError_reportsSpecificProblems() {
        assertEquals(StickerConfigError.MissingUrl, StickerSetting().validationError())
        assertEquals(
            StickerConfigError.MissingAnonKey,
            StickerSetting(supabaseUrl = "https://test.supabase.co").validationError()
        )
        assertEquals(
            StickerConfigError.MissingBucket,
            StickerSetting(
                supabaseUrl = "https://test.supabase.co",
                anonKey = "eyJ-valid-anon-key-value",
            ).validationError()
        )
        assertEquals(
            StickerConfigError.InvalidUrl,
            StickerSetting(
                supabaseUrl = "not-a-url",
                anonKey = "eyJ-valid-anon-key-value",
                bucketName = "stickers",
            ).validationError()
        )
        assertEquals(
            StickerConfigError.InvalidAnonKey,
            StickerSetting(
                supabaseUrl = "https://test.supabase.co",
                anonKey = "bad-key",
                bucketName = "stickers",
            ).validationError()
        )
        assertEquals(
            StickerConfigError.InvalidBucket,
            StickerSetting(
                supabaseUrl = "https://test.supabase.co",
                anonKey = "eyJ-valid-anon-key-value",
                bucketName = "Bad Bucket",
            ).validationError()
        )
        assertNull(
            StickerSetting(
                supabaseUrl = "https://test.supabase.co",
                anonKey = "eyJ-valid-anon-key-value",
                bucketName = "stickers.demo-1",
            ).validationError()
        )
    }
}
