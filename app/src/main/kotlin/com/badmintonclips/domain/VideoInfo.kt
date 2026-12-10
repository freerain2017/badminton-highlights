package com.badmintonclips.domain

/**
 * 视频基本信息：时长、分辨率、旋转角及可选的帧率/码率/文件大小。
 * 领域层纯数据，不依赖 Android API；真实读取在 data 层。
 */
data class VideoInfo(
    val displayName: String,
    val durationSeconds: Double,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int = 0,
    val frameRate: Double? = null,
    val bitrate: Long? = null,
    val sizeBytes: Long? = null,
) {
    /** 旋转 90/270 度时实际显示宽高互换；180/360 度不变。 */
    private val swapsAxes: Boolean
        get() {
            val normalized = ((rotationDegrees % 360) + 360) % 360
            return normalized == 90 || normalized == 270
        }

    val displayWidth: Int get() = if (swapsAxes) height else width

    val displayHeight: Int get() = if (swapsAxes) width else height

    val isPortrait: Boolean get() = displayHeight > displayWidth
}

/** 读取视频基本信息。领域层只依赖接口，真实实现在 data 层。 */
fun interface VideoInfoReader {
    /** [source] 可以是本地文件绝对路径，也可以是 content:// URI 字符串。 */
    fun read(source: String): VideoInfo
}
