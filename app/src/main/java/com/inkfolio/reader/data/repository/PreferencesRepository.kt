package com.inkfolio.reader.data.repository

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "inkfolio_preferences")

enum class AppThemeMode(val label: String) {
    WARM_PAPER("暖墨纸白"),
    DARK_NIGHT("深邃夜读"),
    E_INK("墨水屏高对比"),
    DYNAMIC("壁纸动态取色")
}

enum class ShelfLayoutMode(val label: String) {
    GRID_3("三列书架"),
    GRID_2("双列大封"),
    LIST("详细列表")
}

enum class ComicReadMode(val label: String) {
    LTR_COMIC("国漫 (左→右)"),
    RTL_MANGA("日漫 (右→左)"),
    WEBTOON("条漫 (上下无缝)"),
    DOUBLE_PAGE("双页拼合")
}

enum class EbookPaperTheme(
    val label: String,
    val bgHex: String,
    val fgHex: String,
    val accentHex: String
) {
    PURE_WHITE("素雅纯白", "#FFFFFF", "#1F2328", "#2D6A4F"),
    WARM_PARCHMENT("暖羊皮纸", "#F6EFE2", "#2C241B", "#A45A2A"),
    SAGE_GREEN("护眼豆沙绿", "#DCEAD9", "#1E2E22", "#2E6F40"),
    TWILIGHT_GRAY("暮光灰暗", "#23272E", "#D7DCE2", "#7FA89B"),
    OLED_BLACK("OLED 纯黑", "#000000", "#BDBDBD", "#6B9E8C"),
    EINK_CONTRAST("墨水屏黑白", "#FFFFFF", "#000000", "#000000")
}

enum class EbookPageMode(val label: String) {
    PAGINATED("左右翻页"),
    VERTICAL_SCROLL("上下滚动")
}

enum class EbookFontFamily(val label: String, val cssStack: String) {
    SERIF("宋韵衬线", "'Noto Serif CJK SC', 'Source Han Serif SC', Georgia, serif"),
    SANS("雅黑无衬线", "'Noto Sans CJK SC', 'Source Han Sans SC', sans-serif"),
    KAITI("书卷楷体", "'STKaiti', 'KaiTi', '楷体', serif")
}

