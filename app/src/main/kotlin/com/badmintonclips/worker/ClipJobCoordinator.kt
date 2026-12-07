package com.badmintonclips.worker

import com.badmintonclips.ui.UiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 进程级共享状态：Activity 设置 runner，Service 取出并在自己的作用域执行；
 * UI 通过 state 观察进度与结果，不依赖 Activity 存活。
 */
class ClipJobCoordinator {
    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state: StateFlow<UiState> = _state.asStateFlow()

    var runner: JobRunner? = null

    fun updateState(state: UiState) {
        _state.value = state
    }

    companion object {
        val Instance = ClipJobCoordinator()
    }
}
