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
    ) : UiState
}
