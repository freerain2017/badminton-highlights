package com.badmintonclips.domain

data class ExtractedFrame(
    val index: Int,
    val timestampSeconds: Double,
    val filePath: String,
)

interface FrameExtractor {
    /**
     * 抽帧并逐帧回调。回调在帧写入磁盘后触发，供上层实时累计全局帧号；
     * 返回列表保留原契约，便于断点续跑与缓存。
     */
    fun extract(
        chunk: VideoChunk,
        fps: Int,
        onFrame: (ExtractedFrame) -> Unit = {},
    ): List<ExtractedFrame>
}

interface PredictionClassifier {
    fun classify(imagePath: String): ActionType
}

data class ClipConfig(
    val matchType: MatchType = MatchType.DOUBLES,
    val fps: Int = 6,
    val removeReplay: Boolean = false,
    val reserveHeaderSeconds: Double = 1.0,
    val reserveTailSeconds: Double = 1.0,
    val minimumDurationSingleRound: Double = 2.0,
    val minimumDurationGreatBall: Double = 10.0,
    val greatBallEditing: Boolean = false,
)

enum class MatchType { SINGLES, DOUBLES }

sealed interface ClipProgress {
    data object Idle : ClipProgress

    /** currentFrame 为全局累计已抽帧数，totalFrames 为全片应抽帧总数。 */
    data class Extracting(
        val chunk: Int,
        val total: Int,
        val currentFrame: Int = 0,
        val totalFrames: Int = 0,
    ) : ClipProgress

    /** frame 保留块内索引兼容旧调用；currentFrame 为全局累计已识别帧数。 */
    data class Inferencing(
        val chunk: Int,
        val total: Int,
        val frame: Int = 0,
        val currentFrame: Int = 0,
        val totalFrames: Int = 0,
    ) : ClipProgress

    /** 检测回合：输入是每帧一个预测点，totalFrames 即预测点数，瞬时完成。 */
    data class Detecting(val totalFrames: Int = 0) : ClipProgress

    /** 导出成片：totalFrames 为保留片段折算帧数，currentFrame 由导出进度换算。 */
    data class Exporting(
        val currentFrame: Int = 0,
        val totalFrames: Int = 0,
    ) : ClipProgress

    data class Done(val predictionCount: Int) : ClipProgress
    data class Failed(val reason: String) : ClipProgress
    data object Canceled : ClipProgress
}
