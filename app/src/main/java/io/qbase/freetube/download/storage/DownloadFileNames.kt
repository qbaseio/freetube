package io.qbase.freetube.download.storage

/** File names in the download folder: `<title> [<videoId>].<ext>` (DESIGN.md §6.7). */
object DownloadFileNames {
    /** Most file systems allow 255 bytes per name. */
    private const val MAX_NAME_BYTES = 255
    private val illegal = Regex("""[\\/:*?"<>|\u0000-\u001f\u007f]""")

    fun fileName(title: String, videoId: String, extension: String): String {
        val suffix = " [$videoId].$extension"
        val clean = title.replace(Regex("""\s+"""), " ") // tabs and newlines become spaces before illegal characters go
            .replace(illegal, "_")
            .trim()
            .trim('.')              // no hidden files, no trailing dots (invalid on FAT/exFAT SD cards)
            .ifEmpty { "video" }
        return truncateUtf8(clean, MAX_NAME_BYTES - suffix.toByteArray().size).trimEnd() + suffix
    }

    /** Cuts [text] to at most [maxBytes] of UTF-8 without splitting a character (or a surrogate pair). */
    internal fun truncateUtf8(text: String, maxBytes: Int): String {
        if (text.toByteArray().size <= maxBytes) return text
        var bytes = 0
        var end = 0
        while (end < text.length) {
            val cp = text.codePointAt(end)
            val size = String(Character.toChars(cp)).toByteArray().size
            if (bytes + size > maxBytes) break
            bytes += size
            end += Character.charCount(cp)
        }
        return text.substring(0, end)
    }

    fun subfolder(isVideo: Boolean) = if (isVideo) "Video" else "Audio"
}
