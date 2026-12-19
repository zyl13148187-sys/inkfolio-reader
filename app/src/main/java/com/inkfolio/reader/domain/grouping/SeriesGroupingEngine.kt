package com.inkfolio.reader.domain.grouping

import java.io.File
import java.util.Locale

data class VolumeParseResult(
    val cleanTitle: String,
    val seriesTitle: String,
    val seriesKey: String,
    val volumeLabel: String,
    val volumeIndex: Double,
    val hasExplicitVolume: Boolean
)

/**
 * Industrial-grade comic & ebook multi-volume recognition and natural sorting engine.
 * Handles:
 * - Metadata title fallback when filename is bare volume like "漫画/01卷.mobi" (metaTitle="進擊的巨人 - 第01卷")
 * - Decimal episode/extra naming like "谷围南亭21.5番外篇：那年夏天宁静的江.pdf" or "谷围南亭59.0第二季序章.pdf"
 * - Release group bracket tags, CJK numerals, upper/middle/lower volumes, and pure numeric files inside series dirs.
 */
object SeriesGroupingEngine {

    private val GENERIC_FOLDER_NAMES = setOf(
        "0", "sdcard", "storage", "emulated", "download", "downloads", "documents",
        "books", "book", "comics", "comic", "manga", "mangas", "ebooks", "ebook",
        "novels", "novel", "reader", "files", "shared", "bluetooth", "weixin",
        "wechat", "qqfile_recv", "baidunetdisk", "quark", "quarkdownloads", "clouddrive",
        "ucdownloads", "漫画", "电子书", "小说", "图书", "书库", "下载", "书架",
        "本地书库", "sample_library", "imported_books", "压缩包版", "pdf版", "mobi版", "epub版"
    )

    private val FOLDER_SUFFIX_NOISE = Regex("""(?i)[\s._\-+]+(?:漫画|电子书|小说|全集|合集|完结|单行本|压缩包版|pdf|mobi|epub)+$""")

    private val NOISE_TAG_KEYWORDS = listOf(
        "汉化", "翻译", "扫图", "高清", "超清", "精校", "全彩", "完结", "未完",
        "连载", "单行本", "完全版", "爱藏版", "珍藏版", "台版", "港版", "日版",
        "东立", "玉皇朝", "天下", "文化传信", "青文", "尖端", "长鸿", "角川",
        "digital", "scan", "raw", "dl版", "epub", "mobi", "azw3", "pdf", "cbz", "cbr"
    )

    private val ANY_BRACKET_REGEX = Regex("""[\[【(（]([^\]】)）]{1,32})[\]】)）]""")

    // Bare volume filename like "01卷", "00卷", "35卷最终话", "第01话", "Vol.02" (no series name in filename!)
    private val BARE_VOLUME_ONLY_REGEX = Regex(
        """^(?:第\s*)?0*([0-9]+(?:\.[0-9]+)?|[零〇一二三四五六七八九十百千两]+)\s*[卷册冊话話集部篇回章]?(?:\s*(?:最终话|完结篇?|结局|番外篇?|特装版))?$"""
    )

    // Explicit CJK volume / chapter / book markers: 第01卷, 第十二册, 01卷, 第5话
    private val CJK_VOLUME_REGEX = Regex(
        """(?:第\s*([0-9]+(?:\.[0-9]+)?|[零〇一二三四五六七八九十百千两]+)\s*([卷册冊话話集部篇回章季]))|(?:(?:^|[\s._\-—:：])0*([0-9]{1,4}(?:\.[0-9]+)?)\s*([卷册冊话話集])(?=$|[\s._\-—:：完最番外]))"""
    )

    // English / International markers: Vol.01, Volume 2, V03, Ch.12, Chapter 5, Book 2, #04
    private val EN_VOLUME_REGEX = Regex(
        """(?i)(?:^|[\s._\-(\[【])(vol(?:ume)?|v|ch(?:apter)?|book|bk|part|ep|#)\.?\s*0*([0-9]+(?:\.[0-9]+)?)(?:$|[\s._\-)\]】:])"""
    )

