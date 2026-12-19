package com.inkfolio.reader.domain.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates real multi-volume CBZ comic archives, multi-volume EPUB ebooks, and a TXT novel
 * locally on device so the user can test auto-folder grouping, volume selection, and both readers immediately.
 */
object SampleLibraryGenerator {

    suspend fun generateDemoBooks(context: Context): File = withContext(Dispatchers.IO) {
        val root = File(context.filesDir, "sample_library").apply { mkdirs() }

        // 1. Multi-volume Comic Series (3 volumes of CBZ with real manga panel pages & ComicInfo.xml)
        val comicSeriesDir = File(root, "山海墨影录").apply { mkdirs() }
        val comicVolumes = listOf(
            Triple(1, "初入昆仑", 0xFF2D4A43.toInt()),
            Triple(2, "沧海龙吟", 0xFF7F4F24.toInt()),
            Triple(3, "九天破晓", 0xFF355070.toInt())
        )
        for ((volNum, subtitle, accentColor) in comicVolumes) {
            val cbzFile = File(comicSeriesDir, "[墨卷漫画] 山海墨影录 第0${volNum}卷 $subtitle.cbz")
            if (!cbzFile.exists()) {
                createSampleCbz(
                    outFile = cbzFile,
                    seriesTitle = "山海墨影录",
                    volumeNum = volNum,
                    subtitle = subtitle,
                    accentColor = accentColor,
                    pageCount = 6
                )
            }
        }

        // 2. Multi-volume EPUB Ebook Series (3 volumes flat in root directory to demonstrate filename auto-merge!)
        val epubVolumes = listOf(
            Triple(1, "星河黎明", listOf("第一章 观测站的微光", "第二章 深空回响", "第三章 远航誓言")),
            Triple(2, "暗域迷航", listOf("第一章 寂静星云", "第二章 引力潮汐", "第三章 破壁之思")),
            Triple(3, "永恒归途", listOf("第一章 群星彼岸", "第二章 岁月留痕", "终章 新纪元"))
        )
        for ((volNum, subtitle, chapters) in epubVolumes) {
            val epubFile = File(root, "星海纪年 第0${volNum}册：$subtitle.epub")
            if (!epubFile.exists()) {
                createSampleEpub(
                    outFile = epubFile,
                    seriesName = "星海纪年",
                    volumeNum = volNum,
                    bookTitle = "星海纪年 第0${volNum}册：$subtitle",
                    author = "林墨白",
                    chapterTitles = chapters
                )
            }
        }

        // 3. Standalone TXT Multi-chapter Novel
        val txtFile = File(root, "浮生书房随笔.txt")
        if (!txtFile.exists()) {
            txtFile.writeText(
                buildString {
                    appendLine("序章 雨夜与旧书页")
                    appendLine("窗外的春雨淅淅沥沥地落在青石板上，书架上的油墨香在暖黄的台灯下格外安静。")
                    appendLine("翻开一卷装帧温润的书册，字里行间的呼吸仿佛跨越了百年的光阴。")
                    appendLine()
                    appendLine("第一章 纸上的山河")
                    for (i in 1..18) {
                        appendLine("山川湖海皆可收纳于方寸书页之间。第 $i 段札记记录着旅途中的见闻：晨雾漫过松林，远处的钟声清越悠长，行人在渡口驻足回望。")
                    }
                    appendLine()
                    appendLine("第二章 墨色与留白")
                    for (i in 1..18) {
                        appendLine("好的排版如同山水画中的留白，行距疏朗，字句从容。无论是翻阅一册连载漫画，还是细品一部长篇小说，安静无扰的沉浸感始终是阅读最本真的乐趣。（札记 $i）")
                    }
                },
                Charsets.UTF_8
            )
        }

        root
    }

