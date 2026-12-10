package com.badmintonclips.data

import com.badmintonclips.domain.ExtractedFrame

/**
 * 并行 JPEG 编码的完成回收器：编码线程乱序完成时，只按帧序号连续吐出。
 * addCompleted 由编码线程调用，drainReady 由解码线程调用，返回值严格按 index 递增。
 */
internal class OrderedFrameCompletion {
    private val lock = Any()
    private val completed = HashMap<Int, ExtractedFrame>()
    private var nextIndex = 0

    fun addCompleted(frame: ExtractedFrame) {
        synchronized(lock) { completed[frame.index] = frame }
    }

    fun drainReady(): List<ExtractedFrame> = synchronized(lock) {
        val ready = mutableListOf<ExtractedFrame>()
        while (true) {
            val frame = completed.remove(nextIndex) ?: break
            ready.add(frame)
            nextIndex++
        }
        ready
    }
}
