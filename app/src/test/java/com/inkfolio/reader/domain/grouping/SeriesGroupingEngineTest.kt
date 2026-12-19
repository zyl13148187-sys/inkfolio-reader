package com.inkfolio.reader.domain.grouping

import com.inkfolio.reader.data.model.BookFormat
import com.inkfolio.reader.domain.parser.EbookFormatParser
import com.inkfolio.reader.domain.parser.MobiArchiveInspector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SeriesGroupingEngineTest {

    @Test
    fun `merges full-bracketed manga volumes into same series key`() {
        val v1 = SeriesGroupingEngine.parseBookNaming(
            File("/storage/emulated/0/Download/[井上雄彦][灌篮高手][第01卷][东立完全版].cbz")
        )
        val v2 = SeriesGroupingEngine.parseBookNaming(
            File("/storage/emulated/0/Download/[井上雄彦] 灌篮高手 第12卷 (高清扫图).cbr")
        )

        assertEquals("灌篮高手", v1.seriesTitle)
        assertEquals(v1.seriesKey, v2.seriesKey)
        assertEquals(1.0, v1.volumeIndex, 0.001)
        assertEquals(12.0, v2.volumeIndex, 0.001)
    }

    @Test
    fun `resolves bare MOBI volume filename via internal metaTitle like Attack on Titan`() {
        val m1 = SeriesGroupingEngine.parseBookNaming(
            file = File("/sdcard/Download/漫画/01卷.mobi"),
            metaTitle = "進擊的巨人 - 第01卷"
        )
        val m35 = SeriesGroupingEngine.parseBookNaming(
            file = File("/sdcard/Download/漫画/35卷最终话.mobi"),
            metaTitle = "進擊的巨人 - 第35卷"
        )

        assertEquals("進擊的巨人", m1.seriesTitle)
        assertEquals(m1.seriesKey, m35.seriesKey)
        assertEquals(1.0, m1.volumeIndex, 0.001)
        assertEquals(35.0, m35.volumeIndex, 0.001)
    }

    @Test
    fun `merges decimal extra episodes cleanly like GuWeiNanTing`() {
        val ep21 = SeriesGroupingEngine.parseBookNaming(
            File("/sdcard/漫画+有声剧/谷围南亭 漫画/谷围南亭21.0.pdf")
        )
        val ep215 = SeriesGroupingEngine.parseBookNaming(
            File("/sdcard/漫画+有声剧/谷围南亭 漫画/谷围南亭21.5番外篇：那年夏天宁静的江.pdf")
        )
        val ep22 = SeriesGroupingEngine.parseBookNaming(
            File("/sdcard/漫画+有声剧/谷围南亭 漫画/谷围南亭22.pdf")
        )

        assertEquals("谷围南亭", ep21.seriesTitle)
        assertEquals(ep21.seriesKey, ep215.seriesKey)
        assertEquals(ep215.seriesKey, ep22.seriesKey)
        assertTrue(ep21.volumeIndex < ep215.volumeIndex && ep215.volumeIndex < ep22.volumeIndex)
    }

    @Test
    fun `extracts parent folder name when filenames are pure numbers`() {
        val f1 = SeriesGroupingEngine.parseBookNaming(File("/sdcard/Comics/钢之炼金术师/01.cbz"))
        val f2 = SeriesGroupingEngine.parseBookNaming(File("/sdcard/Comics/钢之炼金术师/02.cbz"))
        val other = SeriesGroupingEngine.parseBookNaming(File("/sdcard/Comics/海贼王/01.cbz"))

        assertEquals("钢之炼金术师", f1.seriesTitle)
        assertEquals(f1.seriesKey, f2.seriesKey)
        assertTrue(f1.seriesKey != other.seriesKey)
        assertEquals(1.0, f1.volumeIndex, 0.001)
        assertEquals(2.0, f2.volumeIndex, 0.001)
    }

    @Test
    fun `parses Chinese numerals and upper-middle-lower ebook series`() {
        val chNum = SeriesGroupingEngine.parseBookNaming(
            File("/sdcard/Books/剑来 第二十三卷.epub")
        )
        assertEquals("剑来", chNum.seriesTitle)
        assertEquals(23.0, chNum.volumeIndex, 0.001)

        val upper = SeriesGroupingEngine.parseBookNaming(File("/sdcard/Books/沙丘（上）.azw3"))
        val middle = SeriesGroupingEngine.parseBookNaming(File("/sdcard/Books/沙丘（中）.azw3"))
        val lower = SeriesGroupingEngine.parseBookNaming(File("/sdcard/Books/沙丘（下）.azw3"))

        assertEquals(upper.seriesKey, middle.seriesKey)
        assertEquals(middle.seriesKey, lower.seriesKey)
        assertTrue(upper.volumeIndex < middle.volumeIndex && middle.volumeIndex < lower.volumeIndex)
    }

    @Test
    fun `verifies real device 24 Histories EPUB instant lazy open and Attack on Titan MOBI comic classification`() {
        val base = "/sdcard/Download/QuarkDownloads/CloudDrive/680af682546d4758a979f386b646ef96"
        val historiesEpub = File(base, "二十四史（全集）.epub")
        if (historiesEpub.exists()) {
            val t0 = System.currentTimeMillis()
            val summary = EbookFormatParser.extractMetadataSummary(historiesEpub, BookFormat.EPUB)
            assertTrue("二十四史 must be classified as EBOOK, not comic!", !summary.isImageHeavyComicEpub)

            EbookFormatParser.openLazySource(historiesEpub, BookFormat.EPUB).use { source ->
                val openElapsed = System.currentTimeMillis() - t0
                println("Opened 二十四史 (${source.chapterCount} chapters) in ${openElapsed}ms")
                assertTrue("Expected >3000 chapters in 二十四史", source.chapterCount > 3000)
                val ch0 = source.loadChapter(0)
                val ch100 = source.loadChapter(100)
                assertTrue(ch0.blocks.isNotEmpty())
                assertTrue(ch100.blocks.isNotEmpty())
            }
        }

        val titanMobi = File(base, "漫画/01卷.mobi")
        if (titanMobi.exists()) {
            val info = MobiArchiveInspector.inspect(titanMobi)
            println("Inspected 01卷.mobi: title=${info.title}, isComic=${info.isImageHeavyComic}, pages=${info.comicPageRecordIndices.size}")
            assertTrue("01卷.mobi must be detected as image-heavy comic!", info.isImageHeavyComic)
            assertTrue("Expected >=185 comic pages in 01卷.mobi", info.comicPageRecordIndices.size >= 185)
            val firstPageBytes = MobiArchiveInspector.readSingleRecord(titanMobi, info.recordOffsets, info.comicPageRecordIndices[0])
            assertTrue("First page must be valid JPEG bytes", firstPageBytes.size > 10_000)
        }
    }
}