data class UserPreferences(
    val appThemeMode: AppThemeMode = AppThemeMode.WARM_PAPER,
    val shelfLayoutMode: ShelfLayoutMode = ShelfLayoutMode.GRID_3,
    val showFormatBadge: Boolean = true,
    val minScanFileSizeKb: Int = 20,
    val scanImageFoldersAsComic: Boolean = true,
    val comicReadMode: ComicReadMode = ComicReadMode.LTR_COMIC,
    val comicDoublePageCoverSolo: Boolean = true,
    val comicAutoTrimBorders: Boolean = false,
    val comicNightDimAlpha: Float = 0f,
    val autoContinueNextVolume: Boolean = true,
    val volumeKeyPaging: Boolean = true,
    val keepScreenOn: Boolean = true,
    val ebookPaperTheme: EbookPaperTheme = EbookPaperTheme.WARM_PARCHMENT,
    val ebookPageMode: EbookPageMode = EbookPageMode.PAGINATED,
    val ebookFontFamily: EbookFontFamily = EbookFontFamily.SERIF,
    val ebookFontSizeSp: Int = 18,
    val ebookLineHeight: Float = 1.75f,
    val ebookMarginDp: Int = 20
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val APP_THEME = stringPreferencesKey("app_theme")
        val SHELF_LAYOUT = stringPreferencesKey("shelf_layout")
        val SHOW_FORMAT_BADGE = booleanPreferencesKey("show_format_badge")
        val MIN_SCAN_KB = intPreferencesKey("min_scan_kb")
        val SCAN_IMG_FOLDERS = booleanPreferencesKey("scan_img_folders")
        val COMIC_MODE = stringPreferencesKey("comic_mode")
        val COMIC_COVER_SOLO = booleanPreferencesKey("comic_cover_solo")
        val COMIC_TRIM = booleanPreferencesKey("comic_trim")
        val COMIC_DIM = floatPreferencesKey("comic_dim")
        val AUTO_NEXT_VOL = booleanPreferencesKey("auto_next_vol")
        val VOL_KEY_PAGING = booleanPreferencesKey("vol_key_paging")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val EBOOK_PAPER = stringPreferencesKey("ebook_paper")
        val EBOOK_PAGE_MODE = stringPreferencesKey("ebook_page_mode")
        val EBOOK_FONT_FAMILY = stringPreferencesKey("ebook_font_family")
        val EBOOK_FONT_SIZE = intPreferencesKey("ebook_font_size")
        val EBOOK_LINE_HEIGHT = floatPreferencesKey("ebook_line_height")
        val EBOOK_MARGIN = intPreferencesKey("ebook_margin")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            appThemeMode = prefs[Keys.APP_THEME]?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
                ?: AppThemeMode.WARM_PAPER,
            shelfLayoutMode = prefs[Keys.SHELF_LAYOUT]?.let { runCatching { ShelfLayoutMode.valueOf(it) }.getOrNull() }
                ?: ShelfLayoutMode.GRID_3,
            showFormatBadge = prefs[Keys.SHOW_FORMAT_BADGE] ?: true,
            minScanFileSizeKb = prefs[Keys.MIN_SCAN_KB] ?: 20,
            scanImageFoldersAsComic = prefs[Keys.SCAN_IMG_FOLDERS] ?: true,
            comicReadMode = prefs[Keys.COMIC_MODE]?.let { runCatching { ComicReadMode.valueOf(it) }.getOrNull() }
                ?: ComicReadMode.LTR_COMIC,
            comicDoublePageCoverSolo = prefs[Keys.COMIC_COVER_SOLO] ?: true,
            comicAutoTrimBorders = prefs[Keys.COMIC_TRIM] ?: false,
            comicNightDimAlpha = prefs[Keys.COMIC_DIM] ?: 0f,
            autoContinueNextVolume = prefs[Keys.AUTO_NEXT_VOL] ?: true,
            volumeKeyPaging = prefs[Keys.VOL_KEY_PAGING] ?: true,
            keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: true,
            ebookPaperTheme = prefs[Keys.EBOOK_PAPER]?.let { runCatching { EbookPaperTheme.valueOf(it) }.getOrNull() }
                ?: EbookPaperTheme.WARM_PARCHMENT,
            ebookPageMode = prefs[Keys.EBOOK_PAGE_MODE]?.let { runCatching { EbookPageMode.valueOf(it) }.getOrNull() }
                ?: EbookPageMode.PAGINATED,
            ebookFontFamily = prefs[Keys.EBOOK_FONT_FAMILY]?.let { runCatching { EbookFontFamily.valueOf(it) }.getOrNull() }
                ?: EbookFontFamily.SERIF,
            ebookFontSizeSp = prefs[Keys.EBOOK_FONT_SIZE] ?: 18,
            ebookLineHeight = prefs[Keys.EBOOK_LINE_HEIGHT] ?: 1.75f,
            ebookMarginDp = prefs[Keys.EBOOK_MARGIN] ?: 20
        )
    }

    suspend fun updateAppTheme(mode: AppThemeMode) {
        context.dataStore.edit { it[Keys.APP_THEME] = mode.name }
    }

    suspend fun updateShelfLayout(mode: ShelfLayoutMode) {
        context.dataStore.edit { it[Keys.SHELF_LAYOUT] = mode.name }
    }

    suspend fun updateShowFormatBadge(show: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_FORMAT_BADGE] = show }
    }

    suspend fun updateScanSettings(minSizeKb: Int? = null, scanImageFolders: Boolean? = null) {
        context.dataStore.edit { prefs ->
            minSizeKb?.let { prefs[Keys.MIN_SCAN_KB] = it }
            scanImageFolders?.let { prefs[Keys.SCAN_IMG_FOLDERS] = it }
        }
    }

    suspend fun updateComicSettings(
        mode: ComicReadMode? = null,
        coverSolo: Boolean? = null,
        autoTrim: Boolean? = null,
        nightDim: Float? = null
    ) {
        context.dataStore.edit { prefs ->
            mode?.let { prefs[Keys.COMIC_MODE] = it.name }
            coverSolo?.let { prefs[Keys.COMIC_COVER_SOLO] = it }
            autoTrim?.let { prefs[Keys.COMIC_TRIM] = it }
            nightDim?.let { prefs[Keys.COMIC_DIM] = it.coerceIn(0f, 0.75f) }
        }
    }

    suspend fun updateReaderGeneral(
        autoNextVol: Boolean? = null,
        volumeKeyPaging: Boolean? = null,
        keepScreenOn: Boolean? = null
    ) {
        context.dataStore.edit { prefs ->
            autoNextVol?.let { prefs[Keys.AUTO_NEXT_VOL] = it }
            volumeKeyPaging?.let { prefs[Keys.VOL_KEY_PAGING] = it }
            keepScreenOn?.let { prefs[Keys.KEEP_SCREEN_ON] = it }
        }
    }

    suspend fun updateEbookSettings(
        paper: EbookPaperTheme? = null,
        pageMode: EbookPageMode? = null,
        fontFamily: EbookFontFamily? = null,
        fontSizeSp: Int? = null,
        lineHeight: Float? = null,
        marginDp: Int? = null
    ) {
        context.dataStore.edit { prefs ->
            paper?.let { prefs[Keys.EBOOK_PAPER] = it.name }
            pageMode?.let { prefs[Keys.EBOOK_PAGE_MODE] = it.name }
            fontFamily?.let { prefs[Keys.EBOOK_FONT_FAMILY] = it.name }
            fontSizeSp?.let { prefs[Keys.EBOOK_FONT_SIZE] = it.coerceIn(12, 36) }
            lineHeight?.let { prefs[Keys.EBOOK_LINE_HEIGHT] = it.coerceIn(1.2f, 2.5f) }
            marginDp?.let { prefs[Keys.EBOOK_MARGIN] = it.coerceIn(8, 48) }
        }
    }
}
