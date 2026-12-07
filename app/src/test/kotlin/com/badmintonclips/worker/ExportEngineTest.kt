package com.badmintonclips.worker

import com.badmintonclips.domain.ClipInterval
import com.badmintonclips.domain.ExportPlan
import com.badmintonclips.domain.VideoExporter
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExportEngineTest {

    @Test
    fun `given plan when export then exporter receives same clips`() = runTest {
        val exporter = FakeExporter()
        val plan = ExportPlan(
            listOf(
                com.badmintonclips.domain.ExportClip(0L, 5000L, false),
                com.badmintonclips.domain.ExportClip(10000L, 15000L, true),
            )
        )

        val result = ExportEngine(exporter).export(plan)

        assertThat(result.success).isTrue()
        assertThat(exporter.receivedPlan).isEqualTo(plan)
    }

    @Test
    fun `given exporter fails when export then result reflects failure`() = runTest {
        val exporter = FakeExporter(shouldFail = true)

        val result = ExportEngine(exporter).export(ExportPlan(emptyList()))

        assertThat(result.success).isFalse()
        assertThat(result.error).contains("boom")
    }

    @Test
    fun `given exporter when export then progress reported`() = runTest {
        val exporter = FakeExporter()
        val progress = mutableListOf<Int>()

        ExportEngine(exporter).export(ExportPlan(emptyList()), onProgress = progress::add)

        assertThat(progress).contains(100)
    }
}

class FakeExporter(private val shouldFail: Boolean = false) : VideoExporter {
    var receivedPlan: ExportPlan? = null

    override suspend fun export(plan: ExportPlan, onProgress: (Int) -> Unit): Boolean {
        receivedPlan = plan
        if (shouldFail) throw RuntimeException("boom")
        onProgress(50)
        onProgress(100)
        return true
    }
}
