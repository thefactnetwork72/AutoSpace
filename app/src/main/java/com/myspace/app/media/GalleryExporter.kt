package com.myspace.app.media

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import android.content.ContentUris
import android.os.Build
import java.io.File

object GalleryExporter {
    fun deleteByDisplayName(context: Context, displayName: String) {
        val projection = arrayOf(MediaStore.Video.Media._ID)
        context.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            "${MediaStore.Video.Media.DISPLAY_NAME} = ?",
            arrayOf(displayName),
            null
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            while (cursor.moveToNext()) {
                val itemUri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(idColumn))
                context.contentResolver.delete(itemUri, null, null)
            }
        }
    }

    fun publish(context: Context, source: File): String? {
        require(source.isFile && source.length() > 0L) {
            "Rendered video is missing or empty. Render the video again before saving."
        }
        val expectedBytes = source.length()
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, source.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/My Space")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            val copiedBytes = context.contentResolver.openOutputStream(uri)?.use { output ->
                source.inputStream().use { input ->
                    input.copyTo(output).also { output.flush() }
                }
            } ?: throw IllegalStateException("Unable to open the gallery video file.")
            check(copiedBytes == expectedBytes) {
                "Gallery export was incomplete ($copiedBytes of $expectedBytes bytes). Check storage and try again."
            }
            if (Build.VERSION.SDK_INT >= 29) {
                val ready = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                val updatedRows = context.contentResolver.update(uri, ready, null, null)
                check(updatedRows > 0) { "Gallery could not publish the exported video." }
            }
            uri.toString()
        } catch (error: Exception) {
            context.contentResolver.delete(uri, null, null)
            throw error
        }
    }
}
