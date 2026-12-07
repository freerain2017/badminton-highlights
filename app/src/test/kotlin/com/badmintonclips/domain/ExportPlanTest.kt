package com.badmintonclips.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * 导出计划：把 ClipInterval 列表转为 Media3 ClippingConfiguration 的时间戳。
 * 纯逻辑测试，不依赖 Media3 运行时。
 */
class ExportPlanTest {

    @Test
    fun `given intervals when plan then clipping ranges preserve order`() {
        val intervals = listOf(
            ClipInterval(9.0, 14.0, false),
            ClipInterval(20.5, 25.0, true),
        )

        val plan = ExportPlanner.plan(intervals)

        assertThat(plan.clips).hasSize(2)
        assertThat(plan.clips[0].startMs).isEqualTo(9_000L)
        assertThat(plan.clips[0].endMs).isEqualTo(14_000L)
        assertThat(plan.clips[1].startMs).isEqualTo(20_500L)
        assertThat(plan.clips[1].endMs).isEqualTo(25_000L)
    }

    @Test
    fun `given great intervals when plan then flag preserved`() {
        val intervals = listOf(
            ClipInterval(0.0, 3.0, false),
            ClipInterval(10.0, 30.0, true),
        )

        val plan = ExportPlanner.plan(intervals)

        assertThat(plan.clips.map { it.isGreatBall }).containsExactly(false, true).inOrder()
    }

    @Test
    fun `given no intervals when plan then empty`() {
        assertThat(ExportPlanner.plan(emptyList()).clips).isEmpty()
    }

    @Test
    fun `given subsecond timestamps when plan then rounded to milliseconds`() {
        val intervals = listOf(ClipInterval(1.234567, 2.345678, false))

        val plan = ExportPlanner.plan(intervals)

        assertThat(plan.clips.single().startMs).isEqualTo(1234L)
        assertThat(plan.clips.single().endMs).isEqualTo(2345L)
    }
}
