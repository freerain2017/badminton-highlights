package com.badmintonclips.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.badmintonclips.domain.ExportPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * 用 Media3 Transformer 一次导出多个裁剪片段（转封装优先，不重编码）。
 * 依赖真实 Media3 运行时，集成测试覆盖。
 */
@UnstableApi
class Media3VideoExporter(private val context: Context) {

    suspend fun export(
        sourcePath: String,
        plan: ExportPlan,
        outputPath: String,
        onProgress: (Int) -> Unit,
    ): Boolean = withContext(Dispatchers.Main) { suspendCancellableCoroutine { cont ->
        val items = plan.clips.map { clip ->
            EditedMediaItem.Builder(
                MediaItem.Builder()
                    .setUri(File(sourcePath).toURI().toString())
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(clip.startMs)
                            .setEndPositionMs(clip.endMs)
                            .build()
                    )
                    .build()
            ).build()
        }

        val sequence = EditedMediaItemSequence.Builder(items).build()
        val composition = Composition.Builder(sequence).build()

        // Transformer 只提供轮询式进度，不轮询时导出步骤会一直停在 0。
        val handler = Handler(Looper.getMainLooper())
        val progressHolder = ProgressHolder()
        var lastPercent = -1
        lateinit var transformer: Transformer
        val pollProgress = object : Runnable {
            override fun run() {
                if (!cont.isActive) return
                if (transformer.getProgress(progressHolder) == Transformer.PROGRESS_STATE_AVAILABLE &&
                    progressHolder.progress != lastPercent
                ) {
                    lastPercent = progressHolder.progress
                    onProgress(progressHolder.progress)
                }
                handler.postDelayed(this, PROGRESS_POLL_INTERVAL_MS)
            }
        }

        transformer = Transformer.Builder(context)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: androidx.media3.transformer.ExportResult) {
                    handler.removeCallbacks(pollProgress)
                    onProgress(100)
                    if (cont.isActive) cont.resume(true)
                }

                override fun onError(composition: Composition, exportResult: androidx.media3.transformer.ExportResult, exportException: ExportException) {
                    handler.removeCallbacks(pollProgress)
                    if (cont.isActive) cont.resume(false)
                }
            })
            .build()

        transformer.start(composition, outputPath)
        handler.post(pollProgress)
        cont.invokeOnCancellation {
            handler.removeCallbacks(pollProgress)
            transformer.cancel()
        }
    } }

    private companion object {
        /** 进度轮询间隔：与 UI 刷新节奏匹配，避免过度唤醒主线程。 */
        const val PROGRESS_POLL_INTERVAL_MS = 500L
    }
}
