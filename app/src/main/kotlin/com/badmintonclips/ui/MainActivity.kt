package com.badmintonclips.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.badmintonclips.data.FileCacheStorage
import com.badmintonclips.data.FilePipelineWorkspace
import com.badmintonclips.data.FrameExtractorBridge
import com.badmintonclips.data.Media3VideoExporter
import com.badmintonclips.data.MediaCodecFrameExtractor
import com.badmintonclips.data.MediaMetadataVideoDurationReader
import com.badmintonclips.data.MediaMetadataVideoInfoReader
import com.badmintonclips.data.MediaMetadataVideoThumbnailLoader
import com.badmintonclips.data.MediaStoreSaver
import com.badmintonclips.domain.BadmintonModel
import com.badmintonclips.domain.BadmintonSegmentDetector
import com.badmintonclips.domain.ClipHistoryRepository
import com.badmintonclips.domain.ClipSegmentBuilder
import com.badmintonclips.domain.ExportPlanner
import com.badmintonclips.domain.HistoryEntry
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

class MainActivity : ComponentActivity() {

    private val pickVideo = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? -> uri?.let { onVideoPicked(it) } }

    /** 拒绝授权不阻断剪辑：前台服务照常运行，只是通知栏看不到进度通知。 */
    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private var selectedUri by mutableStateOf<Uri?>(null)
    private var preparing by mutableStateOf(false)
    private var videoPreview by mutableStateOf<VideoPreview?>(null)
    /** 比赛模式：放在 Activity 级，旋转重建时随 Bundle 恢复，避免界面重置回双打。 */
    private var matchTypeUi by mutableStateOf(MatchTypeUi.DOUBLES)
    private var previewJob: Job? = null
    private lateinit var pipelineWorkspace: FilePipelineWorkspace
    private lateinit var history: ClipHistoryRepository
    private var bridge: FrameExtractorBridge? = null
    private var classifier: NcnnClassifier? = null
    private val coordinator = ClipJobCoordinator.Instance

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android 13+ 前台服务通知需要运行时授权，否则通知栏里完全不显示。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        copyModelAssets()
        // 历史记录放 filesDir 而非 cacheDir：重启后仍可回看。
        history = ClipHistoryRepository(FileCacheStorage(File(filesDir, "history")))
        // 旋转等配置变更会重建 Activity：先解析 Bundle 中的视频 URI 与比赛模式，
        // 用恢复的模式决定初始模型，避免先加载双打再替换为单打。
        val restoredUri = savedInstanceState?.getString(KEY_SELECTED_URI)?.let(Uri::parse)
        val restoredType = savedInstanceState?.getString(KEY_MATCH_TYPE)
            ?.let { name -> MatchTypeUi.entries.firstOrNull { it.name == name } }
        if (restoredType != null) {
            matchTypeUi = restoredType
        }
        registerRunner(matchTypeUi.toDomain())
        // 已选视频需恢复选择并重新读取信息与封面，否则重建后视频信息卡片会消失。
        if (restoredUri != null) {
            selectedUri = restoredUri
            loadPreview(restoredUri)
        }

        setContent {
            val state by coordinator.state.collectAsState()
            // 处理期间保持屏幕常亮；锁屏后的 CPU 不休眠由前台 Service 的 WakeLock 保障。
            // 失败/取消等终态仍包装在 Processing 中，按运行态判断，保证屏幕能自动熄灭。
            val processing = (state as? UiState.Processing)?.progress?.isRunning() == true
            DisposableEffect(processing) {
                if (processing) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                onDispose {
                    if (processing) {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
            }
            val stepMemory by coordinator.stepMemory.collectAsState()
            var outputPreview by remember { mutableStateOf<VideoPreview?>(null) }
            var showResult by rememberSaveable { mutableStateOf(false) }
            var showHistory by remember { mutableStateOf(false) }
            var showAbout by rememberSaveable { mutableStateOf(false) }
            var historyEntries by remember { mutableStateOf<List<HistoryEntry>?>(null) }
            var processingSeen by remember { mutableStateOf(false) }
            /** 当前展示的结果：来自本次处理（state）或历史条目。 */
            var viewingResult by remember { mutableStateOf<UiState.Result?>(null) }
            var viewingFromHistory by remember { mutableStateOf(false) }

            // 处理完成自动切入结果页。只在本次会话真正经历处理阶段后触发，
            // 避免返回主页后 Activity 重建（如旋转）时被重新弹回结果页。
            LaunchedEffect(state) {
                val result = state as? UiState.Result
                if (result != null) {
                    // showResult 可跨重建恢复：重建前已在结果页时继续展示同一结果。
                    if (processingSeen || showResult) {
                        viewingResult = result
                        viewingFromHistory = false
                        showResult = true
                    }
                    processingSeen = false
                } else if (state is UiState.Processing) {
                    processingSeen = true
                }
            }

            // 展示中的结果（当前或历史）变化时读取成片（MediaStore URI）的基本信息与封面。
            LaunchedEffect(viewingResult?.outputUri) {
                val uri = viewingResult?.outputUri
                outputPreview = null
                if (uri != null) {
                    outputPreview = withContext(Dispatchers.IO) {
                        runCatching {
                            val info = MediaMetadataVideoInfoReader(this@MainActivity).read(uri)
                            val cover = MediaMetadataVideoThumbnailLoader(this@MainActivity).load(uri)
                            VideoPreview(info, cover?.asImageBitmap(), uri = uri)
                        }.getOrNull()
                    }
                }
            }

            val startProcessing: () -> Unit = {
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
            }

            val result = viewingResult
            if (showAbout) {
                BackHandler { showAbout = false }
                AboutScreen(
                    versionName = appVersionName(),
                    onBack = { showAbout = false },
                )
            } else if (showResult && result != null) {
                val fromHistory = viewingFromHistory
                BackHandler {
                    showResult = false
                    if (fromHistory) showHistory = true
                }
                ResultScreen(
                    result = result,
                    outputPreview = outputPreview,
                    onPlayVideo = { uriString -> playVideo(uriString) },
                    onNewClip = {
                        showResult = false
                        showHistory = false
                        // 历史回看不动 coordinator 状态，保留当前运行的结果。
                        if (!fromHistory) coordinator.updateState(UiState.Idle)
                    },
                    onShare = { result.outputUri?.let { shareVideo(it) } },
                    onBack = {
                        showResult = false
                        if (fromHistory) showHistory = true
                    },
                )
            } else if (showHistory) {
                BackHandler { showHistory = false }
                // 历史文件在 IO 线程读取，避免组合期主线程 I/O 与每次重组重复读盘；
                // entries 保留上次结果，刷新完成前不会闪空态。
                LaunchedEffect(Unit) {
                    historyEntries = withContext(Dispatchers.IO) { history.load() }
                }
                HistoryScreen(
                    entries = historyEntries.orEmpty(),
                    onOpenEntry = { entry ->
                        viewingResult = UiState.Result(
                            intervals = entry.intervals,
                            exportPlan = ExportPlanner.plan(entry.intervals),
                            totalDurationSeconds = entry.totalDurationSeconds,
                            outputUri = entry.outputUri,
                        )
                        viewingFromHistory = true
                        showHistory = false
                        showResult = true
                    },
                    onBack = { showHistory = false },
                )
            } else {
                MainScreen(
                    state = state,
                    stepMemory = stepMemory,
                    videoSelected = selectedUri != null,
                    videoPreview = videoPreview,
                    preparing = preparing,
                    matchType = matchTypeUi,
                    onMatchTypeChange = {
                        // 与 UI 的禁用状态双保险：任务已开始或正在准备时忽略切换，
                        // 避免中途替换推理模型、清空正在使用的预测缓存。
                        if (state !is UiState.Processing && !preparing) {
                            matchTypeUi = it
                            (coordinator.runner as? ClipJobRunner)?.setMatchType(it.toDomain())
                        }
                    },
                    onSelectVideo = { pickVideo.launch("video/*") },
                    onProcess = startProcessing,
                    onCancel = {
                        ContextCompat.startForegroundService(this, ClipForegroundService.cancelIntent(this))
                    },
                    onPlayVideo = { uriString -> playVideo(uriString) },
                    onViewResult = { showResult = true },
                    onOpenHistory = { showHistory = true },
                    onOpenAbout = { showAbout = true },
                )
            }
        }
    }

    /** 关于页展示的版本号；versionName 在 app/build.gradle.kts 中维护。 */
    @Suppress("DEPRECATION")
    private fun appVersionName(): String =
        packageManager.getPackageInfo(packageName, 0).versionName ?: "0.1.1"

    /**
     * 调起系统播放器播放视频。输入卡片是 SAF 授权过的 content:// URI，
     * 输出卡片是 MediaStore URI；两者都通过 FLAG_GRANT_READ_URI_PERMISSION 临时授权给播放器。
     */
    private fun playVideo(uriString: String) {        runCatching {
            val uri = Uri.parse(uriString)
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/*")
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        }.onFailure {
            Toast.makeText(this, "无法播放该视频", Toast.LENGTH_SHORT).show()
        }
    }

    /** 分享成片：ACTION_SEND 附带 MediaStore URI，临时授权给目标应用读取。 */
    private fun shareVideo(uriString: String) {
        runCatching {
            val uri = Uri.parse(uriString)
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                setDataAndType(uri, "video/*")
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(android.content.Intent.createChooser(send, "分享成片"))
        }.onFailure {
            Toast.makeText(this, "无法分享该视频", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 选中视频后立即读取基本信息与封面帧，直接读 content:// URI，不拷贝整个文件。
     * 连续选择时取消上一次加载，避免旧视频的封面覆盖新选择。
     */
    private fun onVideoPicked(uri: Uri) {
        selectedUri = uri
        loadPreview(uri)
    }

    /** 读取视频信息与封面帧；Activity 重建恢复选中状态时复用，保证信息卡片能重新展示。 */
    private fun loadPreview(uri: Uri) {
        videoPreview = null
        previewJob?.cancel()
        previewJob = lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val info = MediaMetadataVideoInfoReader(this@MainActivity).read(uri.toString())
                    val cover = MediaMetadataVideoThumbnailLoader(this@MainActivity).load(uri.toString())
                    VideoPreview(info, cover?.asImageBitmap(), uri = uri.toString())
                }.getOrNull()
            }
            if (loaded == null) {
                Toast.makeText(this@MainActivity, "无法读取视频信息", Toast.LENGTH_SHORT).show()
            } else {
                videoPreview = loaded
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // selectedUri 与比赛模式不在 Compose 状态里，必须手动保存，否则旋转重建后会丢失。
        selectedUri?.let { outState.putString(KEY_SELECTED_URI, it.toString()) }
        outState.putString(KEY_MATCH_TYPE, matchTypeUi.name)
    }

    private fun registerRunner(initialMatchType: MatchType) {
        val ncnn = NcnnClassifier(this).also { classifier = it }
        // 初始模型必须与界面恢复的比赛模式一致，否则显示单打却用双打模型推理。
        loadModel(ncnn, initialMatchType)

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
        // exporter lambda 需要回调 runner 上报导出进度，但 runner 构造尚未完成，
        // 用 holder 延迟绑定，保证调用时 runner 已就绪。
        val runnerHolder = arrayOfNulls<ClipJobRunner>(1)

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
                    onProgress = { percent -> runnerHolder[0]?.reportExportProgress(percent) },
                )
                // 导出或写入 MediaStore 任一失败都不能当作成功，否则会误删可续跑的输入与缓存。
                val savedUri = if (ok) {
                    MediaStoreSaver(this).save("badminton_highlights.mp4", output.absolutePath)
                } else {
                    null
                }
                ExportResult(savedUri != null, outputUri = savedUri)
            },
            durationReader = MediaMetadataVideoDurationReader(),
            onModelSwitch = { type -> classifier?.let { loadModel(it, type) } },
            onProgress = {
                // 唯一落盘点：完成的处理结果写入历史，供后续回看。
                if (it is UiState.Result) {
                    history.add(
                        HistoryEntry(
                            createdAtMs = System.currentTimeMillis(),
                            sourceName = videoPreview?.info?.displayName ?: "未命名视频",
                            intervals = it.intervals,
                            totalDurationSeconds = it.totalDurationSeconds,
                            outputUri = it.outputUri,
                        )
                    )
                }
                coordinator.updateState(it)
            },
            cleanup = workspace,
            initialMatchType = initialMatchType,
        ).also { runnerHolder[0] = it }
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

    private companion object {
        /** Activity 重建（如旋转）时恢复已选视频 URI 的 Bundle key。 */
        const val KEY_SELECTED_URI = "selectedVideoUri"

        /** Activity 重建（如旋转）时恢复比赛模式的 Bundle key。 */
        const val KEY_MATCH_TYPE = "matchType"
    }
}