    // Range volumes like "谷围南亭001-020", "谷围南亭091-100完", "镖人1-11"
    private val RANGE_VOLUME_REGEX = Regex(
        """^(.+?)(?:[\s._\-]*?)0*([0-9]{1,4})\s*[-~～至]\s*0*([0-9]{1,4})[卷册话集完结]*$"""
    )

    // Series + number (including decimals like 21.5, 59.0, 100.5) + optional trailing subtitle:
    // Matches "谷围南亭21.5番外篇：那年夏天宁静的江", "谷围南亭59.0第二季序章", "三体2：黑暗森林", "灌篮高手 01"
    private val SERIES_WITH_NUMBER_AND_SUFFIX_REGEX = Regex(
        """^(.+?)(?:[\s._\-]+|(?<=[\u4e00-\u9fa5A-Za-z]))0*([0-9]{1,4}(?:\.[0-9]+)?)(?:\s*[:：·\-—_]?\s*(.*))?$"""
    )

    // Upper / Middle / Lower / Extra volume markers when there is NO numeric volume attached
    private val PART_WORD_REGEX = Regex(
        """(?:[\s._\-(\[【（]|^)(前传|序篇|序卷|上册|上卷|上部|上篇|中册|中卷|中部|中篇|下册|下卷|下部|下篇|番外篇?|外传|特别篇|特典|附录)(?:[\s._\-)\]】）]|$)"""
    )
    private val PAREN_SINGLE_PART_REGEX = Regex("""[(（\[【]\s*([上中下])\s*[)）\]】]""")

    private val PURE_NUMBER_REGEX = Regex("""^0*([0-9]+(?:\.[0-9]+)?)$""")

    fun parseBookNaming(
        file: File,
        metaSeries: String? = null,
        metaVolumeIndex: Double? = null,
        metaTitle: String? = null
    ): VolumeParseResult {
        val rawBaseName = if (file.isDirectory) file.name else file.nameWithoutExtension
        val cleanedParent = findBestMeaningfulAncestor(file)

        // 1. Explicit metadata series field (ComicInfo.xml <Series>, EPUB calibre:series, FB2 sequence)
        if (!metaSeries.isNullOrBlank()) {
            val cleanMetaSeries = cleanSeriesDisplayName(metaSeries)
            val key = normalizeSeriesKey(cleanMetaSeries)
            val extracted = extractVolumeOnly(rawBaseName) ?: metaTitle?.let { extractVolumeOnly(it) }
            val idx = metaVolumeIndex ?: extracted?.first ?: Double.MAX_VALUE
            val label = when {
                metaVolumeIndex != null -> formatVolumeNumber(metaVolumeIndex, "卷")
                extracted != null -> extracted.second
                else -> cleanDisplayTitle(metaTitle ?: rawBaseName)
            }
            val displayBookTitle = metaTitle?.takeIf { it.isNotBlank() }
                ?: if (label.isNotBlank()) "$cleanMetaSeries $label" else cleanMetaSeries
            return VolumeParseResult(
                cleanTitle = displayBookTitle,
                seriesTitle = cleanMetaSeries,
                seriesKey = key,
                volumeLabel = label,
                volumeIndex = idx,
                hasExplicitVolume = metaVolumeIndex != null || idx < Double.MAX_VALUE
            )
        }

        val strippedFile = stripNoiseBrackets(rawBaseName).ifBlank { rawBaseName.trim() }

        // 2. Crucial check: If filename is ONLY a bare volume number (like "01卷.mobi", "35卷最终话.mobi", "01.cbz")
        // AND metaTitle has the real series + volume (like "進擊的巨人 - 第01卷") -> parse metaTitle!
        if (BARE_VOLUME_ONLY_REGEX.matches(strippedFile) && !metaTitle.isNullOrBlank()) {
            val parsedFromMeta = parseStringCore(
                workingName = stripNoiseBrackets(metaTitle).ifBlank { metaTitle.trim() },
                fallbackParentSeries = cleanedParent
            )
            // If metaTitle gave a real series name (not bare digits), use it!
            if (!BARE_VOLUME_ONLY_REGEX.matches(parsedFromMeta.seriesTitle)) {
                return parsedFromMeta
            }
        }

        return parseStringCore(
            workingName = strippedFile,
            fallbackParentSeries = cleanedParent
        )
    }

