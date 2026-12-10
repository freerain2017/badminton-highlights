// SPDX-License-Identifier: AGPL-3.0
// 修改自 hhoao/huji（AGPL-3.0），2026-12 移植为 Android/Kotlin。见根目录 NOTICE。
package com.badmintonclips.domain

/**
 * 把 ncnn 输出的类别下标，经 metadata.yaml 的 names 字符串映射为 ActionType。
 *
 * 羽毛球模型 names: {0: pickball, 1: playball, 2: transition}
 * 若直接用下标转 ActionType，index 0 会被错判（模型现无 FIRE_BALL，实际是 PICK_BALL）。
 * 仅接受这 3 个类别的别名；fireball / playback 等已移除标签会被拒绝。
 */
object ActionLabelMapping {

    private val aliases = mapOf(
        "play_ball" to ActionType.PLAY_BALL,
        "playball" to ActionType.PLAY_BALL,
        "pick_ball" to ActionType.PICK_BALL,
        "pickball" to ActionType.PICK_BALL,
        "transition" to ActionType.TRANSITION,
    )

    fun resolve(index: Int, names: Map<Int, String>): ActionType {
        val label = names[index]
            ?: throw IllegalArgumentException(
                "Model output index $index not found in metadata names (known: ${names.values.joinToString()})"
            )
        return aliases[label]
            ?: throw IllegalArgumentException("Unknown action label from metadata: $label")
    }
}
