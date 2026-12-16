package com.mk.vietdub.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RomajiTest {
    /** Một phần nhỏ bảng phát âm tiếng Việt, đủ cho các ví dụ. */
    private val vi = setOf(
        "a", "i", "u", "ê", "ô", "da", "ma", "đa", "ta", "na", "ca", "xa", "cu", "ra", "tô", "ki", "hô", "cai",
        "đô", "kên", "ken", "sin", "si", "gi", "riu", "chư", "ba", "phu", "kê", "du", "lô", "lôn", "mê", "kia",
    )
    private val romaji = Romaji { it in vi }

    @Test
    fun `doc tung am theo kieu Viet`() {
        assertEquals("da ma đa", romaji.toVietnamese("Yamada"))
        assertEquals("ta na ca", romaji.toVietnamese("Tanaka"))
        assertEquals("xa cu ra", romaji.toVietnamese("Sakura"))
    }

    @Test
    fun `am ghep voi y khong co trong tieng Viet thi tach doi`() {
        // "kyo" → "kiô" không có trong bảng → "ki" + "ô".
        assertEquals("tô ki ô", romaji.toVietnamese("Tokyo"))
    }

    @Test
    fun `nguyen am dai chi doc mot lan`() {
        assertEquals("tô ki ô", romaji.toVietnamese("Tōkyō"))
        assertEquals("riu", romaji.toVietnamese("Ryuu"))
        assertEquals("kê ta", romaji.toVietnamese("Keita"))
    }

    @Test
    fun `phu am doi bo qua va gop nguyen am doi`() {
        assertEquals("hô cai đô", romaji.toVietnamese("Hokkaido"))
    }

    @Test
    fun `am n dung rieng ghep vao am truoc`() {
        assertEquals("kên ta", romaji.toVietnamese("Kenta"))
        assertEquals("sin gi", romaji.toVietnamese("Shinji"))
    }

    @Test
    fun `cac am dac biet`() {
        assertEquals("chư ba xa", romaji.toVietnamese("Tsubasa"))
        assertEquals("phu gi", romaji.toVietnamese("Fuji"))
        assertEquals("du ki", romaji.toVietnamese("Yuki"))
    }

    @Test
    fun `ten nuoc ngoai khac doc thu theo am`() {
        assertEquals("ê lôn", romaji.toVietnamese("Elon"))
    }

    @Test
    fun `tu khong phai romaji tra ve null`() {
        assertNull(romaji.toVietnamese("Smith"))
        assertNull(romaji.toVietnamese("Hello"))
        assertNull(romaji.toVietnamese("Đà"))
        assertNull(romaji.toVietnamese(""))
    }
}