    private fun parseStringCore(
        workingName: String,
        fallbackParentSeries: String?
    ): VolumeParseResult {
        // A. Pure number filename: "01", "005", "12.5"
        PURE_NUMBER_REGEX.matchEntire(workingName)?.let { match ->
            val num = match.groupValues[1].toDoubleOrNull() ?: 1.0
            val series = fallbackParentSeries ?: workingName
            val label = formatVolumeNumber(num, "卷")
            return VolumeParseResult(
                cleanTitle = "$series $label",
                seriesTitle = series,
                seriesKey = normalizeSeriesKey(series),
                volumeLabel = label,
                volumeIndex = num,
                hasExplicitVolume = true
            )
        }

        // B. Bare volume filename without series prefix: "01卷", "00卷", "35卷最终话"
        BARE_VOLUME_ONLY_REGEX.matchEntire(workingName)?.let { match ->
            val num = parseChineseOrArabicNumber(match.groupValues[1]) ?: 1.0
            val series = fallbackParentSeries ?: workingName
            val label = workingName
            return VolumeParseResult(
                cleanTitle = if (fallbackParentSeries != null) "$series $label" else label,
                seriesTitle = series,
                seriesKey = normalizeSeriesKey(series),
                volumeLabel = label,
                volumeIndex = num,
                hasExplicitVolume = true
            )
        }

        // C. Explicit CJK volume marker: "進擊的巨人 - 第01卷", "灌篮高手 第05卷", "海贼王 12卷"
        CJK_VOLUME_REGEX.find(workingName)?.let { match ->
            val rawNum = match.groupValues[1].ifBlank { match.groupValues[3] }
            val rawUnit = match.groupValues[2].ifBlank { match.groupValues[4] }
            val unit = rawUnit.replace('冊', '册').replace('話', '话').ifBlank { "卷" }
            val num = parseChineseOrArabicNumber(rawNum) ?: 1.0
            val before = workingName.substring(0, match.range.first)
                .trim(' ', '_', '-', '—', '.', '·', ':', '：', '[', ']', '(', ')')
            val after = workingName.substring(match.range.last + 1)
                .trim(' ', '_', '-', '—', '.', '·', ':', '：', '[', ']', '(', ')')
            val series = when {
                before.isNotBlank() -> cleanSeriesDisplayName(before)
                fallbackParentSeries != null -> fallbackParentSeries
                after.isNotBlank() -> cleanSeriesDisplayName(after)
                else -> workingName
            }
            val label = formatVolumeNumber(num, unit)
            val fullLabel = if (after.isNotBlank() && after != series) "$label $after" else label
            return VolumeParseResult(
                cleanTitle = "$series $fullLabel".trim(),
                seriesTitle = series,
                seriesKey = normalizeSeriesKey(series),
                volumeLabel = fullLabel,
                volumeIndex = num,
                hasExplicitVolume = true
            )
        }

        // D. Explicit English volume marker: "One Piece Vol.03", "海贼王 v12"
        EN_VOLUME_REGEX.find(workingName)?.let { match ->
            val prefix = match.groupValues[1].lowercase(Locale.ROOT)
            val num = match.groupValues[2].toDoubleOrNull() ?: 1.0
            val before = workingName.substring(0, match.range.first).trim(' ', '_', '-', '—', '.', '·', ':', '：')
            val after = workingName.substring(match.range.last + 1).trim(' ', '_', '-', '—', '.', '·', ':', '：')
            val series = when {
                before.isNotBlank() -> cleanSeriesDisplayName(before)
                fallbackParentSeries != null -> fallbackParentSeries
                else -> workingName
            }
            val unit = if (prefix.startsWith("ch") || prefix == "ep") "话" else "卷"
            val label = formatVolumeNumber(num, unit)
            val fullLabel = if (after.isNotBlank()) "$label $after" else label
            return VolumeParseResult(
                cleanTitle = "$series $fullLabel".trim(),
                seriesTitle = series,
                seriesKey = normalizeSeriesKey(series),
                volumeLabel = fullLabel,
                volumeIndex = num,
                hasExplicitVolume = true
            )
        }

        // E. Range volumes: "谷围南亭001-020", "谷围南亭091-100完", "剑来 1-49"
        RANGE_VOLUME_REGEX.matchEntire(workingName)?.let { match ->
            val prefix = match.groupValues[1].trim(' ', '_', '-', '.', '（', '(')
            val start = match.groupValues[2].toIntOrNull() ?: 1
            val end = match.groupValues[3].toIntOrNull() ?: start
            if (prefix.isNotBlank() && end >= start) {
                val series = cleanSeriesDisplayName(prefix)
                val label = "第 %02d-%02d 册".format(start, end)
                return VolumeParseResult(
                    cleanTitle = "$series $label",
                    seriesTitle = series,
                    seriesKey = normalizeSeriesKey(series),
                    volumeLabel = label,
                    volumeIndex = start.toDouble(),
                    hasExplicitVolume = true
                )
            }
        }

        // F. Series + Number (supports decimals like 21.5 / 59.0 / 100.5!) + Optional Subtitle:
        // e.g. "谷围南亭21.5番外篇：那年夏天宁静的江", "三体2：黑暗森林", "灌篮高手 01"
        SERIES_WITH_NUMBER_AND_SUFFIX_REGEX.matchEntire(workingName)?.let { match ->
            val candidateSeries = match.groupValues[1].trim(' ', '_', '-', '.', '·')
            val numStr = match.groupValues[2]
            val suffix = match.groupValues[3].trim()
            val num = numStr.toDoubleOrNull()
            // Guard against mistaking "24史" (candidateSeries empty) or years without prefix
            if (candidateSeries.isNotBlank() && num != null && num <= 2500) {
                val series = cleanSeriesDisplayName(candidateSeries)
                val baseLabel = formatVolumeNumber(num, "册")
                val fullLabel = if (suffix.isNotBlank()) "$baseLabel · $suffix" else baseLabel
                return VolumeParseResult(
                    cleanTitle = "$series $fullLabel",
                    seriesTitle = series,
                    seriesKey = normalizeSeriesKey(series),
                    volumeLabel = fullLabel,
                    volumeIndex = num,
                    hasExplicitVolume = true
                )
            }
        }

        // G. Upper / Middle / Lower / Extra markers (without digits): "沙丘（上）", "鬼灭之刃 番外篇"
        extractPartWord(workingName)?.let { (seriesPart, partLabel, partIndex) ->
            val series = if (seriesPart.isNotBlank()) {
                cleanSeriesDisplayName(seriesPart)
            } else {
                fallbackParentSeries ?: workingName
            }
            return VolumeParseResult(
                cleanTitle = "$series $partLabel".trim(),
                seriesTitle = series,
                seriesKey = normalizeSeriesKey(series),
                volumeLabel = partLabel,
                volumeIndex = partIndex,
                hasExplicitVolume = true
            )
        }

        // H. Fallback: If inside a dedicated series folder, associate with parent folder candidate key
        if (fallbackParentSeries != null) {
            val cleanSelf = cleanDisplayTitle(workingName)
            return VolumeParseResult(
                cleanTitle = cleanSelf,
                seriesTitle = fallbackParentSeries,
                seriesKey = normalizeSeriesKey(fallbackParentSeries),
                volumeLabel = cleanSelf.removePrefix(fallbackParentSeries).trim(' ', '-', '_', '·', ':', '：').ifBlank { cleanSelf },
                volumeIndex = Double.MAX_VALUE,
                hasExplicitVolume = false
            )
        }

        val finalTitle = cleanDisplayTitle(workingName)
        return VolumeParseResult(
            cleanTitle = finalTitle,
            seriesTitle = finalTitle,
            seriesKey = normalizeSeriesKey(finalTitle),
            volumeLabel = "全一册",
            volumeIndex = Double.MAX_VALUE,
            hasExplicitVolume = false
        )
    }

