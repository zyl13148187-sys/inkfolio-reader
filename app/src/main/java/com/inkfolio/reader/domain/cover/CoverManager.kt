package com.inkfolio.reader.domain.cover

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URLEncoder

data class OnlineCoverCandidate(
    val title: String,
    val subtitle: String,
    val imageUrl: String,
    val sourceName: String
)

/**
 * Handles both Local Gallery Cover Replacement and Multi-Source Online High-Res Cover Search
 * (WeRead + Bangumi Manga/Book + Apple Books), optimized for direct fast connectivity.
 */
class CoverManager(private val context: Context) {

    private val coversDir: File by lazy {
        File(context.filesDir, "covers").apply { mkdirs() }
    }

    /**
     * Save user-picked local gallery/file Uri as a crisp WebP cover file with unique timestamp
     * so Coil refreshes immediately without stale cache.
     */
    suspend fun saveCoverFromLocalUri(uri: Uri, prefixKey: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@runCatching null
            saveBitmapBytesAsCover(bytes, prefixKey)
        }.getOrNull()
    }

    /**
     * Download an online cover image URL and persist it locally into coversDir.
     */
    suspend fun downloadAndSaveOnlineCover(imageUrl: String, prefixKey: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = httpGetBytes(imageUrl, timeoutMs = 10_000) ?: return@runCatching null
            saveBitmapBytesAsCover(bytes, prefixKey)
        }.getOrNull()
    }

    /**
     * Concurrently query WeRead (中文小说/古籍/出版书), Bangumi (中日韩漫画/轻小说), and Apple Books.
     */
    suspend fun searchOnlineCovers(query: String): List<OnlineCoverCandidate> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@withContext emptyList()

        coroutineScope {
            val bangumiDeferred = async { searchBangumiBookCovers(cleanQuery) }
            val wereadDeferred = async { searchWeReadCovers(cleanQuery) }
            val itunesDeferred = async { searchAppleBooksCovers(cleanQuery) }

            val combined = ArrayList<OnlineCoverCandidate>(24)
            combined += wereadDeferred.await()
            combined += bangumiDeferred.await()
            combined += itunesDeferred.await()

            combined.distinctBy { it.imageUrl }
        }
    }

    private fun searchWeReadCovers(keyword: String): List<OnlineCoverCandidate> {
        return runCatching {
            val encoded = URLEncoder.encode(keyword, "UTF-8")
            val url = "https://weread.qq.com/web/search/global?keyword=$encoded&maxIdx=0&count=10"
            val jsonStr = httpGetString(url) ?: return emptyList()
            val root = JSONObject(jsonStr)
            val books = root.optJSONArray("books") ?: return emptyList()
            val out = ArrayList<OnlineCoverCandidate>()
            for (i in 0 until books.length()) {
                val info = books.optJSONObject(i)?.optJSONObject("bookInfo") ?: continue
                val title = info.optString("title").trim()
                val author = info.optString("author").trim()
                var cover = info.optString("cover").trim().replace("http://", "https://")
                if (cover.isBlank()) continue
                // Upgrade thumbnail /s_ prefix to high-res /t6_ cover on WeRead CDN
                cover = cover.replace("/s_", "/t6_")
                out += OnlineCoverCandidate(
                    title = title.ifBlank { keyword },
                    subtitle = author,
                    imageUrl = cover,
                    sourceName = "出版书库"
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun searchBangumiBookCovers(keyword: String): List<OnlineCoverCandidate> {
        return runCatching {
            val encoded = URLEncoder.encode(keyword, "UTF-8")
            val url = "https://api.bgm.tv/search/subject/$encoded?type=1&responseGroup=small&max_results=10"
            val jsonStr = httpGetString(url) ?: return emptyList()
            val root = JSONObject(jsonStr)
            val list = root.optJSONArray("list") ?: return emptyList()
            val out = ArrayList<OnlineCoverCandidate>()
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val nameCn = item.optString("name_cn").trim()
                val nameRaw = item.optString("name").trim()
                val images = item.optJSONObject("images") ?: continue
                val large = images.optString("large").ifBlank { images.optString("common") }
                    .trim()
                    .replace("http://", "https://")
                if (large.isBlank()) continue
                out += OnlineCoverCandidate(
                    title = nameCn.ifBlank { nameRaw }.ifBlank { keyword },
                    subtitle = if (nameCn.isNotBlank() && nameRaw != nameCn) nameRaw else "漫画 / 轻小说",
                    imageUrl = large,
                    sourceName = "Bangumi 漫画"
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun searchAppleBooksCovers(keyword: String): List<OnlineCoverCandidate> {
        return runCatching {
            val encoded = URLEncoder.encode(keyword, "UTF-8")
            val url = "https://itunes.apple.com/search?term=$encoded&country=tw&media=ebook&limit=8"
            val jsonStr = httpGetString(url) ?: return emptyList()
            val root = JSONObject(jsonStr)
            val results = root.optJSONArray("results") ?: return emptyList()
            val out = ArrayList<OnlineCoverCandidate>()
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val title = item.optString("trackName").ifBlank { item.optString("trackCensoredName") }.trim()
                val author = item.optString("artistName").trim()
                val art100 = item.optString("artworkUrl100").trim().replace("http://", "https://")
                if (art100.isBlank()) continue
                val highRes = art100.replace("100x100bb", "600x600bb")
                out += OnlineCoverCandidate(
                    title = title.ifBlank { keyword },
                    subtitle = author,
                    imageUrl = highRes,
                    sourceName = "Apple Books"
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun httpGetString(urlStr: String, timeoutMs: Int = 7000): String? {
        val bytes = httpGetBytes(urlStr, timeoutMs) ?: return null
        return String(bytes, Charsets.UTF_8)
    }

    private fun httpGetBytes(urlStr: String, timeoutMs: Int = 8000): ByteArray? {
        val conn = (java.net.URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "InkFolioReader/1.1 (Android; LocalReader)")
            setRequestProperty("Accept", "application/json, image/*, */*")
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { it.readBytes() }
            } else null
        } finally {
            conn.disconnect()
        }
    }

    fun saveBitmapBytesAsCover(bytes: ByteArray, prefixKey: String): String? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxDim / (sample * 2) >= 640) sample *= 2

        val bmp = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null

        val targetMax = 560f
        val scale = (targetMax / maxOf(bmp.width, bmp.height).coerceAtLeast(1)).coerceAtMost(1f)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * scale).toInt().coerceAtLeast(1),
                (bmp.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bmp

        val safeKey = prefixKey.replace(Regex("[^A-Za-z0-9_]"), "").take(24)
        val outFile = File(coversDir, "custom_${safeKey}_${System.currentTimeMillis()}.webp")
        FileOutputStream(outFile).use { fos ->
            val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            scaled.compress(fmt, 88, fos)
        }
        if (scaled != bmp) scaled.recycle()
        bmp.recycle()
        return outFile.absolutePath
    }
}
