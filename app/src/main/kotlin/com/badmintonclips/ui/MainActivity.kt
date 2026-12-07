package com.badmintonclips.ui

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.badmintonclips.data.FileCacheStorage
import com.badmintonclips.data.FrameExtractorBridge
import com.badmintonclips.data.Media3VideoExporter
import com.badmintonclips.data.MediaCodecFrameExtractor
import com.badmintonclips.data.MediaMetadataVideoDurationReader
import com.badmintonclips.data.MediaStoreSaver
import com.badmintonclips.domain.BadmintonModel
import com.badmintonclips.domain.BadmintonSegmentDetector
import com.badmintonclips.domain.ClipSegmentBuilder
import com.badmintonclips.domain.ExportPlanner
import com.badmintonclips.domain.MatchType
import com.badmintonclips.domain.PredictionClassifier
import com.badmintonclips.nativebridge.NcnnClassifier
import com.badmintonclips.worker.ClipEngine
import com.badmintonclips.worker.ClipForegroundService
import com.badmintonclips.worker.ClipJobCoordinator
import com.badmintonclips.worker.ClipJobRunner
import com.badmintonclips.worker.ExportResult
import java.io.File

class MainActivity : ComponentActivity() {

    private val pickVideo = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? -> uri?.let { selectedUri = it } }

    private var selectedUri: Uri? = null
    private var bridge: FrameExtractorBridge? = null
    private var classifier: NcnnClassifier? = null
    private val coordinator = ClipJobCoordinator.Instance

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        copyModelAssets()
        registerRunner()

        setContent {
            val state by coordinator.state.collectAsState()
            var matchTypeUi by remember { mutableStateOf(MatchTypeUi.SINGLES) }

            MainScreen(
                state = state,
                matchType = matchTypeUi,
                onMatchTypeChange = {
                    matchTypeUi = it
                    (coordinator.runner as? ClipJobRunner)?.setMatchType(it.toDomain())
                },
                onSelectVideo = { pickVideo.launch("video/*") },
                onProcess = {
                    selectedUri?.let { uri ->
                        copyUriToCache(uri)?.let { path ->
                            bridge?.sourcePath = path
                            ContextCompat.startForegroundService(
                                this,
                                ClipForegroundService.startIntent(this, path, matchTypeUi.toDomain()),
                            )
                        }
                    }
                },
                onCancel = {
                    ContextCompat.startForegroundService(this, ClipForegroundService.cancelIntent(this))
                },
            )
        }
    }

    private fun registerRunner() {
        val ncnn = NcnnClassifier(this).also { classifier = it }
        loadModel(ncnn, MatchType.SINGLES)

        val workDir = File(cacheDir, "pipeline")
        val extractorBridge = FrameExtractorBridge(MediaCodecFrameExtractor(), workDir).also { bridge = it }
        val predictor = object : PredictionClassifier {
            override fun classify(imagePath: String) = ncnn.resolveAction(imagePath)
        }

        val engine = ClipEngine(extractorBridge, predictor, FileCacheStorage(File(workDir, "cache")))
        val exporter = Media3VideoExporter(this)

        coordinator.runner = ClipJobRunner(
            engine = engine,
            segmentDetector = { points -> BadmintonSegmentDetector().detect(points) },
            segmentBuilder = ClipSegmentBuilder(),
            exportPlanner = ExportPlanner,
            exporter = { plan ->
                val output = File(workDir, "export.mp4")
                val ok = exporter.export(
                    sourcePath = extractorBridge.sourcePath,
                    plan = plan,
                    outputPath = output.absolutePath,
                    onProgress = {},
                )
                if (ok) MediaStoreSaver(this).save("badminton_highlights.mp4", output.absolutePath)
                ExportResult(ok)
            },
            durationReader = MediaMetadataVideoDurationReader(),
            onModelSwitch = { type -> classifier?.let { loadModel(it, type) } },
            onProgress = { coordinator.updateState(it) },
        )
    }

    private fun loadModel(classifier: NcnnClassifier, matchType: MatchType) {
        val dir = File(filesDir, BadmintonModel.assetPath(matchType, "").trimEnd('/'))
        classifier.loadModel(
            paramPath = File(dir, "model.ncnn.param").absolutePath,
            binPath = File(dir, "model.ncnn.bin").absolutePath,
            names = mapOf(0 to "pickball", 1 to "playball", 2 to "transition"),
        )
    }

    private fun copyModelAssets() {
        listOf(MatchType.SINGLES, MatchType.DOUBLES).forEach { type ->
            val dirName = BadmintonModel.nameFor(type).removePrefix("badminton_")
            val target = File(filesDir, "ncnn/badminton/$dirName")
            if (target.exists()) return@forEach
            assets.list("ncnn/badminton/$dirName")?.forEach { name ->
                assets.open("ncnn/badminton/$dirName/$name").use { input ->
                    File(target, name).outputStream().use { input.copyTo(it) }
                }
            }
        }
    }

    private fun copyUriToCache(uri: Uri): String? {
        val out = File(cacheDir, "input_${System.currentTimeMillis()}.mp4")
        contentResolver.openInputStream(uri)?.use { input ->
            out.outputStream().use { input.copyTo(it) }
        } ?: return null
        return out.absolutePath
    }
}