    private fun findBestMeaningfulAncestor(file: File): String? {
        var parent = file.parentFile
        var hops = 0
        while (parent != null && hops < 2) {
            val name = parent.name.trim()
            if (isMeaningfulSeriesFolder(name)) {
                return cleanSeriesDisplayName(stripNoiseBrackets(name).ifBlank { name })
            }
            parent = parent.parentFile
            hops++
        }
        return null
    }

    fun isMeaningfulSeriesFolder(folderName: String): Boolean {
        val norm = folderName.trim().lowercase(Locale.ROOT)
        if (norm.length <= 1) return false
        if (norm in GENERIC_FOLDER_NAMES) return false
        // Reject 32-char hex hashes like Quark CloudDrive directory IDs "680af682546d4758a979f386b646ef96"
        if (norm.length >= 20 && norm.all { it in '0'..'9' || it in 'a'..'f' }) return false
        if (norm.contains("漫画+") || norm.contains("优先装")) return false
        return true
    }

    private fun cleanSeriesDisplayName(raw: String): String {
        val strippedSuffix = FOLDER_SUFFIX_NOISE.replace(raw.trim(), "").trim()
        return cleanDisplayTitle(strippedSuffix.ifBlank { raw })
    }

    fun normalizeSeriesKey(raw: String): String {
        val lowered = cleanSeriesDisplayName(raw).lowercase(Locale.ROOT)
        val sb = StringBuilder()
        for (ch in lowered) {
            val mapped = when (ch) {
                in 'Ａ'..'Ｚ' -> (ch.code - 0xFEE0).toChar()
                in 'ａ'..'ｚ' -> (ch.code - 0xFEE0).toChar()
                in '０'..'９' -> (ch.code - 0xFEE0).toChar()
                else -> ch
            }
            if (mapped.isLetterOrDigit() || Character.UnicodeScript.of(mapped.code) == Character.UnicodeScript.HAN) {
                sb.append(mapped)
            }
        }
        return sb.toString().ifBlank { lowered }
    }

