// SPDX-License-Identifier: AGPL-3.0
// 修改自 hhoao/huji（AGPL-3.0），2026-12 移植为 Android/Kotlin。见根目录 NOTICE。
package com.badmintonclips.domain

/**
 * 与 ncnn 羽毛球模型 metadata.yaml 对齐的 3 类定义：pickball / playball / transition。
 * 已移除羽毛球场景不参与的 FIRE_BALL 与 PLAYBACK。
 * value 沿用原编号，与 Python 参考实现中同名类别的数值保持一致（1/2/3）；
 * 它们不等于模型输出下标，禁止用下标直转本枚举。
 */
enum class ActionType(val value: Int) {
    PLAY_BALL(1),
    PICK_BALL(2),
    TRANSITION(3),
}

data class PredictedFrameInfo(
    val actionType: ActionType,
    val seconds: Double,
)

data class SegmentInfo(
    val actionType: ActionType,
    val startSeconds: Double,
    val endSeconds: Double,
)
