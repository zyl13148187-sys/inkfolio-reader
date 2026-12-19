package com.inkfolio.reader.domain.parser

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

data class MobiInspection(
    val title: String = "",
    val author: String = "",
    val charset: Charset = Charsets.UTF_8,
    val compression: Int = 1,
    val uncompressedTextLength: Long = 0L,
    val textRecordCount: Int = 0,
    val firstResourceIndex: Int = -1,
    val coverRecordIndex: Int = -1,
    val isImageHeavyComic: Boolean = false,
    val comicPageRecordIndices: List<Int> = emptyList(),
    val estimatedChapters: Int = 1,
    val recordOffsets: LongArray = LongArray(0)
)

/**
 * High-speed random-access PalmDB / MOBI / AZW3 inspector & image extractor.
 * Directly solves Kindle Comic MOBI files (like《進擊的巨人 01卷.mobi》) where pages are stored
 * as JPEG/PNG records referenced via <img recindex="00002"/>!
 */
object MobiArchiveInspector {

    private val IMG_RECINDEX_REGEX = Regex("""(?i)<img\b[^>]*?\brecindex\s*=\s*["']?0*([0-9]+)["']?[^>]*>""")
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")

    fun inspect(file: File): MobiInspection {
        RandomAccessFile(file, "r").use { raf ->
            val fileLen = raf.length()
            if (fileLen < 86) return MobiInspection()

            val dbNameBytes = ByteArray(32)
            raf.readFully(dbNameBytes)
            val fallbackTitle = String(dbNameBytes, Charsets.UTF_8).trim('\u0000', ' ')

            raf.seek(76)
            val numRecords = raf.readUnsignedShort()
            if (numRecords <= 1 || numRecords > 40000) {
                return MobiInspection(title = fallbackTitle)
            }

            val recordOffsets = LongArray(numRecords)
            for (i in 0 until numRecords) {
                recordOffsets[i] = raf.readInt().toLong() and 0xFFFFFFFFL
                raf.skipBytes(4)
            }

            val rec0 = readRecordBytes(raf, fileLen, recordOffsets, 0)
            if (rec0.size < 16) return MobiInspection(title = fallbackTitle)

            val bb = ByteBuffer.wrap(rec0).order(ByteOrder.BIG_ENDIAN)
            val compression = bb.getShort(0).toInt() and 0xFFFF
            val uncompressedTextLen = bb.getInt(4).toLong() and 0xFFFFFFFFL
            val textRecordCount = bb.getShort(8).toInt() and 0xFFFF

            var charset: Charset = Charsets.UTF_8
            var fullTitle = fallbackTitle
            var author = ""
            var firstResourceIndex = -1
            var coverOffset = -1

            if (rec0.size >= 132) {
                val magic = String(rec0, 16, 4, Charsets.US_ASCII)
                if (magic == "MOBI") {
                    val mobiHeaderLen = bb.getInt(20)
                    val textEncoding = bb.getInt(28)
                    charset = when (textEncoding) {
                        1252 -> Charset.forName("windows-1252")
                        65001 -> Charsets.UTF_8
                        else -> Charsets.UTF_8
                    }
                    val fullNameOffset = bb.getInt(84)
                    val fullNameLen = bb.getInt(88)
                    if (fullNameOffset > 0 && fullNameLen in 1..512 && fullNameOffset + fullNameLen <= rec0.size) {
                        val t = String(rec0, fullNameOffset, fullNameLen, charset).trim('\u0000', ' ')
                        if (t.isNotBlank()) fullTitle = t
                    }
                    if (rec0.size >= 112) {
                        firstResourceIndex = bb.getInt(108)
                    }
                    val exthFlags = bb.getInt(128)
                    val exthStart = 16 + mobiHeaderLen
                    if ((exthFlags and 0x40) != 0 && exthStart + 12 <= rec0.size) {
                        val exthMagic = String(rec0, exthStart, 4, Charsets.US_ASCII)
                        if (exthMagic == "EXTH") {
                            val exthCount = bb.getInt(exthStart + 8)
                            var pos = exthStart + 12
                            for (k in 0 until exthCount) {
                                if (pos + 8 > rec0.size) break
                                val recType = bb.getInt(pos)
                                val recLen = bb.getInt(pos + 4)
                                if (recLen < 8 || pos + recLen > rec0.size) break
                                val payloadLen = recLen - 8
                                when (recType) {
                                    100 -> author = String(rec0, pos + 8, payloadLen, charset).trim()
                                    503 -> {
                                        val t = String(rec0, pos + 8, payloadLen, charset).trim()
                                        if (t.isNotBlank()) fullTitle = t
                                    }
                                    201 -> if (payloadLen == 4) coverOffset = bb.getInt(pos + 8)
                                }
                                pos += recLen
                            }
                        }
                    }
                }
            }

            // Sample first few text records (or all if small comic HTML < 96KB!) to detect <img recindex> vs real prose text
            val sampleRecLimit = if (uncompressedTextLen <= 128 * 1024L) {
                minOf(numRecords - 1, textRecordCount.coerceAtLeast(1))
            } else {
                minOf(numRecords - 1, textRecordCount.coerceAtLeast(1), 6)
            }

            val sampleOut = ByteArrayOutputStream()
            for (r in 1..sampleRecLimit) {
                val raw = readRecordBytes(raf, fileLen, recordOffsets, r)
                val dec = when (compression) {
                    1 -> raw
                    2 -> decompressPalmDocLz77(raw)
                    else -> ByteArray(0)
                }
                sampleOut.write(dec)
            }
            val sampledHtml = String(sampleOut.toByteArray(), charset)
            val recIndexMatches = IMG_RECINDEX_REGEX.findAll(sampledHtml)
                .mapNotNull { it.groupValues[1].toIntOrNull() }
                .toList()
            val plainChars = HTML_TAG_REGEX.replace(sampledHtml, "")
                .replace("&nbsp;", "")
                .replace(Regex("""\s+"""), "")
                .length

            // Check image dominance:
            // E.g. 進擊的巨人 01卷.mobi: 85MB file, 19KB HTML, 189 <img recindex>, plainChars ~ 15!
            val textToFileRatio = uncompressedTextLen.toDouble() / fileLen.coerceAtLeast(1L).toDouble()
            val isComic = (recIndexMatches.size >= 5 && plainChars < recIndexMatches.size * 60) ||
                (fileLen > 2 * 1024 * 1024L && textToFileRatio < 0.03 && firstResourceIndex in 1 until numRecords && plainChars < 800)

            var comicRecordList = emptyList<Int>()
            if (isComic && firstResourceIndex in 1 until numRecords) {
                // Map 1-based recindex -> firstResourceIndex + (recindex - 1) and verify image header
                val mapped = recIndexMatches.mapNotNull { recIdx ->
                    val candidate = firstResourceIndex + recIdx - 1
                    if (candidate in 1 until numRecords && isImageRecord(raf, fileLen, recordOffsets, candidate)) {
                        candidate
                    } else if (firstResourceIndex + recIdx in 1 until numRecords &&
                        isImageRecord(raf, fileLen, recordOffsets, firstResourceIndex + recIdx)
                    ) {
                        firstResourceIndex + recIdx
                    } else null
                }.distinct()

                comicRecordList = if (mapped.size >= 3) {
                    mapped
                } else {
                    // Fallback: scan all image records >= firstResourceIndex
                    (firstResourceIndex until numRecords).filter { idx ->
                        isImageRecord(raf, fileLen, recordOffsets, idx)
                    }
                }
            }

            // Locate cover record
            var resolvedCoverRecord = -1
            if (comicRecordList.isNotEmpty()) {
                // Check if coverOffset points to a valid image record (often recindex=1 or first page)
                val candidate = if (coverOffset >= 0) firstResourceIndex + coverOffset else comicRecordList.first()
                resolvedCoverRecord = if (candidate in 1 until numRecords && isImageRecord(raf, fileLen, recordOffsets, candidate)) {
                    candidate
                } else {
                    comicRecordList.first()
                }
            } else if (firstResourceIndex in 1 until numRecords) {
                val startProbe = if (coverOffset >= 0 && firstResourceIndex + coverOffset < numRecords) {
                    firstResourceIndex + coverOffset
                } else {
                    firstResourceIndex
                }
                for (probe in startProbe until minOf(numRecords, startProbe + 8)) {
                    if (isImageRecord(raf, fileLen, recordOffsets, probe)) {
                        resolvedCoverRecord = probe
                        break
                    }
                }
            }

            val estChapters = if (isComic) {
                comicRecordList.size.coerceAtLeast(1)
            } else {
                (uncompressedTextLen / 12000L).toInt().coerceIn(1, 2000)
            }

            return MobiInspection(
                title = fullTitle,
                author = author,
                charset = charset,
                compression = compression,
                uncompressedTextLength = uncompressedTextLen,
                textRecordCount = textRecordCount,
                firstResourceIndex = firstResourceIndex,
                coverRecordIndex = resolvedCoverRecord,
                isImageHeavyComic = isComic,
                comicPageRecordIndices = comicRecordList,
                estimatedChapters = estChapters,
                recordOffsets = recordOffsets
            )
        }
    }

