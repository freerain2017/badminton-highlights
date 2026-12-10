package com.badmintonclips.worker

import com.badmintonclips.domain.ActionType
import com.badmintonclips.domain.CacheStorage
import com.badmintonclips.domain.FrameExtractor
import com.badmintonclips.domain.PipelineCleanup
import com.badmintonclips.domain.PredictionClassifier
import com.badmintonclips.domain.ExtractedFrame
import com.badmintonclips.domain.VideoChunk

class RecordingCleanup(private val events: MutableList<String> = mutableListOf()) : PipelineCleanup {
    val log: List<String> get() = events
    val discardedChunks = mutableListOf<Int>()

    override fun discardFrameChunk(index: Int) {
        discardedChunks += index
        events += "chunk:$index"
    }

    override fun discardAllFrames() {
        events += "allFrames"
    }

    override fun discardExport() {
        events += "export"
    }

    override fun discardInput(path: String) {
        events += "input:$path"
    }
}

class EventStorage(private val events: MutableList<String>) : CacheStorage {
    private val map = mutableMapOf<String, String>()

    override fun read(key: String): String? = map[key]

    override fun write(key: String, content: String) {
        events += "save"
        map[key] = content
    }

    override fun delete(key: String) {
        events += "delete:$key"
        map.remove(key)
    }

    fun preload(key: String, content: String) {
        map[key] = content
    }
}

class SingleFrameExtractor(private val onExtract: (VideoChunk) -> Unit = {}) : FrameExtractor {
    override fun extract(
        chunk: VideoChunk,
        fps: Int,
        onFrame: (ExtractedFrame) -> Unit,
    ): List<ExtractedFrame> {
        onExtract(chunk)
        return listOf(ExtractedFrame(0, chunk.startSeconds, "/tmp/f.jpg"))
            .also { it.forEach(onFrame) }
    }
}

object AlwaysPlayClassifier : PredictionClassifier {
    override fun classify(imagePath: String): ActionType = ActionType.PLAY_BALL
}
