package com.badmintonclips.data

import android.media.MediaMetadataRetriever
import com.badmintonclips.domain.VideoDurationReader

/** 用 MediaMetadataRetriever 读取本地视频真实时长（毫秒 → 秒）。 */
class MediaMetadataVideoDurationReader : VideoDurationReader {
    override fun durationSeconds(path: String): Double {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: throw IllegalArgumentException("Cannot read duration from video: $path")
            ms / 1000.0
        } finally {
            retriever.release()
        }
    }
}
