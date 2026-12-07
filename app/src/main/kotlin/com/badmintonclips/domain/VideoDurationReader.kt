package com.badmintonclips.domain

/** 读取视频时长（秒）。领域层只依赖接口，真实实现在 data 层。 */
fun interface VideoDurationReader {
    fun durationSeconds(path: String): Double
}
