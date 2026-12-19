package com.inkfolio.reader.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {

    @Query("SELECT * FROM books ORDER BY addedAt DESC")
    fun observeAllBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM series ORDER BY isPinned DESC, lastReadAt DESC, updatedAt DESC")
    fun observeAllSeries(): Flow<List<SeriesEntity>>

    @Query("SELECT * FROM books WHERE seriesId = :seriesId ORDER BY volumeIndex ASC, fileName ASC")
    fun observeBooksInSeries(seriesId: Long): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE seriesId = :seriesId ORDER BY volumeIndex ASC, fileName ASC")
    suspend fun getBooksInSeries(seriesId: Long): List<BookEntity>

    @Query("SELECT * FROM series WHERE id = :seriesId LIMIT 1")
    fun observeSeriesById(seriesId: Long): Flow<SeriesEntity?>

    @Query("SELECT * FROM series WHERE id = :seriesId LIMIT 1")
    suspend fun getSeriesById(seriesId: Long): SeriesEntity?

    @Query("SELECT * FROM series WHERE seriesKey = :seriesKey LIMIT 1")
    suspend fun getSeriesByKey(seriesKey: String): SeriesEntity?

    @Query("SELECT * FROM books")
    suspend fun getAllBooks(): List<BookEntity>

    @Query("SELECT filePath FROM books")
    suspend fun getAllBookPaths(): List<String>

    @Query("SELECT * FROM series")
    suspend fun getAllSeries(): List<SeriesEntity>

    @Query("SELECT * FROM books WHERE id = :bookId LIMIT 1")
    suspend fun getBookById(bookId: Long): BookEntity?

    @Query("SELECT * FROM books WHERE id = :bookId LIMIT 1")
    fun observeBookById(bookId: Long): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE filePath = :path LIMIT 1")
    suspend fun getBookByPath(path: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBook(book: BookEntity): Long

    @Update
    suspend fun updateBook(book: BookEntity)

    @Update
    suspend fun updateBooks(books: List<BookEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSeries(series: SeriesEntity): Long

    @Update
    suspend fun updateSeries(series: SeriesEntity)

    @Query("DELETE FROM books WHERE id IN (:bookIds)")
    suspend fun deleteBooksByIds(bookIds: List<Long>)

    @Query("DELETE FROM books")
    suspend fun deleteAllBooks()

    @Query("DELETE FROM series")
    suspend fun deleteAllSeries()

    @Query("DELETE FROM series WHERE id = :seriesId")
    suspend fun deleteSeriesById(seriesId: Long)

    @Query("DELETE FROM series WHERE id NOT IN (SELECT DISTINCT seriesId FROM books WHERE seriesId IS NOT NULL)")
    suspend fun deleteEmptySeries()

    // Bookmarks
    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY position ASC, createdAt DESC")
    fun observeBookmarksForBook(bookId: Long): Flow<List<BookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookmark(bookmark: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE id = :bookmarkId")
    suspend fun deleteBookmark(bookmarkId: Long)
}

@Database(
    entities = [SeriesEntity::class, BookEntity::class, BookmarkEntity::class],
    version = 1,
    exportSchema = false
)
abstract class InkFolioDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
}
