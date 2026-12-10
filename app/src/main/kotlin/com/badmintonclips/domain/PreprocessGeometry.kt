// SPDX-License-Identifier: AGPL-3.0
// 修改自 hhoao/huji（AGPL-3.0），2026-12 移植为 Android/Kotlin。见根目录 NOTICE。
package com.badmintonclips.domain

/**
 * 复刻 large_model_service.py: preprocess_image 的几何计算：
 * Resize(短边=size, 长边 int 截断) → CenterCrop(size)。
 */
data class PreprocessGeometry(
    val resizedWidth: Int,
    val resizedHeight: Int,
    val cropX: Int,
    val cropY: Int,
) {
    companion object {
        fun compute(width: Int, height: Int, size: Int = 640): PreprocessGeometry {
            val resizedWidth: Int
            val resizedHeight: Int
            if (width < height) {
                resizedWidth = size
                resizedHeight = (size * height.toDouble() / width).toInt()
            } else {
                resizedWidth = (size * width.toDouble() / height).toInt()
                resizedHeight = size
            }
            return PreprocessGeometry(
                resizedWidth = resizedWidth,
                resizedHeight = resizedHeight,
                cropX = (resizedWidth - size) / 2,
                cropY = (resizedHeight - size) / 2,
            )
        }
    }
}
