package com.badmintonclips.ui

import com.badmintonclips.domain.VideoInfo
import java.util.Locale

/** 视频信息卡片的格式化纯逻辑，可在 JVM 上测试。 */
object VideoInfoFormat {
    private const val UNKNOWN = "—"

    /** 秒 → mm:ss，超过一小时用 h:mm:ss。 */
    fun duration(seconds: Double): String {
        val total = seconds.toInt().coerceAtLeast(0)
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val secs = total % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, secs)
        }
    }

    /** 按显示宽高（考虑旋转）输出分辨率。 */
    fun resolution(info: VideoInfo): String = "${info.displayWidth}×${info.displayHeight}"

    fun frameRate(fps: Double?): String =
        if (fps == null || fps <= 0.0) UNKNOWN else String.format(Locale.US, "%.0f fps", fps)

    fun bitrate(bitsPerSecond: Long?): String {
        if (bitsPerSecond == null || bitsPerSecond <= 0L) return UNKNOWN
        val mbps = bitsPerSecond / 1_000_000.0
        return if (mbps >= 1.0) {
            String.format(Locale.US, "%.1f Mbps", mbps)
        } else {
            String.format(Locale.US, "%.0f Kbps", bitsPerSecond / 1_000.0)
        }
    }

    fun size(bytes: Long?): String {
        if (bytes == null || bytes <= 0L) return UNKNOWN
        val kb = 1024.0
        val mb = kb * 1024
        val gb = mb * 1024
        return when {
            bytes >= gb -> String.format(Locale.US, "%.1f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            else -> String.format(Locale.US, "%.1f KB", bytes / kb)
        }
    }
}
