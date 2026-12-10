package com.badmintonclips.worker

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.badmintonclips.R
import com.badmintonclips.domain.MatchType
import com.badmintonclips.ui.UiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 前台 Service：在自身协程作用域驱动 ClipJobRunner，处理不依赖 Activity 存活。
 * 进度与结果写回 ClipJobCoordinator 供 UI 观察，通知常驻显示阶段。
 */
class ClipForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val coordinator = ClipJobCoordinator.Instance
    // 记录真正在跑的 runner：Activity 重建会替换 coordinator.runner，取消必须打到执行中的实例。
    @Volatile
    private var activeRunner: JobRunner? = null

    @Volatile
    private var activeJob: Job? = null

    // 锁屏后 CPU 仍需跑抽帧与推理：前台 Service 只保证进程存活，不阻止设备休眠。
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification("准备中"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val path = intent.getStringExtra(EXTRA_VIDEO_PATH)
                val type = runCatching {
                    MatchType.valueOf(intent.getStringExtra(EXTRA_MATCH_TYPE) ?: "DOUBLES")
                }.getOrDefault(MatchType.DOUBLES)
                if (path != null) startJob(path, type)
            }
            ACTION_CANCEL -> {
                (activeRunner ?: coordinator.runner)?.cancel()
                updateNotification("已取消")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startJob(path: String, matchType: MatchType) {
        // 重复 ACTION_START（例如连点“开始处理”）不能并发驱动同一条流水线。
        if (activeJob?.isActive == true) return
        val runner = coordinator.runner
        if (runner == null) {
            updateNotification("未就绪")
            stopSelf()
            return
        }
        activeRunner = runner
        coordinator.jobActive = true
        // 每个新任务从零累计步骤进度，避免复用上一趟（或上次失败任务）的帧数。
        coordinator.resetStepMemory()
        updateNotification("分析中")
        acquireWakeLock()
        activeJob = serviceScope.launch {
            try {
                runner.run(path, matchType)
                val state = coordinator.state.value
                updateNotification(
                    when (state) {
                        is UiState.Result -> "完成：${state.intervals.size} 个片段"
                        else -> "完成"
                    }
                )
            } catch (e: Exception) {
                val failed = UiState.Processing(
                    com.badmintonclips.domain.ClipProgress.Failed(e.message ?: "处理失败")
                )
                coordinator.updateState(failed)
                updateNotification("失败：${e.message}")
            } finally {
                activeRunner = null
                activeJob = null
                coordinator.jobActive = false
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    /** 任务期间持有 CPU WakeLock，避免锁屏后设备休眠把抽帧/推理挂起。 */
    @SuppressLint("WakelockTimeout")
    @Synchronized
    private fun acquireWakeLock() {
        if (wakeLock != null) return
        val powerManager = getSystemService(PowerManager::class.java)
        wakeLock = powerManager
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BadmintonClips:clipJob")
            .apply { acquire() }
    }

    /** 任务 finally 与 onDestroy 都可能调用；先置空再 release，避免并发时重复释放。 */
    @Synchronized
    private fun releaseWakeLock() {
        val lock = wakeLock ?: return
        wakeLock = null
        if (lock.isHeld) lock.release()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "视频剪辑", NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_clip)
            .setContentTitle("羽毛球视频自动剪辑")
            .setContentText(text)
            .setOngoing(true)
            .build()

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(text))
    }

    override fun onDestroy() {
        // 兜底：Service 被系统销毁时不让 WakeLock 泄漏。
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "clip_progress"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.badmintonclips.action.START"
        const val ACTION_CANCEL = "com.badmintonclips.action.CANCEL"
        const val EXTRA_VIDEO_PATH = "video_path"
        const val EXTRA_MATCH_TYPE = "match_type"

        fun startIntent(
            context: Context,
            videoPath: String,
            matchType: MatchType,
        ) = Intent(context, ClipForegroundService::class.java)
            .setAction(ACTION_START)
            .putExtra(EXTRA_VIDEO_PATH, videoPath)
            .putExtra(EXTRA_MATCH_TYPE, matchType.name)

        fun cancelIntent(context: Context) = Intent(context, ClipForegroundService::class.java)
            .setAction(ACTION_CANCEL)
    }
}