    fun stripNoiseBrackets(name: String): String {
        val trimmed = name.trim()
        val isVolumeOrPart: (String) -> Boolean = { inside ->
            inside in setOf("上", "中", "下", "上册", "中册", "下册", "番外", "番外篇", "外传", "前传") ||
                CJK_VOLUME_REGEX.containsMatchIn(inside) ||
                EN_VOLUME_REGEX.containsMatchIn(" $inside ")
        }
        val isNoiseTag: (String) -> Boolean = { inside ->
            val lower = inside.lowercase(Locale.ROOT)
            NOISE_TAG_KEYWORDS.any { lower.contains(it) }
        }

        val textOutsideBrackets = ANY_BRACKET_REGEX.replace(trimmed) { m ->
            val inside = m.groupValues[1].trim()
            when {
                inside in setOf("上", "中", "下") -> " ($inside) "
                isVolumeOrPart(inside) -> " $inside "
                else -> " "
            }
        }.replace(Regex("""\s+"""), " ").trim()

        val remainderWithoutVol = CJK_VOLUME_REGEX.replace(textOutsideBrackets, "")
            .let { EN_VOLUME_REGEX.replace(it, "") }
            .trim(' ', '_', '-', '.')

        if (remainderWithoutVol.isNotBlank()) {
            return textOutsideBrackets
        }

        val bracketTokens = ANY_BRACKET_REGEX.findAll(trimmed)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() && !isNoiseTag(it) }
            .toList()

        if (bracketTokens.isEmpty()) return trimmed

