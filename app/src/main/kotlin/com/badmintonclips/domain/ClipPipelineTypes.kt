package com.badmintonclips.domain

data class ExtractedFrame(
    val index: Int,
    val timestampSeconds: Double,
    val filePath: String,
)

interface FrameExtractor {
    fun extract(chunk: VideoChunk, fps: Int): List<ExtractedFrame>
}

interface PredictionClassifier {
    fun classify(imagePath: String): ActionType
}

data class ClipConfig(
    val matchType: MatchType = MatchType.SINGLES,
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
    data class Extracting(val chunk: Int, val total: Int) : ClipProgress
    data class Inferencing(val chunk: Int, val total: Int, val frame: Int) : ClipProgress
    data object Detecting : ClipProgress
    data class Done(val predictionCount: Int) : ClipProgress
    data class Failed(val reason: String) : ClipProgress
    data object Canceled : ClipProgress
}
