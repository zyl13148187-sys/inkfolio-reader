package com.inkfolio.reader

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.inkfolio.reader.data.local.InkFolioDatabase
import com.inkfolio.reader.data.repository.LibraryRepository
import com.inkfolio.reader.data.repository.PreferencesRepository
import com.inkfolio.reader.domain.cover.CoverManager
import com.inkfolio.reader.domain.scanner.LocalLibraryScanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    val database: InkFolioDatabase by lazy {
        Room.databaseBuilder(
            context.applicationContext,
            InkFolioDatabase::class.java,
            "inkfolio_library.db"
        ).fallbackToDestructiveMigration().build()
    }

    val preferencesRepository: PreferencesRepository by lazy {
        PreferencesRepository(context.applicationContext)
    }

    val libraryRepository: LibraryRepository by lazy {
        LibraryRepository(database.libraryDao())
    }

    val coverManager: CoverManager by lazy {
        CoverManager(context.applicationContext)
    }

    val scanner: LocalLibraryScanner by lazy {
        LocalLibraryScanner(
            context = context.applicationContext,
            dao = database.libraryDao(),
            repository = libraryRepository
        )
    }
}

class InkFolioApp : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        // One-time background upgrade migration: re-classify & regroup existing v1.0 books
        // so misclassified MOBI/EPUB comics (like 進擊的巨人) & mod zips are fixed automatically!
        val sp = getSharedPreferences("inkfolio_migrations", Context.MODE_PRIVATE)
        if (sp.getInt("content_classifier_version", 0) < 2) {
            appScope.launch {
                runCatching {
                    val count = container.database.libraryDao().getAllBooks().size
                    if (count > 0) {
                        container.libraryRepository.reclassifyAndRegroupExistingLibrary()
                    }
                    sp.edit().putInt("content_classifier_version", 2).apply()
                }
            }
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .crossfade(140)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.22)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_cover_cache"))
                    .maxSizeBytes(64L * 1024 * 1024)
                    .build()
            }
            .build()
    }
}
