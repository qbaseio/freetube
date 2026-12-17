package io.qbase.freetube.download.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFileNamesTest {
    @Test
    fun `title and id make the name`() {
        assertEquals("Caminandes 3 - Llamigos [SkVqJ1SGeL0].mp4", DownloadFileNames.fileName("Caminandes 3 - Llamigos", "SkVqJ1SGeL0", "mp4"))
    }

    @Test
    fun `illegal characters are replaced and whitespace collapsed`() {
        assertEquals(
            "a_b_c_ d_e_f_g_h_i [id].mp3",
            DownloadFileNames.fileName("a/b\\c: d*e?f\"g<h>i", "id", "mp3").replace("|", "_"),
        )
        assertEquals("Tab and newline [id].m4a", DownloadFileNames.fileName("Tab\tand\n newline", "id", "m4a"))
    }

    @Test
    fun `leading and trailing dots are removed, empty titles get a name`() {
        assertEquals("hidden [id].opus", DownloadFileNames.fileName("..hidden.", "id", "opus"))
        assertEquals("video [id].mkv", DownloadFileNames.fileName(" ... ", "id", "mkv"))
    }

    @Test
    fun `long names fit in 255 bytes without splitting characters`() {
        val name = DownloadFileNames.fileName("日本語のタイトル😀".repeat(40), "SkVqJ1SGeL0", "webm")
        assertTrue(name.toByteArray().size <= 255)
        assertTrue(name.endsWith(" [SkVqJ1SGeL0].webm"))
        assertTrue(name.none { it == '�' })
        // No broken surrogate pair before the suffix.
        val title = name.removeSuffix(" [SkVqJ1SGeL0].webm")
        assertEquals(title, String(title.toByteArray()))
    }

    @Test
    fun `utf8 truncation keeps whole code points`() {
        assertEquals("ab", DownloadFileNames.truncateUtf8("ab😀", 5))
        assertEquals("ab😀", DownloadFileNames.truncateUtf8("ab😀", 6))
    }

    @Test
    fun `folder names are cleaned and empty names refused`() {
        assertEquals("Kiếm chúc đại hoang", DownloadFileNames.folderName("  Kiếm chúc\tđại   hoang "))
        assertEquals("a_b_c", DownloadFileNames.folderName("a/b:c"))
        assertEquals("hidden", DownloadFileNames.folderName("..hidden.."))
        assertNull(DownloadFileNames.folderName("   "))
        assertNull(DownloadFileNames.folderName("."))
        assertNull(DownloadFileNames.folderName(".."))
        assertTrue(DownloadFileNames.folderName("日本".repeat(200))!!.toByteArray().size <= 255)
    }

    @Test
    fun `the video id is read back from a file name, also with a provider suffix`() {
        val name = DownloadFileNames.fileName("#1 Chương 1 - 2", "SkVqJ1SGeL0", "m4a")
        assertEquals("SkVqJ1SGeL0", DownloadFileNames.videoId(name))
        assertEquals("SkVqJ1SGeL0", DownloadFileNames.videoId("#1 Chương 1 - 2 [SkVqJ1SGeL0] (1).m4a"))
        assertNull(DownloadFileNames.videoId("song.mp3"))
        assertNull(DownloadFileNames.videoId("notes [short].txt"))
    }

    @Test
    fun `the display title drops the id, suffix and extension`() {
        assertEquals("#1 Chương 1", DownloadFileNames.displayTitle("#1 Chương 1 [SkVqJ1SGeL0] (2).m4a"))
        assertEquals("my song", DownloadFileNames.displayTitle("my song.mp3"))
        assertEquals("README", DownloadFileNames.displayTitle("README"))
    }
}
