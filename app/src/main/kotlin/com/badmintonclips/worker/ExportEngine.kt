package com.badmintonclips.worker

import com.badmintonclips.domain.ExportPlan
import com.badmintonclips.domain.VideoExporter

data class ExportResult(
    val success: Boolean,
    val error: String? = null,
    /** 成片在 MediaStore 中的 URI（content://…）；未导出或未保存时为 null。 */
    val outputUri: String? = null,
)

/** 导出编排：包装 VideoExporter，统一异常与进度语义。 */
class ExportEngine(private val exporter: VideoExporter) {
    suspend fun export(plan: ExportPlan, onProgress: (Int) -> Unit = {}): ExportResult = try {
        val success = exporter.export(plan, onProgress)
        if (success) ExportResult(true) else ExportResult(false, "exporter returned false")
    } catch (e: Exception) {
        ExportResult(false, e.message ?: e::class.simpleName)
    }
}
