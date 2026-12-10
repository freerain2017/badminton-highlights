package com.badmintonclips.data

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.ByteArrayOutputStream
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
        onFrame: (com.badmintonclips.domain.ExtractedFrame) -> Unit,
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
                                try {
                                    val jpeg = File(outputDir, "frame_${result.size}.jpg")
                                    imageToJpeg(image, jpeg)
                                    val frame = com.badmintonclips.domain.ExtractedFrame(
                                        index = outputIndex++,
                                        timestampSeconds = ptsUs / 1_000_000.0,
                                        filePath = jpeg.absolutePath,
                                    )
                                    result.add(frame)
                                    // 写盘完成后回调，上层据此实时累计全局帧号。
                                    onFrame(frame)
                                } finally {
                                    image.close()
                                }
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
        val width = image.width
        val height = image.height
        val nv21 = ByteArray(width * height * 3 / 2)
        val y = image.planes[0]
        if (y.pixelStride == 1) {
            // 按行批量拷贝，避免 1080p 每帧数百万次逐像素 ByteBuffer.get。
            for (row in 0 until height) {
                y.buffer.position(row * y.rowStride)
                y.buffer.get(nv21, row * width, width)
            }
        } else {
            for (row in 0 until height) {
                for (col in 0 until width) {
                    nv21[row * width + col] = y.buffer.get(row * y.rowStride + col * y.pixelStride)
                }
            }
        }

        val u = image.planes[1]
        val v = image.planes[2]
        val chromaOffset = width * height
        val chromaRows = height / 2
        if (u.pixelStride == 1 && v.pixelStride == 1) {
            // 平面布局：U/V 各自连续，按行批量读取后再交错成 NV21。
            val uRow = ByteArray(width / 2)
            val vRow = ByteArray(width / 2)
            for (row in 0 until chromaRows) {
                u.buffer.position(row * u.rowStride)
                u.buffer.get(uRow, 0, width / 2)
                v.buffer.position(row * v.rowStride)
                v.buffer.get(vRow, 0, width / 2)
                var dest = chromaOffset + row * width
                for (col in 0 until width / 2) {
                    nv21[dest++] = vRow[col]
                    nv21[dest++] = uRow[col]
                }
            }
        } else {
            // 半平面布局的交错顺序由实现决定，逐像素按 plane 取值保证 V/U 配对正确。
            for (row in 0 until chromaRows) {
                for (col in 0 until width / 2) {
                    val index = chromaOffset + row * width + col * 2
                    nv21[index] = v.buffer.get(row * v.rowStride + col * v.pixelStride)
                    nv21[index + 1] = u.buffer.get(row * u.rowStride + col * u.pixelStride)
                }
            }
        }

        val jpeg = ByteArrayOutputStream()
        val compressed = YuvImage(nv21, ImageFormat.NV21, width, height, null)
            .compressToJpeg(Rect(0, 0, width, height), 90, jpeg)
        check(compressed) { "Failed to compress frame to JPEG" }
        output.outputStream().use { jpeg.writeTo(it) }
    }

    companion object {
        private const val TIMEOUT_US = 10_000L
    }
}
