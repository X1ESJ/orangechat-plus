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
    fun toMarkdown_escapesNameMetacharacters() {
        val sticker = Sticker(name = "a]b(c", url = "https://x/y.png")
        assertEquals("![a\\]b\\(c](https://x/y.png)", sticker.toMarkdown())

        // 反斜杠与方括号
        val sticker2 = Sticker(name = "x\\y[z", url = "https://x/z.png")
        assertEquals("![x\\\\y\\[z](https://x/z.png)", sticker2.toMarkdown())
    }
}