    private fun createSampleCbz(
        outFile: File,
        seriesTitle: String,
        volumeNum: Int,
        subtitle: String,
        accentColor: Int,
        pageCount: Int
    ) {
        ZipOutputStream(FileOutputStream(outFile)).use { zos ->
            val comicInfoXml = """
                <?xml version="1.0" encoding="utf-8"?>
                <ComicInfo>
                    <Series>$seriesTitle</Series>
                    <Title>第 0$volumeNum 卷 $subtitle</Title>
                    <Number>$volumeNum</Number>
                    <Volume>$volumeNum</Volume>
                    <Writer>墨卷工坊</Writer>
                </ComicInfo>
            """.trimIndent()
            zos.putNextEntry(ZipEntry("ComicInfo.xml"))
            zos.write(comicInfoXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            for (page in 1..pageCount) {
                val bmp = drawMangaDemoPage(seriesTitle, volumeNum, subtitle, page, pageCount, accentColor)
                val pngBytes = ByteArrayOutputStream().also {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 88, it)
                }.toByteArray()
                bmp.recycle()

                zos.putNextEntry(ZipEntry("page_%03d.jpg".format(page)))
                zos.write(pngBytes)
                zos.closeEntry()
            }
        }
    }

    private fun drawMangaDemoPage(
        series: String,
        vol: Int,
        subtitle: String,
        page: Int,
        total: Int,
        accentColor: Int
    ): Bitmap {
        val w = 900
        val h = 1280
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.parseColor("#FAF6EE"))

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E1E1E")
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E1E1E")
            isFakeBoldText = true
        }

        if (page == 1) {
            // Cover Page
            fillPaint.color = accentColor
            canvas.drawRect(40f, 40f, w - 40f, h - 40f, fillPaint)
            fillPaint.color = Color.parseColor("#FBF7F0")
            canvas.drawRoundRect(RectF(90f, 120f, w - 90f, 760f), 20f, 20f, fillPaint)

            textPaint.textSize = 68f
            textPaint.color = accentColor
            canvas.drawText(series, 140f, 290f, textPaint)

            textPaint.textSize = 48f
            textPaint.color = Color.parseColor("#333333")
            canvas.drawText("第 0$vol 卷 · $subtitle", 140f, 410f, textPaint)

            textPaint.textSize = 30f
            textPaint.color = Color.parseColor("#666666")
            canvas.drawText("全格式漫画双核渲染演示 · 共 $total 页", 140f, 520f, textPaint)
            canvas.drawText("支持目录选册 & 卷末无缝续读下一卷", 140f, 580f, textPaint)
        } else {
            // Comic Panels Layout
            // Top Panel
            fillPaint.color = Color.WHITE
            val topRect = RectF(60f, 70f, w - 60f, 450f)
            canvas.drawRect(topRect, fillPaint)
            canvas.drawRect(topRect, borderPaint)

            fillPaint.color = (accentColor and 0x00FFFFFF) or 0x26000000
            canvas.drawRect(80f, 90f, w - 80f, 430f, fillPaint)

            textPaint.textSize = 38f
            textPaint.color = accentColor
            canvas.drawText("$series · 第 0$vol 卷 ($subtitle)", 105f, 175f, textPaint)
            textPaint.textSize = 30f
            textPaint.color = Color.parseColor("#2B2B2B")
            canvas.drawText("分镜画面 #$page — 双击或双指捏合可无级放大细节", 105f, 260f, textPaint)

            // Middle Split Panels
            val leftPanel = RectF(60f, 480f, 430f, 890f)
            val rightPanel = RectF(460f, 480f, w - 60f, 890f)
            fillPaint.color = Color.WHITE
            canvas.drawRect(leftPanel, fillPaint)
            canvas.drawRect(rightPanel, fillPaint)
            canvas.drawRect(leftPanel, borderPaint)
            canvas.drawRect(rightPanel, borderPaint)

            // Speech bubbles
            canvas.drawOval(RectF(100f, 530f, 390f, 700f), borderPaint)
            textPaint.textSize = 26f
            canvas.drawText("点击中央呼出菜单", 135f, 610f, textPaint)
            canvas.drawText("在【选册】秒切卷数", 130f, 650f, textPaint)

            canvas.drawOval(RectF(500f, 540f, 800f, 710f), borderPaint)
            canvas.drawText("支持日漫右→左", 555f, 615f, textPaint)
            canvas.drawText("条漫与双页拼合！", 545f, 655f, textPaint)

            // Bottom Panel
            val botRect = RectF(60f, 920f, w - 60f, 1180f)
            canvas.drawRect(botRect, fillPaint)
            canvas.drawRect(botRect, borderPaint)
            textPaint.textSize = 32f
            val tip = if (page == total) {
                "已至本卷末页！继续向后翻页即可无缝进入下一卷 →"
            } else {
                "当前进度：第 $page / $total 页"
            }
            canvas.drawText(tip, 100f, 1060f, textPaint)
        }
        return bmp
    }

    private fun createSampleEpub(
        outFile: File,
        seriesName: String,
        volumeNum: Int,
        bookTitle: String,
        author: String,
        chapterTitles: List<String>
    ) {
        ZipOutputStream(FileOutputStream(outFile)).use { zos ->
            // mimetype
            zos.putNextEntry(ZipEntry("mimetype"))
            zos.write("application/epub+zip".toByteArray(Charsets.US_ASCII))
            zos.closeEntry()

            // META-INF/container.xml
            val containerXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles>
                    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                  </rootfiles>
                </container>
            """.trimIndent()
            zos.putNextEntry(ZipEntry("META-INF/container.xml"))
            zos.write(containerXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            val manifestItems = chapterTitles.indices.joinToString("\n") { idx ->
                """<item id="ch${idx + 1}" href="ch${idx + 1}.xhtml" media-type="application/xhtml+xml"/>"""
            }
            val spineItems = chapterTitles.indices.joinToString("\n") { idx ->
                """<itemref idref="ch${idx + 1}"/>"""
            }

            val opfXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" unique-identifier="BookId" version="2.0">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:title>$bookTitle</dc:title>
                    <dc:creator>$author</dc:creator>
                    <dc:language>zh-CN</dc:language>
                    <meta name="calibre:series" content="$seriesName"/>
                    <meta name="calibre:series_index" content="$volumeNum"/>
                  </metadata>
                  <manifest>
                    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                    $manifestItems
                  </manifest>
                  <spine toc="ncx">
                    $spineItems
                  </spine>
                </package>
            """.trimIndent()
            zos.putNextEntry(ZipEntry("OEBPS/content.opf"))
            zos.write(opfXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            val navPoints = chapterTitles.mapIndexed { idx, chTitle ->
                """
                <navPoint id="navPoint-${idx + 1}" playOrder="${idx + 1}">
                  <navLabel><text>$chTitle</text></navLabel>
                  <content src="ch${idx + 1}.xhtml"/>
                </navPoint>
                """.trimIndent()
            }.joinToString("\n")

            val ncxXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                  <head><meta name="dtb:uid" content="uid-$volumeNum"/></head>
                  <docTitle><text>$bookTitle</text></docTitle>
                  <navMap>
                    $navPoints
                  </navMap>
                </ncx>
            """.trimIndent()
            zos.putNextEntry(ZipEntry("OEBPS/toc.ncx"))
            zos.write(ncxXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            chapterTitles.forEachIndexed { idx, chTitle ->
                val paragraphs = (1..14).joinToString("\n") { pIdx ->
                    "<p>这是《$bookTitle》中「$chTitle」的第 $pIdx 自然段。苍穹深处的星光穿过寂静的尘埃云，在观测仪上投下温柔而清晰的谱线。你可以在底栏随时切换六种护眼纸张背景、调节字号与行距，或打开【目录/选册】抽屉在《$seriesName》三册合集之间自由跳转。</p>"
                }
                val xhtml = """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <html xmlns="http://www.w3.org/1999/xhtml">
                    <head><title>$chTitle</title></head>
                    <body>
                      <h1>$chTitle</h1>
                      $paragraphs
                    </body>
                    </html>
                """.trimIndent()
                zos.putNextEntry(ZipEntry("OEBPS/ch${idx + 1}.xhtml"))
                zos.write(xhtml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
    }
}
