package com.sudumann.sudu.cut.data.media.export

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** A file that now lives in the user's gallery. */
data class SavedMedia(val uri: Uri, val displayName: String, val sizeBytes: Long)

/** Where in the shared storage a finished export goes. */
enum class MediaKind(val publicDirectory: String, val subFolder: String) {
    VIDEO(Environment.DIRECTORY_MOVIES, "SuduCut"),
    IMAGE(Environment.DIRECTORY_PICTURES, "SuduCut"),
}

/**
 * Publishes a finished file to the gallery through scoped storage.
 *
 * Android 10 and newer: MediaStore insert with IS_PENDING, so no half-written file is ever
 * visible, and no permission is needed. Android 8 and 9: the file is written into the public
 * Movies/Pictures folder (needs WRITE_EXTERNAL_STORAGE, which the caller must have asked for)
 * and then handed to the media scanner.
 */
class MediaStoreSaver(context: Context) {

    private val appContext = context.applicationContext

    /** Copies [source] into the gallery as [displayName]. The source file is left in place. */
    suspend fun save(source: File, displayName: String, mimeType: String, kind: MediaKind): SavedMedia =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveScoped(source, displayName, mimeType, kind)
            } else {
                saveLegacy(source, displayName, mimeType, kind)
            }
        }

    private fun saveScoped(source: File, displayName: String, mimeType: String, kind: MediaKind): SavedMedia {
        val resolver = appContext.contentResolver
        val collection = when (kind) {
            MediaKind.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            MediaKind.IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${kind.publicDirectory}/${kind.subFolder}")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: error("MediaStore refused the new file")
        try {
            resolver.openOutputStream(uri, "w")?.use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
            } ?: error("Could not open the gallery file for writing")
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (failure: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw failure
        }
        return SavedMedia(uri, displayName, source.length())
    }

    private suspend fun saveLegacy(source: File, displayName: String, mimeType: String, kind: MediaKind): SavedMedia {
        @Suppress("DEPRECATION")
        val folder = File(Environment.getExternalStoragePublicDirectory(kind.publicDirectory), kind.subFolder)
        check(folder.exists() || folder.mkdirs()) { "Could not create ${folder.path}" }
        val target = uniqueFile(folder, displayName)
        source.copyTo(target, overwrite = false)
        val uri = scan(target, mimeType) ?: Uri.fromFile(target)
        return SavedMedia(uri, target.name, target.length())
    }

    private fun uniqueFile(folder: File, name: String): File {
        var candidate = File(folder, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = File(folder, "$stem-$counter$extension")
            counter++
        }
        return candidate
    }

    private suspend fun scan(file: File, mimeType: String): Uri? =
        suspendCancellableCoroutine { continuation ->
            MediaScannerConnection.scanFile(appContext, arrayOf(file.absolutePath), arrayOf(mimeType)) { _, uri ->
                if (continuation.isActive) continuation.resume(uri)
            }
        }
}
