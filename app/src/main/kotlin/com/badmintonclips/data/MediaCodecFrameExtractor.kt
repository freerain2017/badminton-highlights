package com.badmintonclips.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteBuffer

/**
 * 用 MediaExtractor + MediaCodec 硬解抽帧，替代已下架的 FFmpegKit。
 * 按目标 fps 丢弃中间帧，输出 JPEG 到调用方指定的输出目录。
 */
class MediaCodecFrameExtractor : FrameExtractorAdapter {
    override fun extract(
        sourcePath: String,
        chunk: com.badmintonclips.domain.VideoChunk,
        fps: Int,
        outputDir: File,
    ): List<com.badmintonclips.domain.ExtractedFrame> {
        outputDir.mkdirs()
        val extractor = MediaExtractor()
        val result = mutableListOf<com.badmintonclips.domain.ExtractedFrame>()
        var codec: MediaCodec? = null

        try {
            extractor.setDataSource(sourcePath)
            val trackIndex = selectVideoTrack(extractor)
            extractor.selectTrack(trackIndex)
            val format = extractor.getTrackFormat(trackIndex)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val frameIntervalUs = 1_000_000L / fps
            val chunkStartUs = (chunk.startSeconds * 1_000_000).toLong()
            val chunkEndUs = (chunk.endSeconds * 1_000_000).toLong()
            var nextTargetUs = chunkStartUs
            var outputIndex = 0

            extractor.seekTo(chunkStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            while (true) {
                val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                if (inputIndex >= 0) {
                    val inputBuffer = codec.getInputBuffer(inputIndex) ?: ByteBuffer.allocate(0)
                    inputBuffer.clear()
                    val sampleSize = extractor.readSampleData(inputBuffer, 0)
                    if (sampleSize < 0 || extractor.sampleTime > chunkEndUs) {
                        codec.queueInputBuffer(
                            inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                        )
                    } else {
                        codec.queueInputBuffer(inputIndex, 0, sampleSize, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }

                when (val status = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> {
                        if (status < 0) continue
                        val ptsUs = bufferInfo.presentationTimeUs
                        val isEos = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        if (isEos) break

                        if (ptsUs >= nextTargetUs && ptsUs < chunkEndUs) {
                            val image = codec.getOutputImage(status)
                            if (image != null) {
                                val jpeg = File(outputDir, "frame_${result.size}.jpg")
                                imageToJpeg(image, jpeg)
                                result.add(
                                    com.badmintonclips.domain.ExtractedFrame(
                                        index = outputIndex++,
                                        timestampSeconds = ptsUs / 1_000_000.0,
                                        filePath = jpeg.absolutePath,
                                    )
                                )
                                image.close()
                            }
                            nextTargetUs += frameIntervalUs
                        }
                        codec.releaseOutputBuffer(status, false)
                    }
                }
            }
        } finally {
            codec?.stop()
            codec?.release()
            extractor.release()
        }
        return result
    }

    private fun selectVideoTrack(extractor: MediaExtractor): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("video/")) return i
        }
        error("No video track found")
    }

    private fun imageToJpeg(image: android.media.Image, output: File) {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
        output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()
    }

    companion object {
        private const val TIMEOUT_US = 10_000L
    }
}