        val volIdx = bracketTokens.indexOfFirst { isVolumeOrPart(it) }
        return if (volIdx > 0) {
            val seriesToken = bracketTokens[volIdx - 1]
            val volToken = bracketTokens[volIdx]
            "$seriesToken $volToken"
        } else {
            bracketTokens.joinToString(" ")
        }
    }

    private fun cleanDisplayTitle(raw: String): String {
        return raw.replace('_', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', '—', '.', '·', ':', '：')
            .ifBlank { raw.trim() }
    }

    private fun extractVolumeOnly(raw: String): Pair<Double, String>? {
        CJK_VOLUME_REGEX.find(raw)?.let { m ->
            val rawNum = m.groupValues[1].ifBlank { m.groupValues[3] }
            val rawUnit = m.groupValues[2].ifBlank { m.groupValues[4] }
            val num = parseChineseOrArabicNumber(rawNum) ?: return null
            val unit = rawUnit.replace('冊', '册').replace('話', '话').ifBlank { "卷" }
            return num to formatVolumeNumber(num, unit)
        }
        EN_VOLUME_REGEX.find(raw)?.let { m ->
            val num = m.groupValues[2].toDoubleOrNull() ?: return null
            return num to formatVolumeNumber(num, "卷")
        }
        return null
    }

    private fun extractPartWord(text: String): Triple<String, String, Double>? {
        PAREN_SINGLE_PART_REGEX.find(text)?.let { m ->
            val part = m.groupValues[1]
            val idx = when (part) {
                "上" -> 1.0
                "中" -> 2.0
                "下" -> 3.0
                else -> 1.0
            }
            val series = (text.substring(0, m.range.first) + " " + text.substring(m.range.last + 1))
                .trim(' ', '_', '-', '.')
            return Triple(series, "${part}册", idx)
        }

        PART_WORD_REGEX.find(text)?.let { m ->
            val word = m.groupValues[1]
            val idx = when {
                word.startsWith("前") || word.startsWith("序") -> 0.0
                word.startsWith("上") -> 1.0
                word.startsWith("中") -> 2.0
                word.startsWith("下") -> 3.0
                word.startsWith("番外") || word.startsWith("外传") || word.startsWith("特别") || word.startsWith("特典") || word.startsWith("附录") -> 9000.0
                else -> 100.0
            }
            val series = (text.substring(0, m.range.first) + " " + text.substring(m.range.last + 1))
                .trim(' ', '_', '-', '.')
            return Triple(series, word, idx)
        }
        return null
    }

    private fun formatVolumeNumber(num: Double, unit: String): String {
        val asLong = num.toLong()
        return if (num == asLong.toDouble()) {
            "第 %02d %s".format(asLong, unit)
        } else {
            "第 $num $unit"
        }
    }

    fun parseChineseOrArabicNumber(input: String): Double? {
        input.toDoubleOrNull()?.let { return it }
        val digitMap = mapOf(
            '零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2,
            '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7,
            '八' to 8, '九' to 9
        )
        val unitMap = mapOf('十' to 10, '百' to 100, '千' to 1000)

        var total = 0
        var current = 0
        var matchedAny = false
        for (ch in input) {
            when {
                ch in digitMap -> {
                    current = digitMap.getValue(ch)
                    matchedAny = true
                }
                ch in unitMap -> {
                    val unit = unitMap.getValue(ch)
                    total += (if (current == 0) 1 else current) * unit
                    current = 0
                    matchedAny = true
                }
            }
        }
        total += current
        return if (matchedAny) total.toDouble() else null
    }

    val NATURAL_STRING_COMPARATOR: Comparator<String> = Comparator { a, b ->
        compareNatural(a, b)
    }

    fun compareNatural(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        val na = a.length
        val nb = b.length

        while (ia < na && ib < nb) {
            val ca = a[ia]
            val cb = b[ib]

            if (ca.isDigit() && cb.isDigit()) {
                var za = ia
                while (za < na && a[za] == '0') za++
                var ea = za
                while (ea < na && a[ea].isDigit()) ea++

                var zb = ib
                while (zb < nb && b[zb] == '0') zb++
                var eb = zb
                while (eb < nb && b[eb].isDigit()) eb++

                val lenA = ea - za
                val lenB = eb - zb
                if (lenA != lenB) return lenA.compareTo(lenB)

                for (k in 0 until lenA) {
                    val diff = a[za + k].compareTo(b[zb + k])
                    if (diff != 0) return diff
                }
                val spanDiff = (ea - ia).compareTo(eb - ib)
                if (spanDiff != 0) return spanDiff

                ia = ea
                ib = eb
            } else {
                val diff = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (diff != 0) return diff
                ia++
                ib++
            }
        }
        return (na - ia).compareTo(nb - ib)
    }
}
