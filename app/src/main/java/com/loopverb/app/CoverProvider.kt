package com.loopverb.app

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Serves song covers as content://<applicationId>.covers/<file> so Android Auto (a separate app) can show them.
 * Read-only, and only files directly inside filesDir/covers: nothing else of the app is reachable.
 */
class CoverProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("read-only")
        val f = coverFile(File(context!!.filesDir, "covers"), uri.lastPathSegment) ?: throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = "image/*"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?) = null
    override fun insert(uri: Uri, values: ContentValues?) = throw UnsupportedOperationException()
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = throw UnsupportedOperationException()
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = throw UnsupportedOperationException()

    companion object {
        /** "<applicationId>.covers" (set at app start), so a test build with another ID can sit next to the real app. */
        var authority = "com.loopverb.app.covers"
        fun uri(coverPath: String): Uri = Uri.Builder().scheme("content").authority(authority).appendPath(File(coverPath).name).build()

        /** The cover file for [name], only if it's a plain file directly inside [dir] (no "..", no sub-folders). */
        fun coverFile(dir: File, name: String?): File? {
            if (name.isNullOrBlank()) return null
            val d = dir.canonicalFile
            val f = File(d, name).canonicalFile
            return f.takeIf { it.parentFile == d && it.isFile }
        }
    }
}
