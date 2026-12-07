package com.badmintonclips.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.badmintonclips.R
import com.badmintonclips.domain.MatchType
import com.badmintonclips.ui.UiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
                    MatchType.valueOf(intent.getStringExtra(EXTRA_MATCH_TYPE) ?: "SINGLES")
                }.getOrDefault(MatchType.SINGLES)
                if (path != null) startJob(path, type)
            }
            ACTION_CANCEL -> {
                coordinator.runner?.cancel()
                updateNotification("已取消")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startJob(path: String, matchType: MatchType) {
        updateNotification("分析中")
        serviceScope.launch {
            val runner = coordinator.runner
            if (runner == null) {
                updateNotification("未就绪")
                stopSelf()
                return@launch
            }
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
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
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
            .setContentTitle("羽毛球自动剪辑")
            .setContentText(text)
            .setOngoing(true)
            .build()

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(text))
    }

    override fun onDestroy() {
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
