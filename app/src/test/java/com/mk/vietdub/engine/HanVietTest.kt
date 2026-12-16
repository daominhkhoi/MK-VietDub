package com.mk.vietdub.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

class HanVietTest {
    private val table = """
        # thử
        张	zhang=trương
        伟	wei=vĩ
        小	xiao=tiểu
        明	ming=minh;meng=minh
        李	li=lý
        娜	na=na
        西	xi=tây
        安	an=an
        先	xian=tiên
        长	zhang=trưởng;chang=trường
    """.trimIndent()

    private val hv = HanViet.load(BufferedReader(StringReader(table)))

    @Test
    fun `doi ten theo chu Han trong cau goc`() {
        assertEquals(listOf("Trương", "Vĩ"), hv.convertRun(listOf("Zhang", "Wei"), "张伟来了。"))
    }

    @Test
    fun `ten viet lien mot tu`() {
        assertEquals(listOf("Trương Vĩ"), hv.convertRun(listOf("Zhangwei"), "我是张伟"))
    }

    @Test
    fun `chu nhieu am doc theo am trong ban dich`() {
        assertEquals(listOf("Trường"), hv.convertRun(listOf("Chang"), "长"))
        assertEquals(listOf("Trưởng"), hv.convertRun(listOf("Zhang"), "长"))
    }

    @Test
    fun `thu cac cach tach am khac nhau`() {
        // "xian" có thể là 先 (tiên) hoặc 西安 (Tây An): chọn cách khớp với câu gốc.
        assertEquals(listOf("Tây An"), hv.convertRun(listOf("Xian"), "西安很美"))
        assertEquals(listOf("Tiên"), hv.convertRun(listOf("Xian"), "先"))
        assertEquals(listOf("Tây An"), hv.convertRun(listOf("Xi'an"), "西安"))
    }

    @Test
    fun `khong co chu khop thi khong doi`() {
        assertNull(hv.convertRun(listOf("Zhang", "Wei"), "李娜"))
        assertNull(hv.convertRun(listOf("Zhang"), ""))
        // Phải liền nhau trong câu gốc.
        assertNull(hv.convertRun(listOf("Zhang", "Wei"), "张先伟"))
    }

    @Test
    fun `nhan biet pinyin`() {
        assertTrue(hv.isPinyin("Zhangwei"))
        assertTrue(hv.isPinyin("XIAO"))
        assertFalse(hv.isPinyin("John"))
        assertFalse(hv.isPinyin("Trương"))
    }
}
