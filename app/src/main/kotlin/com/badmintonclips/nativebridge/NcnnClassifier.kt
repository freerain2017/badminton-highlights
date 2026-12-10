// SPDX-License-Identifier: AGPL-3.0
// 修改自 hhoao/huji（AGPL-3.0），2026-12 移植为 Android/Kotlin。见根目录 NOTICE。
package com.badmintonclips.nativebridge

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.badmintonclips.domain.ActionLabelMapping
import com.badmintonclips.domain.ActionType
import com.badmintonclips.domain.PipelineTuning

/**
 * ncnn 分类器的 Kotlin 包装。JNI 层加载真实 so 与模型文件。
 * 类别映射沿用 metadata.yaml 的 names 字符串，禁止用下标直转 ActionType。
 */
class NcnnClassifier(context: Context) : AutoCloseable {

    init {
        System.loadLibrary("ncnn")
        System.loadLibrary("ncnn_bridge")
    }

    private var nativeHandle: Long = 0L
    private val appContext = context.applicationContext

    fun loadModel(
        paramPath: String,
        binPath: String,
        names: Map<Int, String>,
        numThreads: Int = PipelineTuning.inferenceThreads(),
    ) {
        // 切换模型时先释放旧的 native 资源，避免泄漏
        close()
        nativeHandle = nativeCreate(paramPath, binPath, numThreads)
        require(nativeHandle != 0L) { "Failed to load ncnn model" }
        this.labels = names
    }

    private var labels: Map<Int, String> = emptyMap()

    fun predict(imagePath: String): FloatArray {
        val bitmap = BitmapFactory.decodeFile(imagePath)
            ?: throw IllegalArgumentException("Cannot decode image: $imagePath")
        return predict(bitmap)
    }

    fun predict(bitmap: Bitmap): FloatArray {
        require(nativeHandle != 0L) { "Model not loaded" }
        return nativePredictBitmap(nativeHandle, bitmap, 640)
    }

    /** 推理单张图片，按 metadata names 映射为 ActionType（禁止下标直转）。 */
    fun resolveAction(imagePath: String): ActionType {
        val probabilities = predict(imagePath)
        val index = probabilities.indices.maxByOrNull { probabilities[it] }
            ?: throw IllegalStateException("Empty model output")
        return ActionLabelMapping.resolve(index, labels)
    }

    fun resolveLabel(index: Int, names: Map<Int, String>): String {
        return when (names[index]) {
            "pickball", "pick_ball" -> "PICK_BALL"
            "playball", "play_ball" -> "PLAY_BALL"
            "transition" -> "TRANSITION"
            else -> throw IllegalArgumentException("Unknown label for index $index: ${names[index]}")
        }
    }

    override fun close() {
        if (nativeHandle != 0L) {
            nativeRelease(nativeHandle)
            nativeHandle = 0L
        }
    }

    private external fun nativeCreate(paramPath: String, binPath: String, numThreads: Int): Long
    private external fun nativePredictBitmap(handle: Long, bitmap: Bitmap, size: Int): FloatArray
    private external fun nativeRelease(handle: Long)
}
