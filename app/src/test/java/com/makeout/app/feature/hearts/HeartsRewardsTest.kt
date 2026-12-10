package com.makeout.app.feature.hearts

import com.makeout.app.ads.PlayBillingManager
import com.makeout.app.domain.model.DailyRewardDay
import com.makeout.app.domain.model.DailyRewardState
import com.makeout.app.domain.model.DailyRewardStatus
import com.makeout.app.domain.model.HeartWallet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class HeartsRewardsTest {

    private fun status(
        days: List<DailyRewardDay>,
        completed: Boolean = false,
        eligible: Boolean = true,
    ) = DailyRewardStatus(
        eligible = eligible,
        reason = if (eligible) null else "Complete your profile",
        currentDay = days.count { it.state == DailyRewardState.CLAIMED },
        lastClaimedAt = null,
        nextAvailableAt = null,
        completed = completed,
        claimedHearts = days.filter { it.state == DailyRewardState.CLAIMED }.sumOf { it.hearts },
        totalHearts = days.sumOf { it.hearts },
        days = days,
    )

    private fun track(claimed: Int): List<DailyRewardDay> {
        val amounts = listOf(50, 20, 20, 20, 20, 20, 20)
        return amounts.mapIndexed { index, hearts ->
            val day = index + 1
            DailyRewardDay(
                day = day,
                hearts = hearts,
                state = when {
                    day <= claimed -> DailyRewardState.CLAIMED
                    day == claimed + 1 -> DailyRewardState.AVAILABLE
                    else -> DailyRewardState.UPCOMING
                },
            )
        }
    }

    @Test
    fun `welcome track is 170 Hearts with 50 on day one`() {
        val days = track(0)
        assertEquals(170, days.sumOf { it.hearts })
        assertEquals(50, days.first().hearts)
        assertEquals(listOf(20, 20, 20, 20, 20, 20), days.drop(1).map { it.hearts })
    }

    @Test
    fun `claimed count and next day follow the server states`() {
        val threeClaimed = status(track(3))
        assertEquals(3, threeClaimed.claimedCount)
        assertEquals(4, threeClaimed.nextDay?.day)
        assertEquals(20, threeClaimed.nextHearts)
        assertEquals(90, threeClaimed.claimedHearts)
    }

    @Test
    fun `day one is available before any claim`() {
        val fresh = status(track(0))
        assertEquals(1, fresh.nextDay?.day)
        assertEquals(50, fresh.nextHearts)
        assertEquals(0, fresh.claimedCount)
    }

    @Test
    fun `ineligible track offers no claimable day`() {
        val days = track(0).map { it.copy(state = DailyRewardState.UPCOMING) }
        val ineligible = status(days, eligible = false)
        assertNull(ineligible.nextDay)
        assertFalse(ineligible.eligible)
    }

    @Test
    fun `completed track has no available day`() {
        val days = track(7).map { it.copy(state = DailyRewardState.CLAIMED) }
        val complete = status(days, completed = true)
        assertNull(complete.nextDay)
        assertEquals(7, complete.claimedCount)
        assertEquals(170, complete.claimedHearts)
        assertTrue(complete.completed)
    }

    @Test
    fun `ad cap uses the server daily limit`() {
        fun wallet(rewardsToday: Int, limit: Int?) = HeartWallet(
            balance = 10,
            lifetimeEarned = 10,
            lifetimeSpent = 0,
            earnedToday = 0,
            dailyLimit = limit,
            features = emptyList(),
            transactions = emptyList(),
            unlockedUserIds = emptySet(),
            rewardsToday = rewardsToday,
        )

        assertFalse(wallet(0, null).adLimitReached)
        assertFalse(wallet(2, 3).adLimitReached)
        assertTrue(wallet(3, 3).adLimitReached)
    }

    @Test
    fun `play account binding is a stable sha256`() {
        val a = PlayBillingManager.accountBinding("user-a")
        val b = PlayBillingManager.accountBinding("user-a")
        val c = PlayBillingManager.accountBinding("user-b")

        assertEquals(a, b)
        assertEquals(64, a.length)
        assertTrue(a.matches(Regex("[0-9a-f]{64}")))
        assertTrue(a != c)
    }

    @Test
    fun `daily status carries the server timestamps verbatim`() {
        val at = Instant.parse("2026-12-05T10:00:00Z")
        val value = DailyRewardStatus(
            eligible = true,
            reason = null,
            currentDay = 1,
            lastClaimedAt = at,
            nextAvailableAt = at.plusSeconds(86_400),
            completed = false,
            claimedHearts = 50,
            totalHearts = 170,
            days = track(1),
        )
        assertEquals(at, value.lastClaimedAt)
        assertEquals(at.plusSeconds(86_400), value.nextAvailableAt)
    }
}
