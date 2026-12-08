package com.badmintonclips.ui

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.badmintonclips.data.FileCacheStorage
import com.badmintonclips.data.FilePipelineWorkspace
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

class MainActivity : ComponentActivity() {

    private val pickVideo = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? -> uri?.let { selectedUri = it } }

    private var selectedUri by mutableStateOf<Uri?>(null)
    private var preparing by mutableStateOf(false)
    private lateinit var pipelineWorkspace: FilePipelineWorkspace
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
                videoSelected = selectedUri != null,
                preparing = preparing,
                matchType = matchTypeUi,
                onMatchTypeChange = {
                    matchTypeUi = it
                    (coordinator.runner as? ClipJobRunner)?.setMatchType(it.toDomain())
                },
                onSelectVideo = { pickVideo.launch("video/*") },
                onProcess = {
                    val uri = selectedUri
                    if (uri != null && !preparing) {
                        preparing = true
                        lifecycleScope.launch {
                            val path = try {
                                withContext(Dispatchers.IO) { copyUriToCache(uri) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                null
                            }
                            if (path != null) {
                                bridge?.sourcePath = path
                                ContextCompat.startForegroundService(
                                    this@MainActivity,
                                    ClipForegroundService.startIntent(
                                        this@MainActivity,
                                        path,
                                        matchTypeUi.toDomain(),
                                    ),
                                )
                            } else {
                                Toast.makeText(
                                    this@MainActivity,
                                    "无法读取所选视频",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                            preparing = false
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
        val workspace = FilePipelineWorkspace(workDir).also { pipelineWorkspace = it }
        // 有活跃任务时跳过清场：Activity 重建不能删掉前台任务仍在写的 chunk_* / export.mp4。
        if (!coordinator.jobActive) {
            workspace.prepareRun()
            workspace.sweepStale(maxAgeMs = 7L * 24 * 60 * 60 * 1000, maxInputCount = 2)
        }
        val extractorBridge = FrameExtractorBridge(MediaCodecFrameExtractor(), workDir).also { bridge = it }
        val predictor = object : PredictionClassifier {
            override fun classify(imagePath: String) = ncnn.resolveAction(imagePath)
        }

        val engine = ClipEngine(
            frameExtractor = extractorBridge,
            classifier = predictor,
            cacheStorage = FileCacheStorage(File(workDir, "cache")),
            cleanup = workspace,
        )
        val exporter = Media3VideoExporter(this)

        coordinator.runner = ClipJobRunner(
            engine = engine,
            segmentDetector = { points -> BadmintonSegmentDetector().detect(points) },
            segmentBuilder = ClipSegmentBuilder(),
            exportPlanner = ExportPlanner,
            exporter = { plan ->
                val output = workspace.exportFile()
                val ok = exporter.export(
                    sourcePath = extractorBridge.sourcePath,
                    plan = plan,
                    outputPath = output.absolutePath,
                    onProgress = {},
                )
                // 导出或写入 MediaStore 任一失败都不能当作成功，否则会误删可续跑的输入与缓存。
                val saved = ok &&
                    MediaStoreSaver(this).save("badminton_highlights.mp4", output.absolutePath) != null
                ExportResult(saved)
            },
            durationReader = MediaMetadataVideoDurationReader(),
            onModelSwitch = { type -> classifier?.let { loadModel(it, type) } },
            onProgress = { coordinator.updateState(it) },
            cleanup = workspace,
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
            target.mkdirs()
            assets.list("ncnn/badminton/$dirName")?.forEach { name ->
                assets.open("ncnn/badminton/$dirName/$name").use { input ->
                    File(target, name).outputStream().use { input.copyTo(it) }
                }
            }
        }
    }

    private fun copyUriToCache(uri: Uri): String? {
        val size = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst() && index >= 0) cursor.getLong(index) else 0L
            } ?: 0L
        }.getOrDefault(0L)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$uri|$size".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)
        // 稳定文件名：重复选择同一视频时复用副本与预测缓存，取消后也能断点续跑。
        val out = pipelineWorkspace.inputFile(digest)
        if (out.exists() && (size <= 0L || out.length() == size)) return out.absolutePath
        out.delete()
        try {
            contentResolver.openInputStream(uri)?.use { input ->
                out.outputStream().use { input.copyTo(it) }
            } ?: return null
        } catch (e: Exception) {
            // 拷贝中断会留下截断副本，下次会被长度校验误复用，必须当场删除。
            out.delete()
            throw e
        }
        return out.absolutePath
    }
}
