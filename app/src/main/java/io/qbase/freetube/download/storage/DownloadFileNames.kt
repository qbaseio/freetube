package io.qbase.freetube.download.storage

/** File names in the download folder, `<title> [<videoId>].<ext>` (DESIGN.md §6.7), and playlist folder names (§6.8). */
object DownloadFileNames {
    /** Most file systems allow 255 bytes per name. */
    private const val MAX_NAME_BYTES = 255
    private val illegal = Regex("""[\\/:*?"<>|\u0000-\u001f\u007f]""")

    fun fileName(title: String, videoId: String, extension: String): String {
        val suffix = " [$videoId].$extension"
        val clean = clean(title).ifEmpty { "video" }
        return truncateUtf8(clean, MAX_NAME_BYTES - suffix.toByteArray().size).trimEnd() + suffix
    }

    /** A playlist folder name typed by the user, made safe; null if nothing usable is left. */
    fun folderName(typed: String): String? =
        truncateUtf8(clean(typed), MAX_NAME_BYTES).trimEnd().trimEnd('.').trimEnd().takeIf { it.isNotEmpty() }

    /** The video id in a name made by [fileName], also after a provider added ` (1)` to it. */
    fun videoId(fileName: String): String? = ID_IN_NAME.find(fileName)?.groupValues?.get(1)

    /** A file's name without the extension, the ` [id]` and a provider's ` (1)`: the title to show. */
    fun displayTitle(fileName: String): String {
        val base = fileName.substringBeforeLast('.', fileName).ifEmpty { fileName }
        return ID_IN_NAME.find(fileName)?.let { fileName.substring(0, it.range.first) }?.ifEmpty { null } ?: base
    }

    /** Tabs and newlines become spaces before illegal characters go; no leading dots (hidden files) or trailing dots (invalid on FAT/exFAT). */
    private fun clean(text: String): String = text.replace(Regex("""\s+"""), " ")
        .replace(illegal, "_")
        .trim()
        .trim('.')
        .trim()

    private val ID_IN_NAME = Regex(""" \[([A-Za-z0-9_-]{11})](?: \(\d+\))?\.[^.\s]+$""")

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
}
