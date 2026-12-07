package com.badmintonclips.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * 羽毛球模型与领域层都只有 3 类：pickball / playball / transition。
 * 回放过滤并非一个动作类别，removeReplay 在该模型上无实际作用（Python 侧
 * BadmintonActionSegmentDetector._pre_process 也是直通）。
 * 这些测试锁定该事实，防止有人重新引入已移除的类别或误以为回放会被自动过滤。
 */
class ReplayHandlingTest {

    @Test
    fun `given action type enum when check then exactly three classes`() {
        assertThat(ActionType.entries).containsExactly(
            ActionType.PICK_BALL,
            ActionType.PLAY_BALL,
            ActionType.TRANSITION,
        )
    }

    @Test
    fun `given badminton model names when check then no playback class`() {
        val names = mapOf(0 to "pickball", 1 to "playball", 2 to "transition")

        assertThat(names.values).doesNotContain("playback")
    }

    @Test
    fun `given every badminton label when resolve then only three action types`() {
        val names = mapOf(0 to "pickball", 1 to "playball", 2 to "transition")

        val resolved = names.keys.map { ActionLabelMapping.resolve(it, names) }

        assertThat(resolved).containsExactly(
            ActionType.PICK_BALL,
            ActionType.PLAY_BALL,
            ActionType.TRANSITION,
        )
    }

    @Test
    fun `given removeReplay true when build then config records it but no filtering occurs`() {
        val config = ClipConfig(removeReplay = true)
        val segments = listOf(SegmentInfo(ActionType.PLAY_BALL, 10.0, 20.0))

        val intervals = ClipSegmentBuilder().build(segments, config)

        assertThat(config.removeReplay).isTrue()
        assertThat(intervals).hasSize(1)
    }
}
