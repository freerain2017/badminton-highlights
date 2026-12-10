package com.badmintonclips.data

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class PipelineWorkspaceTest {

    @Test
    fun `prepareRun removes stale frames and export but keeps predictions`() {
        val root = tempDir()
        val chunk0 = File(root, "chunk_0").apply {
            mkdirs()
            File(this, "frame_0.jpg").writeText("jpeg")
        }
        val chunk1 = File(root, "chunk_1").apply { mkdirs() }
        val export = File(root, "export.mp4").apply { writeText("video") }
        val cache = File(File(root, "cache"), "abc.cache").apply {
            parentFile?.mkdirs()
            writeText("V1\n")
        }

        FilePipelineWorkspace(root).prepareRun()

        assertThat(chunk0.exists()).isFalse()
        assertThat(chunk1.exists()).isFalse()
        assertThat(export.exists()).isFalse()
        assertThat(cache.exists()).isTrue()
    }

    @Test
    fun `discardFrameChunk only removes requested chunk`() {
        val root = tempDir()
        val chunk0 = File(root, "chunk_0").apply {
            mkdirs()
            File(this, "frame_0.jpg").writeText("jpeg")
        }
        val chunk1 = File(root, "chunk_1").apply {
            mkdirs()
            File(this, "frame_0.jpg").writeText("jpeg")
        }
        val workspace = FilePipelineWorkspace(root)

        workspace.discardFrameChunk(0)

        assertThat(chunk0.exists()).isFalse()
        assertThat(File(chunk1, "frame_0.jpg").exists()).isTrue()
    }

    @Test
    fun `discard operations are idempotent`() {
        val root = tempDir()
        val input = File(root, "input_old.mp4").apply { writeText("video") }
        val workspace = FilePipelineWorkspace(root)

        workspace.discardFrameChunk(0)
        workspace.discardFrameChunk(0)
        workspace.discardAllFrames()
        workspace.discardExport()
        workspace.discardExport()
        workspace.discardInput(input.absolutePath)
        workspace.discardInput(input.absolutePath)

        assertThat(input.exists()).isFalse()
    }

    @Test
    fun `sweepStale removes old files and limits input copies`() {
        var now = 10_000L
        val root = tempDir()
        val workspace = FilePipelineWorkspace(root) { now }

        val cacheDir = File(root, "cache").apply { mkdirs() }
        val oldCache = File(cacheDir, "old.cache").apply {
            writeText("V1\n")
            setLastModified(1_000L)
        }
        val newCache = File(cacheDir, "new.cache").apply {
            writeText("V1\n")
            setLastModified(9_000L)
        }
        val oldInput = File(root, "input_old.mp4").apply {
            writeText("video")
            setLastModified(1_000L)
        }
        val recentInputs = (0 until 3).map { i ->
            File(root, "input_recent_$i.mp4").apply {
                writeText("video")
                setLastModified(8_000L + i)
            }
        }

        workspace.sweepStale(maxAgeMs = 2_000L, maxInputCount = 1)

        assertThat(oldCache.exists()).isFalse()
        assertThat(newCache.exists()).isTrue()
        assertThat(oldInput.exists()).isFalse()
        assertThat(recentInputs.filter { it.exists() }).containsExactly(recentInputs.last())
    }

    @Test
    fun `input file is writable when workspace root does not exist yet`() {
        // 首次安装 / 清除数据后 cache/pipeline 目录并不存在，写输入副本前必须自建。
        val root = File(tempDir(), "pipeline")

        val input = FilePipelineWorkspace(root).inputFile("abc123")

        input.outputStream().use { it.write("video".toByteArray()) }

        assertThat(input.exists()).isTrue()
        assertThat(root.exists()).isTrue()
    }

    @Test
    fun `export file is writable when workspace root does not exist yet`() {
        val root = File(tempDir(), "pipeline")

        val export = FilePipelineWorkspace(root).exportFile()

        export.outputStream().use { it.write("video".toByteArray()) }

        assertThat(export.exists()).isTrue()
    }

    private fun tempDir(): File = createTempDirectory("pipeline-workspace-").toFile().also {
        it.deleteOnExit()
    }
}
