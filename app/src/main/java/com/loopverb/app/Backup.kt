package com.loopverb.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Whole library in one zip in Downloads/Loopverb: the database (songs, effects, cuts, lyrics, playlists, presets),
 * the audio files, covers and settings. Restore replaces everything and restarts the app. Call off the main thread.
 */
object Backup {
    private const val MARKER = "loopverb-backup.txt"
    private val folders = listOf("audio", "covers")

    /** Returns where it was saved. */
    fun export(c: Context): String {
        LoopverbDb.get(c).checkpoint() // fold the write-ahead log into the main file first
        val name = "Loopverb-backup-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(Date()) + ".zip"
        val tmp = File(c.cacheDir, name)
        try {
            ZipOutputStream(tmp.outputStream().buffered()).use { zip ->
                zip.setLevel(Deflater.NO_COMPRESSION) // audio is already compressed; storing is much faster
                fun put(entry: String, file: File) {
                    if (!file.isFile) return
                    zip.putNextEntry(ZipEntry(entry)); file.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
                }
                zip.putNextEntry(ZipEntry(MARKER)); zip.write("Loopverb backup v1\n".toByteArray()); zip.closeEntry()
                put("loopverb.db", c.getDatabasePath("loopverb.db"))
                put("settings.xml", File(c.applicationInfo.dataDir, "shared_prefs/settings.xml"))
                for (folder in folders) File(c.filesDir, folder).listFiles()?.forEach { put("$folder/${it.name}", it) }
            }
            return saveToDownloads(c, tmp, name)
        } finally {
            tmp.delete()
        }
    }

    /** Checks [uri] is a Loopverb backup, then replaces the library with it. The caller restarts the app. */
    fun restore(c: Context, uri: Uri) {
        val staging = File(c.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        var marker = false
        c.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val n = e.name
                    // Only our own names: no "..", no absolute paths (zip-slip safe).
                    val ok = n == MARKER || n == "loopverb.db" || n == "settings.xml" ||
                        folders.any { n.startsWith("$it/") && !n.removePrefix("$it/").contains('/') && !n.contains("..") }
                    if (!ok || e.isDirectory) continue
                    if (n == MARKER) marker = true
                    File(staging, n).apply { parentFile?.mkdirs() }.outputStream().use { zip.copyTo(it) }
                }
            }
        } ?: throw IOException("Couldn't open that file")
        if (!marker || !File(staging, "loopverb.db").isFile) { staging.deleteRecursively(); throw IOException("That isn't a Loopverb backup") }

        LoopverbDb.closeForRestore()
        val dbFile = c.getDatabasePath("loopverb.db")
        listOf("", "-wal", "-shm").forEach { File(dbFile.path + it).delete() }
        File(staging, "loopverb.db").copyTo(dbFile, overwrite = true)
        for (folder in folders) {
            val dest = File(c.filesDir, folder).apply { deleteRecursively(); mkdirs() }
            File(staging, folder).listFiles()?.forEach { it.copyTo(File(dest, it.name), overwrite = true) }
        }
        File(staging, "settings.xml").takeIf { it.isFile }?.copyTo(File(c.applicationInfo.dataDir, "shared_prefs/settings.xml"), overwrite = true)
        staging.deleteRecursively()
    }

    /** Copies [file] into Downloads/Loopverb (MediaStore, no permission). Returns a readable location. */
    fun saveToDownloads(c: Context, file: File, name: String, mime: String = "application/zip"): String {
        if (Build.VERSION.SDK_INT < 29) {
            // shortcut: Android 8–9 would need a storage permission; use the app's own Downloads folder there.
            val dest = File(c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), name)
            file.copyTo(dest, overwrite = true)
            return dest.absolutePath
        }
        val resolver = c.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Loopverb")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Couldn't create the file in Downloads")
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } ?: throw IOException("Couldn't write to Downloads")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null); throw e
        }
        return "Downloads/Loopverb/$name"
    }
}
