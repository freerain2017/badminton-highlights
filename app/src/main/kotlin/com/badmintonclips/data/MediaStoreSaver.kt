package com.badmintonclips.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore

/** 把导出的视频保存到 MediaStore，Android 10+ 无需存储权限。 */
class MediaStoreSaver(private val context: Context) {
    fun save(displayName: String, localPath: String): String? {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null

        java.io.File(localPath).inputStream().use { input ->
            context.contentResolver.openOutputStream(uri)?.use { output -> input.copyTo(output) }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
        }
        return uri.toString()
    }
}
