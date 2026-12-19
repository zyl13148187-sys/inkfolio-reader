package com.inkfolio.reader.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "series",
    indices = [Index(value = ["seriesKey"], unique = true)]
)
data class SeriesEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val seriesKey: String,
    val title: String,
    val coverPath: String? = null,
    val category: String = "COMIC",
    val isManual: Boolean = false,
    val isPinned: Boolean = false,
    val bookCount: Int = 0,
    val readBookCount: Int = 0,
    val lastReadBookId: Long? = null,
    val lastReadAt: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "books",
    indices = [
        Index(value = ["filePath"], unique = true),
        Index(value = ["seriesId"]),
        Index(value = ["seriesCandidateKey"])
    ]
)
data class BookEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val filePath: String,
    val fileName: String,
    val title: String,
    val volumeLabel: String = "",
    val volumeIndex: Double = Double.MAX_VALUE,
    val seriesId: Long? = null,
    val seriesCandidateKey: String = "",
    val seriesCandidateTitle: String = "",
    val isSeriesDetached: Boolean = false,
    val author: String = "",
    val format: String = "CBZ",
    val category: String = "COMIC",
    val fileSize: Long = 0L,
    val lastModified: Long = 0L,
    val coverPath: String? = null,
    val totalUnits: Int = 0,
    val currentPosition: Int = 0,
    val currentOffset: Int = 0,
    val progressPercent: Float = 0f,
    val isCompleted: Boolean = false,
    val isPinned: Boolean = false,
    val readingTimeSeconds: Long = 0L,
    val lastReadAt: Long = 0L,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "bookmarks",
    indices = [Index(value = ["bookId"])]
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val bookId: Long,
    val title: String,
    val position: Int,
    val offset: Int = 0,
    val snippet: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
