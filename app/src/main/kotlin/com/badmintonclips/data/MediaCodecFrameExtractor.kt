package com.badmintonclips.data

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.Image
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.badmintonclips.domain.ExtractedFrame
import com.badmintonclips.domain.PipelineTuning
import com.badmintonclips.domain.VideoChunk
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * 用 MediaExtractor + MediaCodec 硬解抽帧，替代已下架的 FFmpegKit。
 * 按目标 fps 丢弃中间帧，输出 JPEG 到调用方指定的输出目录。
 * JPEG 压缩与写盘交给独立编码线程池，解码线程只做 YUV→NV21 拷贝，避免硬解空转。
 */
class MediaCodecFrameExtractor(
    private val encodeThreads: Int = PipelineTuning.encodeThreads,
) : FrameExtractorAdapter {
    override fun extract(
        sourcePath: String,
        chunk: VideoChunk,
        fps: Int,
        outputDir: File,
        onFrame: (ExtractedFrame) -> Unit,
    ): List<ExtractedFrame> {
        outputDir.mkdirs()
        val extractor = MediaExtractor()
        val result = mutableListOf<ExtractedFrame>()
        var codec: MediaCodec? = null
        val completion = OrderedFrameCompletion()
        // 背压：慢机型上最多允许少量 NV21 缓冲在途，防止内存堆积。
        val pending = Semaphore(MAX_PENDING_FRAMES)
        val encodeError = AtomicReference<Throwable?>(null)
        val encoder = Executors.newFixedThreadPool(encodeThreads) { runnable ->
            Thread(runnable, "frame-encode").apply { isDaemon = true }
        }

        // 解码线程按帧序号回收已编码完成的帧，保证 onFrame 有序且发生在写盘之后。
        fun drainReady() {
            completion.drainReady().forEach { frame ->
                result.add(frame)
                onFrame(frame)
            }
        }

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
                                val width = image.width
                                val height = image.height
                                // Image 在 releaseOutputBuffer 后失效，必须先拷贝成 NV21。
                                val nv21 = try {
                                    imageToNv21(image)
                                } finally {
                                    image.close()
                                }
                                val index = outputIndex++
                                val jpeg = File(outputDir, "frame_$index.jpg")
                                val timestampSeconds = ptsUs / 1_000_000.0
                                pending.acquire()
                                encoder.execute {
                                    try {
                                        writeJpeg(nv21, width, height, jpeg)
                                        completion.addCompleted(
                                            ExtractedFrame(
                                                index = index,
                                                timestampSeconds = timestampSeconds,
                                                filePath = jpeg.absolutePath,
                                            )
                                        )
                                    } catch (t: Throwable) {
                                        encodeError.compareAndSet(null, t)
                                    } finally {
                                        pending.release()
                                    }
                                }
                                drainReady()
                                encodeError.get()?.let { throw it }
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
            encoder.shutdown()
            if (!encoder.awaitTermination(ENCODE_TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                encoder.shutdownNow()
                encodeError.compareAndSet(null, IllegalStateException("帧编码线程超时"))
            }
            drainReady()
        }
        encodeError.get()?.let { throw it }
        return result
    }

    private fun selectVideoTrack(extractor: MediaExtractor): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("video/")) return i
        }
        error("No video track found")
    }

    private fun imageToNv21(image: Image): ByteArray {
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
        return nv21
    }

    private fun writeJpeg(nv21: ByteArray, width: Int, height: Int, output: File) {
        val jpeg = ByteArrayOutputStream()
        val compressed = YuvImage(nv21, ImageFormat.NV21, width, height, null)
            .compressToJpeg(Rect(0, 0, width, height), 90, jpeg)
        check(compressed) { "Failed to compress frame to JPEG" }
        output.outputStream().use { jpeg.writeTo(it) }
    }

    companion object {
        private const val TIMEOUT_US = 10_000L
        /** 待编码帧上限：与编码线程数一起决定在途 NV21 的内存峰值。 */
        private const val MAX_PENDING_FRAMES = 2
        private const val ENCODE_TIMEOUT_MINUTES = 1L
    }
}
