package com.badmintonclips.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/**
 * 模型与领域层都只有 3 类：pickball / playball / transition。
 * 这些测试锁定「必须按 metadata.yaml 的 names 字符串映射」，防止后续有人图快改成下标直转；
 * 同时确保已移除的 fireball / playback 标签不会被重新接受。
 */
class ActionLabelMappingTest {

    private val badmintonNames = mapOf(
        0 to "pickball",
        1 to "playball",
        2 to "transition",
    )

    @Test
    fun `given index zero when resolve from names then returns PICK_BALL`() {
        val result = ActionLabelMapping.resolve(0, badmintonNames)

        assertThat(result).isEqualTo(ActionType.PICK_BALL)
    }

    @Test
    fun `given index one when resolve from names then returns PLAY_BALL`() {
        val result = ActionLabelMapping.resolve(1, badmintonNames)

        assertThat(result).isEqualTo(ActionType.PLAY_BALL)
    }

    @Test
    fun `given index two when resolve from names then returns TRANSITION`() {
        val result = ActionLabelMapping.resolve(2, badmintonNames)

        assertThat(result).isEqualTo(ActionType.TRANSITION)
    }

    @Test
    fun `given removed fireball label when resolve then throws`() {
        val names = mapOf(0 to "fireball", 1 to "playball", 2 to "pickball")

        assertThrows<IllegalArgumentException> {
            ActionLabelMapping.resolve(0, names)
        }
    }

    @Test
    fun `given removed playback label when resolve then throws`() {
        val names = mapOf(0 to "playback")

        assertThrows<IllegalArgumentException> {
            ActionLabelMapping.resolve(0, names)
        }
    }

    @Test
    fun `given names missing index when resolve then throws with clear message`() {
        val exception = assertThrows<IllegalArgumentException> {
            ActionLabelMapping.resolve(4, badmintonNames)
        }

        assertThat(exception).hasMessageThat().contains("4")
        assertThat(exception).hasMessageThat().contains("playball")
    }

    @Test
    fun `given unknown label name when resolve then throws`() {
        val names = mapOf(0 to "unknown_label")

        assertThrows<IllegalArgumentException> {
            ActionLabelMapping.resolve(0, names)
        }
    }
}