    fun readSingleRecord(file: File, recordOffsets: LongArray, recordIndex: Int): ByteArray {
        if (recordIndex !in recordOffsets.indices) return ByteArray(0)
        RandomAccessFile(file, "r").use { raf ->
            return readRecordBytes(raf, raf.length(), recordOffsets, recordIndex)
        }
    }

    internal fun readRecordBytes(
        raf: RandomAccessFile,
        fileLen: Long,
        offsets: LongArray,
        idx: Int
    ): ByteArray {
        if (idx < 0 || idx >= offsets.size) return ByteArray(0)
        val start = offsets[idx]
        val end = if (idx + 1 < offsets.size) offsets[idx + 1] else fileLen
        val len = (end - start).toInt().coerceIn(0, 16 * 1024 * 1024)
        if (len <= 0 || start < 0 || start >= fileLen) return ByteArray(0)
        raf.seek(start)
        val buf = ByteArray(len)
        raf.readFully(buf)
        return buf
    }

    private fun isImageRecord(
        raf: RandomAccessFile,
        fileLen: Long,
        offsets: LongArray,
        idx: Int
    ): Boolean {
        if (idx < 0 || idx >= offsets.size) return false
        val start = offsets[idx]
        val end = if (idx + 1 < offsets.size) offsets[idx + 1] else fileLen
        if (end - start < 32 || start >= fileLen) return false
        raf.seek(start)
        val head = ByteArray(12)
        raf.readFully(head)
        val isJpeg = (head[0].toInt() and 0xFF) == 0xFF && (head[1].toInt() and 0xFF) == 0xD8
        val isPng = (head[0].toInt() and 0xFF) == 0x89 && head[1] == 'P'.code.toByte()
        val isGif = head[0] == 'G'.code.toByte() && head[1] == 'I'.code.toByte()
        val isBmp = head[0] == 'B'.code.toByte() && head[1] == 'M'.code.toByte()
        val isWebp = head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() && head[8] == 'W'.code.toByte()
        return isJpeg || isPng || isGif || isBmp || isWebp
    }

