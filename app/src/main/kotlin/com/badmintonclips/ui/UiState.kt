package com.badmintonclips.ui

import com.badmintonclips.domain.ClipInterval
import com.badmintonclips.domain.ClipProgress
import com.badmintonclips.domain.ExportPlan

sealed interface UiState {
    data object Idle : UiState
    data class Processing(val progress: ClipProgress) : UiState
    data class Result(
        val intervals: List<ClipInterval>,
        val exportPlan: ExportPlan,
        val totalDurationSeconds: Double = 0.0,
        /** 成片在 MediaStore 中的 URI；未导出（无片段）或未保存时为 null。 */
        val outputUri: String? = null,
    ) : UiState
}
