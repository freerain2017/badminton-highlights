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

    /** 前台任务是否在跑；Activity 重建时据此跳过临时文件清场，避免删掉正在写入的帧。 */
    @Volatile
    var jobActive: Boolean = false

    fun updateState(state: UiState) {
        _state.value = state
    }

    companion object {
        val Instance = ClipJobCoordinator()
    }
}
