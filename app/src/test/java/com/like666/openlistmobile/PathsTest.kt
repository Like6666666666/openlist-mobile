package com.like666.openlistmobile

import com.like666.openlistmobile.util.FileKind
import com.like666.openlistmobile.util.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PathsTest {

    @Test
    fun normalize_handlesEmptyAndSlashes() {
        assertEquals("/", Paths.normalize(""))
        assertEquals("/", Paths.normalize("/"))
        assertEquals("/a/b", Paths.normalize("a/b/"))
        assertEquals("/a/b", Paths.normalize("//a//b//"))
        assertEquals("/a/b", Paths.normalize("\\a\\b "))
    }

    @Test
    fun joinAndParent() {
        assertEquals("/a/b", Paths.join("/a", "b"))
        assertEquals("/b", Paths.join("/", "b"))
        assertEquals("/", Paths.parent("/"))
        assertEquals("/", Paths.parent("/a"))
        assertEquals("/a", Paths.parent("/a/b"))
        assertEquals("b", Paths.name("/a/b"))
        assertEquals("/", Paths.name("/"))
    }

    @Test
    fun segmentsAndEncodePath() {
        assertEquals(listOf("电影", "2024 年"), Paths.segments("/电影/2024 年/"))
        assertEquals("/%E7%94%B5%E5%BD%B1/2024%20%E5%B9%B4", Paths.encodePath("/电影/2024 年"))
        assertEquals("/", Paths.encodePath("/"))
        assertEquals("/a%2Bb/c%23d", Paths.encodePath("/a+b/c#d"))
    }

    @Test
    fun normalizeServerUrl_addsSchemeAndStripsSlash() {
        assertEquals("http://192.168.1.10:5244", Paths.normalizeServerUrl("192.168.1.10:5244"))
        assertEquals("https://pan.example.com", Paths.normalizeServerUrl(" https://pan.example.com/ "))
        assertEquals("http://host", Paths.normalizeServerUrl("http://host//"))
    }

    @Test
    fun formatSize() {
        assertEquals("0 B", Paths.formatSize(0))
        assertEquals("1023 B", Paths.formatSize(1023))
        assertEquals("1.0 KB", Paths.formatSize(1024))
        assertEquals("1.5 MB", Paths.formatSize(1024L * 1024 * 3 / 2))
        assertEquals("2.0 GB", Paths.formatSize(2L * 1024 * 1024 * 1024))
    }

    @Test
    fun formatTime_parsesRfc3339WithNanos() {
        val out = Paths.formatTime("2026-12-25T11:06:21.682457+08:00")
        assertTrue(out.matches(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}")))
        assertEquals("", Paths.formatTime(""))
    }

    @Test
    fun kindOf_byExtension() {
        assertEquals(FileKind.FOLDER, Paths.kindOf("docs", true))
        assertEquals(FileKind.IMAGE, Paths.kindOf("a.JPG", false))
        assertEquals(FileKind.VIDEO, Paths.kindOf("movie.mkv", false))
        assertEquals(FileKind.AUDIO, Paths.kindOf("song.flac", false))
        assertEquals(FileKind.TEXT, Paths.kindOf("readme.md", false))
        assertEquals(FileKind.PDF, Paths.kindOf("book.pdf", false))
        assertEquals(FileKind.ARCHIVE, Paths.kindOf("a.tar.gz", false))
        assertEquals(FileKind.APK, Paths.kindOf("app.apk", false))
        assertEquals(FileKind.FILE, Paths.kindOf("data.bin", false))
    }

    @Test
    fun uniqueName_appendsCounter() {
        assertEquals("a.txt", Paths.uniqueName("a.txt", setOf("b.txt")))
        assertEquals("a (1).txt", Paths.uniqueName("a.txt", setOf("a.txt")))
        assertEquals("a (2).txt", Paths.uniqueName("a.txt", setOf("a.txt", "a (1).txt")))
        assertEquals("noext (1)", Paths.uniqueName("noext", setOf("noext")))
    }
}