package com.badmintonclips.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.badmintonclips.domain.VideoInfo
import com.badmintonclips.domain.VideoInfoReader
import java.io.File

/**
 * 用 MediaMetadataRetriever 读取视频基本信息。
 * [source] 支持本地文件绝对路径与 content:// URI（SAF 选视频直接可用，无需先拷贝）。
 */
class MediaMetadataVideoInfoReader(private val context: Context) : VideoInfoReader {

    override fun read(source: String): VideoInfo {
        val retriever = MediaMetadataRetriever()
        try {
            if (isUri(source)) {
                retriever.setDataSource(context, Uri.parse(source))
            } else {
                retriever.setDataSource(source)
            }
            val durationMs = retriever.longOrNull(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?: throw IllegalArgumentException("Cannot read duration from video: $source")
            val width = retriever.intOrNull(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) ?: 0
            val height = retriever.intOrNull(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT) ?: 0
            if (width <= 0 || height <= 0) {
                throw IllegalArgumentException("Cannot read resolution from video: $source")
            }
            val rotation = retriever.intOrNull(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) ?: 0
            val bitrate = retriever.longOrNull(MediaMetadataRetriever.METADATA_KEY_BITRATE)
            val frameRate = retriever
                .longOrNull(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
                ?.takeIf { it > 0L && durationMs > 0L }
                ?.let { it * 1000.0 / durationMs }

            val (displayName, sizeBytes) = resolveNameAndSize(source)

            return VideoInfo(
                displayName = displayName,
                durationSeconds = durationMs / 1000.0,
                width = width,
                height = height,
                rotationDegrees = rotation,
                frameRate = frameRate,
                bitrate = bitrate?.takeIf { it > 0L },
                sizeBytes = sizeBytes?.takeIf { it > 0L },
            )
        } finally {
            retriever.release()
        }
    }

    private fun isUri(source: String): Boolean =
        source.startsWith("content://") || source.startsWith("file://")

    private fun resolveNameAndSize(source: String): Pair<String, Long?> {
        if (isUri(source)) {
            val uri = Uri.parse(source)
            if (uri.scheme == "content") {
                val fromResolver = runCatching {
                    context.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        if (!cursor.moveToFirst()) return@use null
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                        val name = if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                            cursor.getString(nameIndex)
                        } else {
                            null
                        }
                        val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                            cursor.getLong(sizeIndex)
                        } else {
                            null
                        }
                        name to size
                    }
                }.getOrNull()
                if (fromResolver != null) {
                    val fallbackName = fromResolver.first ?: uri.lastPathSegment ?: "未命名视频"
                    return fallbackName to fromResolver.second
                }
            }
            val path = uri.path
            if (path != null) {
                val file = File(path)
                return file.name to file.length().takeIf { it > 0L }
            }
            return (uri.lastPathSegment ?: "未命名视频") to null
        }
        val file = File(source)
        return file.name to file.length().takeIf { it > 0L }
    }

    private fun MediaMetadataRetriever.longOrNull(key: Int): Long? =
        extractMetadata(key)?.toLongOrNull()

    private fun MediaMetadataRetriever.intOrNull(key: Int): Int? =
        extractMetadata(key)?.toIntOrNull()
}
