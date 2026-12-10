package com.badmintonclips.worker

import com.badmintonclips.ui.StepMemory
import com.badmintonclips.ui.UiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 进程级共享状态：Activity 设置 runner，Service 取出并在自己的作用域执行；
 * UI 通过 state 观察进度与结果，不依赖 Activity 存活。
 */
class ClipJobCoordinator {
    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _stepMemory = MutableStateFlow(StepMemory())

    /** 步骤条累计进度：界面切换或 Activity 重建后仍能续上，不会退回 0。 */
    val stepMemory: StateFlow<StepMemory> = _stepMemory.asStateFlow()

    var runner: JobRunner? = null

    /** 前台任务是否在跑；Activity 重建时据此跳过临时文件清场，避免删掉正在写入的帧。 */
    @Volatile
    var jobActive: Boolean = false

    fun updateState(state: UiState) {
        _state.value = state
        // 进度上报可能非常密集，累计逻辑放在这里而非 Compose 组合内，
        // 既不依赖页面是否可见，也不会因重组跳过峰值。
        (state as? UiState.Processing)?.let { processing ->
            _stepMemory.update { it.observe(processing.progress) }
        }
    }

    /** 新任务开始时清空步骤累计，避免把上一趟的帧数带入本次。 */
    fun resetStepMemory() {
        _stepMemory.value = StepMemory()
    }

    companion object {
        val Instance = ClipJobCoordinator()
    }
}
