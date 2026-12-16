package com.mk.vietdub.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

class NameReaderTest {
    /** Từ không dấu có trong bảng phát âm tiếng Việt (từ có dấu luôn được coi là tiếng Việt). */
    private val vi = setOf("cha", "li", "na", "da", "ma", "đa", "ta", "ca", "xa", "cu", "ra", "anh", "ban", "o")
    private val en = setOf("john", "smith", "new", "york", "hello", "tesla")
    private val hv = HanViet.load(
        BufferedReader(StringReader("张\tzhang=trương\n伟\twei=vĩ\n李\tli=lý\n娜\tna=na\n刘\tliu=lưu\n备\tbei=bị\n")),
    )
    private val reader = NameReader({ it in vi }, { it in en }, hv)

    private fun show(parts: List<SpeechPart>) = parts.joinToString(" | ") { (if (it.english) "EN:" else "VI:") + it.text }

    @Test
    fun `cau toan tieng Viet giu nguyen`() {
        val text = "Các thủ lĩnh bộ lạc gọi cho cậu bé."
        assertEquals(listOf(SpeechPart(text, false)), reader.speech(text, "en", ""))
        assertEquals(text, reader.subtitle(text, "zh", "部落首领"))
    }

    @Test
    fun `video tieng Anh doc ten bang giong My`() {
        assertEquals(
            "VI:Tôi gặp | EN:John Smith | VI:ở | EN:New York, | VI:anh ấy rất vui.",
            show(reader.speech("Tôi gặp John Smith ở New York, anh ấy rất vui.", "en", "")),
        )
    }

    @Test
    fun `so van doc giong Viet`() {
        assertEquals("EN:John | VI:5 tuổi.", show(reader.speech("John 5 tuổi.", "en", "")))
    }

    @Test
    fun `video tieng Nhat doc ten theo tung am`() {
        assertEquals("VI:da ma đa đã gặp xa cu ra.", show(reader.speech("Yamada đã gặp Sakura.", "ja", "")))
        // Phụ đề giữ nguyên chữ romaji.
        assertEquals("Yamada đã gặp Sakura.", reader.subtitle("Yamada đã gặp Sakura.", "ja", ""))
    }

    @Test
    fun `video tieng Nhat co tu tieng Anh`() {
        assertEquals("VI:ta na ca nói | EN:Hello", show(reader.speech("Tanaka nói Hello", "ja", "")))
    }

    @Test
    fun `video tieng Trung doi pinyin sang Han Viet`() {
        assertEquals("Trương Vĩ đến rồi.", reader.subtitle("Zhang Wei đến rồi.", "zh", "张伟来了。"))
        assertEquals("Cha Trương Vĩ đến.", reader.subtitle("Cha Zhangwei đến.", "zh", "张伟的爸爸来了。"))
        // 王 không có trong bảng thử: "Wang" giữ nguyên, "Liu Bei" vẫn đổi.
        assertEquals("Wang nói với Lưu Bị.", reader.subtitle("Wang nói với Liu Bei.", "zh", "王对刘备说"))
    }

    @Test
    fun `ten Trung trung chu Viet chi doi khi khop cau goc`() {
        assertEquals("Lý Na thắng.", reader.subtitle("Li Na thắng.", "zh", "李娜赢了"))
        assertEquals("Li Na thắng.", reader.subtitle("Li Na thắng.", "zh", "她赢了"))
        // Từ tiếng Việt viết thường không bị đụng tới.
        assertEquals("cha mẹ Zhang", reader.subtitle("cha mẹ Zhang", "zh", "她"))
    }

    @Test
    fun `khong co giong My thi doc thu theo am Viet`() {
        val noEnglish = NameReader({ it in vi }, null, null)
        assertEquals("VI:ta na ca gặp John.", show(noEnglish.speech("Tanaka gặp John.", "en", "")))
    }
}
