package com.ptu.campus

import com.ptu.campus.pangguai.PangguaiCountdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 胖乖短信倒计时：只依赖单调截止时间向上取整，调度延迟不会让显示秒数偏移。 */
class PangguaiCountdownTest {
    @Test
    fun deadlineAfter_addsCooldownAndClampsNegativeSeconds() {
        assertEquals(61_000L, PangguaiCountdown.deadlineAfter(1_000L))
        assertEquals(
            61_000L,
            PangguaiCountdown.deadlineAfter(1_000L, PangguaiCountdown.SMS_COOLDOWN_SECONDS),
        )
        assertEquals(46_000L, PangguaiCountdown.deadlineAfter(1_000L, 45))
        assertEquals(1_000L, PangguaiCountdown.deadlineAfter(1_000L, 0))
        assertEquals(1_000L, PangguaiCountdown.deadlineAfter(1_000L, -30))
    }

    @Test
    fun remainingSeconds_roundsUpAndClampsToSixty() {
        val now = 10_000L
        val deadline = PangguaiCountdown.deadlineAfter(now)
        assertEquals(60, PangguaiCountdown.remainingSeconds(deadline, now))
        assertEquals(60, PangguaiCountdown.remainingSeconds(now + 60_000L, now))
        // 59.001s -> 60，59s 整 -> 59：向上取整而非截断。
        assertEquals(60, PangguaiCountdown.remainingSeconds(now + 59_001L, now))
        assertEquals(59, PangguaiCountdown.remainingSeconds(now + 59_000L, now))
        assertEquals(59, PangguaiCountdown.remainingSeconds(now + 58_001L, now))
        assertEquals(58, PangguaiCountdown.remainingSeconds(now + 58_000L, now))
        // 0.001s -> 1：不足一秒仍显示 1，不会提前变成 0。
        assertEquals(1, PangguaiCountdown.remainingSeconds(now + 1L, now))
        assertEquals(1, PangguaiCountdown.remainingSeconds(now + 999L, now))
        assertEquals(1, PangguaiCountdown.remainingSeconds(now + 1_000L, now))
        assertEquals(2, PangguaiCountdown.remainingSeconds(now + 1_001L, now))
        // 超过 60 秒的截止时间一律钳到 60，不能显示 61 或更多。
        assertEquals(60, PangguaiCountdown.remainingSeconds(now + 60_001L, now))
        assertEquals(60, PangguaiCountdown.remainingSeconds(now + 3_600_000L, now))
    }

    @Test
    fun remainingSeconds_isZeroForNullDeadlineExpiredOrRolledBackClock() {
        val now = 10_000L
        assertEquals(0, PangguaiCountdown.remainingSeconds(null, now))
        assertEquals(0, PangguaiCountdown.remainingSeconds(now, now))
        assertEquals(0, PangguaiCountdown.remainingSeconds(now - 1L, now))
        assertEquals(0, PangguaiCountdown.remainingSeconds(now - 60_000L, now))
        // 任何输入下都不返回负数或超过 60（单调时钟回退也算过期）。
        for (offset in listOf(-60_000L, -10_000L, -1L, 0L, 1L, 59_001L, 60_000L, 600_000L)) {
            val left = PangguaiCountdown.remainingSeconds(now + offset, now)
            assertTrue("offset=$offset, left=$left", left in 0..PangguaiCountdown.SMS_COOLDOWN_SECONDS)
        }
    }

    @Test
    fun millisUntilNextTick_neverDropsASecondEarly_andIsZeroWhenNothingRemains() {
        val deadline = PangguaiCountdown.deadlineAfter(5_000L)
        // 逐毫秒验证：等到边界前 1ms 仍显示当前秒数，过了边界恰好减 1。
        for (now in 0L..deadline + 2_000L) {
            val before = PangguaiCountdown.remainingSeconds(deadline, now)
            val wait = PangguaiCountdown.millisUntilNextTick(deadline, now)
            if (before == 0) {
                assertEquals("剩余 0 时返回 0 (now=$now)", 0L, wait)
            } else {
                assertTrue("倒计时中应至少等 1ms (now=$now, wait=$wait)", wait >= 1L)
                assertEquals(
                    "不能提前显示更小的秒数 (now=$now, wait=$wait)",
                    before,
                    PangguaiCountdown.remainingSeconds(deadline, now + wait - 1L),
                )
                assertEquals(
                    "到边界后恰好减一秒 (now=$now, wait=$wait)",
                    before - 1,
                    PangguaiCountdown.remainingSeconds(deadline, now + wait),
                )
            }
        }
    }

    @Test
    fun simulatedTicks_countDownFromSixtyToZeroWithoutSkippingOrGoingNegative() {
        var now = 1_234L
        val deadline = PangguaiCountdown.deadlineAfter(now)
        val shown = mutableListOf(PangguaiCountdown.remainingSeconds(deadline, now))
        while (now < deadline) {
            val wait = PangguaiCountdown.millisUntilNextTick(deadline, now)
            assertTrue("倒计时未到点时应等待正数毫秒", wait > 0L)
            now += wait
            shown += PangguaiCountdown.remainingSeconds(deadline, now)
        }
        assertEquals((60 downTo 0).toList(), shown)
        assertEquals(deadline, now)
        assertEquals(0L, PangguaiCountdown.millisUntilNextTick(deadline, now))
        assertEquals(0L, PangguaiCountdown.millisUntilNextTick(deadline, now + 10_000L))
    }

    @Test
    fun schedulingDelayOrBackgroundSuspend_followsDeadlineInsteadOfDecrementingByOne() {
        val start = 1_000L
        val deadline = PangguaiCountdown.deadlineAfter(start)

        // 调度器被挂起 25.3 秒，期间一次 tick 都没执行。
        val resumedAt = start + 25_300L
        assertEquals(35, PangguaiCountdown.remainingSeconds(deadline, resumedAt))

        // 恢复后的下一次等待应对齐原来的截止时间（只差 700ms），而不是再等满 1 秒。
        val wait = PangguaiCountdown.millisUntilNextTick(deadline, resumedAt)
        assertEquals(700L, wait)
        assertEquals(34, PangguaiCountdown.remainingSeconds(deadline, resumedAt + wait))
        // 挂起更久、越过截止时间后直接归零，不回绕。
        assertEquals(0, PangguaiCountdown.remainingSeconds(deadline, deadline))
        assertEquals(0, PangguaiCountdown.remainingSeconds(deadline, deadline + 1L))
        assertEquals(0, PangguaiCountdown.remainingSeconds(deadline, deadline + 3_600_000L))
        assertEquals(0L, PangguaiCountdown.millisUntilNextTick(deadline, deadline + 3_600_000L))
    }
}