    fun decompressPalmDocLz77(input: ByteArray): ByteArray {
        val out = ByteArray(input.size * 3 + 1024)
        var outPos = 0
        var buf = out

        fun ensureCap(extra: Int) {
            if (outPos + extra > buf.size) {
                buf = buf.copyOf(maxOf(buf.size * 2, outPos + extra + 1024))
            }
        }

        var i = 0
        while (i < input.size) {
            val b = input[i].toInt() and 0xFF
            i++
            when {
                b == 0x00 -> {
                    ensureCap(1)
                    buf[outPos++] = 0
                }
                b in 0x01..0x08 -> {
                    ensureCap(b)
                    for (k in 0 until b) {
                        if (i < input.size) buf[outPos++] = input[i++]
                    }
                }
                b in 0x09..0x7F -> {
                    ensureCap(1)
                    buf[outPos++] = b.toByte()
                }
                b in 0x80..0xBF -> {
                    if (i >= input.size) break
                    val next = input[i++].toInt() and 0xFF
                    val combined = ((b shl 8) or next) and 0x3FFF
                    val distance = combined ushr 3
                    val length = (combined and 0x07) + 3
                    if (distance in 1..outPos) {
                        ensureCap(length)
                        var copyPos = outPos - distance
                        for (k in 0 until length) {
                            buf[outPos++] = buf[copyPos++]
                        }
                    }
                }
                else -> {
                    ensureCap(2)
                    buf[outPos++] = ' '.code.toByte()
                    buf[outPos++] = (b xor 0x80).toByte()
                }
            }
        }
        // Strip trailingMOBI multibyte overlap bytes if present cleanly via caller or UTF-8 replacement
        return buf.copyOf(outPos)
    }
}
