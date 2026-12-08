package com.badmintonclips.domain

/**
 * 流水线临时文件清理契约。文件路径与删除策略由 data 层实现，
 * worker 只声明生命周期节点，避免领域逻辑直接碰文件系统。
 */
interface PipelineCleanup {
    fun discardFrameChunk(index: Int)
    fun discardAllFrames()
    fun discardExport()
    fun discardInput(path: String)
}

/** 保持旧构造器与单测可用的空实现。 */
object NoOpPipelineCleanup : PipelineCleanup {
    override fun discardFrameChunk(index: Int) = Unit
    override fun discardAllFrames() = Unit
    override fun discardExport() = Unit
    override fun discardInput(path: String) = Unit
}
