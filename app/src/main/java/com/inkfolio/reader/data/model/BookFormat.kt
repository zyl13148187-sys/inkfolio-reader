package com.inkfolio.reader.data.model

import java.io.File
import java.util.Locale

enum class MediaCategory(val label: String) {
    COMIC("漫画"),
    EBOOK("电子书")
}

enum class BookFormat(
    val displayName: String,
    val defaultCategory: MediaCategory,
    val extensions: Set<String>
) {
    CBZ("CBZ", MediaCategory.COMIC, setOf("cbz")),
    ZIP("ZIP", MediaCategory.COMIC, setOf("zip")),
    CBR("CBR", MediaCategory.COMIC, setOf("cbr")),
    RAR("RAR", MediaCategory.COMIC, setOf("rar")),
    CB7("CB7", MediaCategory.COMIC, setOf("cb7")),
    SEVEN_Z("7Z", MediaCategory.COMIC, setOf("7z")),
    CBT("CBT", MediaCategory.COMIC, setOf("cbt")),
    TAR("TAR", MediaCategory.COMIC, setOf("tar")),
    IMAGE_FOLDER("图集", MediaCategory.COMIC, emptySet()),
    EPUB_COMIC("图漫EPUB", MediaCategory.COMIC, emptySet()),
    MOBI_COMIC("图漫MOBI", MediaCategory.COMIC, emptySet()),
    PDF("PDF", MediaCategory.EBOOK, setOf("pdf")),
    EPUB("EPUB", MediaCategory.EBOOK, setOf("epub")),
    MOBI("MOBI", MediaCategory.EBOOK, setOf("mobi", "prc")),
    AZW3("AZW3", MediaCategory.EBOOK, setOf("azw3", "azw", "kf8")),
    FB2("FB2", MediaCategory.EBOOK, setOf("fb2")),
    TXT("TXT", MediaCategory.EBOOK, setOf("txt")),
    HTML("HTML", MediaCategory.EBOOK, setOf("html", "htm", "xhtml")),
    MARKDOWN("MD", MediaCategory.EBOOK, setOf("md", "markdown"));

    val isArchiveComic: Boolean
        get() = this in setOf(CBZ, ZIP, CBR, RAR, CB7, SEVEN_Z, CBT, TAR)

    /**
     * Whether this format renders via page-bitmap engine (archives, image EPUB/MOBI, PDF, image folder).
     * Note: PDF can be categorized as EBOOK (text-heavy) or COMIC (image-heavy) on the shelf while
     * rendering crisply through PdfRenderer!
     */
    val usesBitmapPageEngine: Boolean
        get() = isArchiveComic || this in setOf(IMAGE_FOLDER, EPUB_COMIC, MOBI_COMIC, PDF)

    companion object {
        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")

        val ALL_SUPPORTED_FILE_EXTENSIONS: Set<String> by lazy {
            entries.flatMap { it.extensions }.toSet()
        }

        fun fromFile(file: File): BookFormat? {
            if (file.isDirectory) {
                return IMAGE_FOLDER
            }
            val ext = file.extension.lowercase(Locale.ROOT)
            return entries.firstOrNull { ext in it.extensions }
        }

        fun isImageFileName(name: String): Boolean {
            val clean = name.substringAfterLast('/')
            if (clean.startsWith(".") || clean.startsWith("__MACOSX")) return false
            val ext = clean.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return ext in IMAGE_EXTENSIONS
        }
    }
}
