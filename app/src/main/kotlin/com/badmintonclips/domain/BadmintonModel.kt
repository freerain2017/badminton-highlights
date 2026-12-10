// SPDX-License-Identifier: AGPL-3.0
// 修改自 hhoao/huji（AGPL-3.0），2026-12 移植为 Android/Kotlin。见根目录 NOTICE。
package com.badmintonclips.domain

/** 单打/双打模型映射，与 application.yml 的 singles/doubles 配置对应。 */
object BadmintonModel {
    private const val ROOT = "ncnn/badminton"

    fun assetPath(matchType: MatchType, fileName: String): String =
        "$ROOT/${matchType.dirName}/$fileName"

    fun nameFor(matchType: MatchType): String = "badminton_${matchType.dirName}"

    private val MatchType.dirName: String
        get() = when (this) {
            MatchType.SINGLES -> "singles"
            MatchType.DOUBLES -> "doubles"
        }
}
