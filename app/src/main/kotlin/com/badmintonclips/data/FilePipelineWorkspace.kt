package com.badmintonclips.data

import com.badmintonclips.domain.PipelineCleanup
import java.io.File

/**
 * 流水线临时目录的唯一所有者：路径生成、启动清场、容量回收都在这里。
 * 根目录由外部注入，时间显式注入，单测可用临时目录与固定时钟验证。
 */
class FilePipelineWorkspace(
    private val root: File,
    private val nowMs: () -> Long = System::currentTimeMillis,
) : PipelineCleanup {

    fun chunkDir(index: Int): File = File(root, "chunk_$index")

    /** 导出路径；首次安装或清除数据后根目录不存在，必须自建否则写入直接失败。 */
    fun exportFile(): File = File(root, "export.mp4").also { root.mkdirs() }

    /** 输入副本与缓存同属工作区，sweepStale 才能按 TTL/数量回收。 */
    fun inputFile(digest: String): File = File(root, "input_$digest.mp4").also { root.mkdirs() }

    /** 冷启动时只清必然无主的文件；输入副本和预测缓存要保留以支持断点续跑。 */
    fun prepareRun() {
        discardAllFrames()
        discardExport()
    }

    /** 按时间与数量上限回收长期残留的输入副本与预测缓存。 */
    fun sweepStale(maxAgeMs: Long, maxInputCount: Int) {
        prepareRun()
        val cutoff = nowMs() - maxAgeMs
        val inputs = inputFiles()

        inputs.filter { it.lastModified() < cutoff }.forEach { it.delete() }
        inputs.sortedByDescending { it.lastModified() }.drop(maxInputCount).forEach { it.delete() }

        File(root, "cache").listFiles { file -> file.isFile && file.extension == "cache" }
            ?.filter { it.lastModified() < cutoff }
            ?.forEach { it.delete() }
    }

    override fun discardFrameChunk(index: Int) {
        chunkDir(index).deleteRecursively()
    }

    override fun discardAllFrames() {
        root.listFiles { file -> file.isDirectory && file.name.startsWith("chunk_") }
            ?.forEach { it.deleteRecursively() }
    }

    override fun discardExport() {
        exportFile().delete()
    }

    override fun discardInput(path: String) {
        File(path).delete()
    }

    private fun inputFiles(): List<File> =
        root.listFiles { file -> file.isFile && file.name.startsWith("input_") && file.extension == "mp4" }
            ?.toList()
            ?: emptyList()
}
