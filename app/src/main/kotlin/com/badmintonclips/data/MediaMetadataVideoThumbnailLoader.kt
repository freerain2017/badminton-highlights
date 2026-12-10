package com.badmintonclips.data

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri

/**
 * 用 MediaMetadataRetriever 取视频封面帧。
 * 优先取 1 秒处的帧（避开常见的黑场首帧），失败则回落到首帧；按 [maxWidth] 等比缩小。
 */
class MediaMetadataVideoThumbnailLoader(private val context: Context) {

    fun load(source: String, maxWidth: Int = DEFAULT_MAX_WIDTH): Bitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            if (source.startsWith("content://") || source.startsWith("file://")) {
                retriever.setDataSource(context, Uri.parse(source))
            } else {
                retriever.setDataSource(source)
            }
            val frame = retriever.getFrameAtTime(SECOND_IN_US, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return null
            return scaleDown(frame, maxWidth)
        } catch (e: Exception) {
            return null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun scaleDown(bitmap: Bitmap, maxWidth: Int): Bitmap {
        if (maxWidth <= 0 || bitmap.width <= maxWidth) return bitmap
        val ratio = maxWidth.toDouble() / bitmap.width
        val targetHeight = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, maxWidth, targetHeight, true)
    }

    companion object {
        const val DEFAULT_MAX_WIDTH = 640
        private const val SECOND_IN_US = 1_000_000L
    }
}
