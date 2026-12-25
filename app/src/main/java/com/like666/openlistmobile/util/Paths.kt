package com.like666.openlistmobile.util

import android.webkit.MimeTypeMap
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale

enum class FileKind(val emoji: String) {
    FOLDER("📁"), IMAGE("🖼️"), VIDEO("🎬"), AUDIO("🎵"), TEXT("📄"),
    PDF("📕"), ARCHIVE("🗜️"), APK("📦"), FILE("📄")
}

object Paths {

    fun normalize(p: String): String {
        var s = p.trim().replace('\\', '/')
        if (s.isEmpty()) return "/"
        if (!s.startsWith("/")) s = "/$s"
        s = s.replace(Regex("/{2,}"), "/")
        if (s.length > 1) s = s.trimEnd('/')
        return s
    }

    fun join(dir: String, name: String): String {
        val d = normalize(dir)
        return if (d == "/") "/$name" else "$d/$name"
    }

    fun parent(p: String): String {
        val s = normalize(p)
        if (s == "/") return "/"
        val idx = s.lastIndexOf('/')
        return if (idx <= 0) "/" else s.substring(0, idx)
    }

    fun name(p: String): String {
        val s = normalize(p)
        return if (s == "/") "/" else s.substringAfterLast('/')
    }

    fun segments(p: String): List<String> = normalize(p).split('/').filter { it.isNotEmpty() }

    /** Percent-encode every path segment; keeps "/" separators intact. */
    fun encodePath(p: String): String {
        val segs = segments(p)
        if (segs.isEmpty()) return "/"
        return "/" + segs.joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
    }

    fun normalizeServerUrl(raw: String): String {
        var u = raw.trim()
        if (u.isEmpty()) return u
        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) u = "http://$u"
        return u.trimEnd('/')
    }

    fun ext(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    fun kindOf(name: String, isDir: Boolean): FileKind {
        if (isDir) return FileKind.FOLDER
        return when (ext(name)) {
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "heic", "heif", "avif" -> FileKind.IMAGE
            "mp4", "mkv", "webm", "mov", "avi", "m4v", "ts", "flv", "wmv", "3gp", "mpg", "mpeg" -> FileKind.VIDEO
            "mp3", "flac", "wav", "m4a", "aac", "ogg", "opus", "wma" -> FileKind.AUDIO
            "txt", "md", "markdown", "json", "xml", "log", "csv", "yml", "yaml", "ini", "conf",
            "cfg", "toml", "nfo", "srt", "ass", "lrc", "java", "kt", "py", "js", "ts", "html",
            "htm", "css", "sh", "bat", "sql" -> FileKind.TEXT
            "pdf" -> FileKind.PDF
            "zip", "rar", "7z", "tar", "gz", "bz2", "xz" -> FileKind.ARCHIVE
            "apk" -> FileKind.APK
            else -> FileKind.FILE
        }
    }

    fun mimeOf(name: String): String {
        val byExt = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext(name))
        if (!byExt.isNullOrBlank()) return byExt
        return when (kindOf(name, false)) {
            FileKind.IMAGE -> "image/*"
            FileKind.VIDEO -> "video/*"
            FileKind.AUDIO -> "audio/*"
            FileKind.TEXT -> "text/plain"
            FileKind.PDF -> "application/pdf"
            FileKind.ARCHIVE -> "application/zip"
            FileKind.APK -> "application/vnd.android.package-archive"
            else -> "application/octet-stream"
        }
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 0) return "-"
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB", "PB")
        var v = bytes.toDouble() / 1024
        var i = 0
        while (v >= 1024 && i < units.size - 1) {
            v /= 1024
            i++
        }
        return if (v >= 100) String.format(Locale.US, "%.0f %s", v, units[i])
        else String.format(Locale.US, "%.1f %s", v, units[i])
    }

    fun formatTime(iso: String): String {
        if (iso.isBlank()) return ""
        return try {
            // OpenList returns RFC3339 with nanoseconds and offset, e.g. 2026-12-25T11:06:21.682457+08:00
            val cleaned = iso.replace(Regex("\\.\\d+"), "")
            val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
            val d = parser.parse(cleaned) ?: return iso.take(16).replace('T', ' ')
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(d)
        } catch (e: Exception) {
            iso.take(16).replace('T', ' ')
        }
    }

    /** Build a unique file name inside a folder given existing names (for < Android 10 downloads). */
    fun uniqueName(desired: String, existing: Set<String>): String {
        if (desired !in existing) return desired
        val dot = desired.lastIndexOf('.')
        val base = if (dot > 0) desired.substring(0, dot) else desired
        val suffix = if (dot > 0) desired.substring(dot) else ""
        var i = 1
        while (true) {
            val candidate = "$base ($i)$suffix"
            if (candidate !in existing) return candidate
            i++
        }
    }
}