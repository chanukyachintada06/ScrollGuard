package com.example

import com.example.data.db.DailyStatEntity
import com.example.data.db.LimitRuleEntity
import com.example.data.db.LockStateEntity
import com.example.data.db.UsageSessionEntity
import com.example.domain.model.FeedType
import com.example.domain.model.LockScope
import com.example.domain.model.TrackedApp
import com.example.domain.model.UnlockPolicy
import com.example.monitor.EvaluationOutcome
import com.example.monitor.FeedDetector
import com.example.monitor.LimitEvaluator
import com.example.monitor.UiNodeSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MonitorLogicTest {

    @Test
    fun `feed detector distinguishes reels and shorts from general app screens`() {
        val reelsNodes = listOf(
            UiNodeSnapshot(
                viewId = "com.instagram.android:id/clips_viewer_view_pager",
                className = "androidx.viewpager2.widget.ViewPager2",
                text = "",
                contentDescription = "",
                isSelected = false,
                isScrollable = true,
                heightRatio = 0.95f,
            )
        )
        val igReels = FeedDetector.detectFromNodes(TrackedApp.INSTAGRAM.packageName, reelsNodes)
        assertEquals(FeedType.REELS, igReels?.feedType)

        val igDmNodes = listOf(
            UiNodeSnapshot(
                viewId = "com.instagram.android:id/direct_thread_list",
                className = "androidx.recyclerview.widget.RecyclerView",
                text = "Messages",
                contentDescription = "",
                isSelected = false,
                isScrollable = true,
                heightRatio = 0.8f,
            )
        )
        val igGeneral = FeedDetector.detectFromNodes(TrackedApp.INSTAGRAM.packageName, igDmNodes)
        assertEquals(FeedType.APP_GENERAL, igGeneral?.feedType)

        val ytShortsNodes = listOf(
            UiNodeSnapshot(
                viewId = "com.google.android.youtube:id/reel_recycler",
                className = "androidx.recyclerview.widget.RecyclerView",
                text = "",
                contentDescription = "",
                isSelected = false,
                isScrollable = true,
                heightRatio = 0.96f,
            )
        )
        val ytShorts = FeedDetector.detectFromNodes(TrackedApp.YOUTUBE.packageName, ytShortsNodes)
        assertEquals(FeedType.SHORTS, ytShorts?.feedType)
    }

    @Test
    fun `limit evaluator enforces feed-only lock without blocking general app`() {
        val reelsRule = LimitRuleEntity(
            id = "rule_ig_reels",
            title = "Instagram Reels Guard",
            targetApp = TrackedApp.INSTAGRAM.packageName,
            feedType = FeedType.REELS.name,
            lockScope = LockScope.FEED_ONLY.name,
            enabled = true,
            dailyTimeLimitMinutes = 10,
            sessionTimeLimitMinutes = 5,
            dailyScrollLimit = 20,
            sessionScrollLimit = 10,
            unlockPolicy = UnlockPolicy.STRICT_COOLDOWN.name,
            cooldownMinutes = 15,
            extensionMinutes = 5,
        )

        val stats = listOf(
            DailyStatEntity(
                dateKey = "2026-11-28",
                appPackage = TrackedApp.INSTAGRAM.packageName,
                feedType = FeedType.REELS.name,
                totalSeconds = 620,
                totalItemsScrolled = 12,
                lockTriggersCount = 0,
            )
        )

        val outcomeReels = LimitEvaluator.evaluate(
            appPackage = TrackedApp.INSTAGRAM.packageName,
            currentFeed = FeedType.REELS,
            rules = listOf(reelsRule),
            todayStats = stats,
            activeSession = UsageSessionEntity(
                id = 1L,
                appPackage = TrackedApp.INSTAGRAM.packageName,
                feedType = FeedType.REELS.name,
                startedAtEpochMs = 1000L,
                endedAtEpochMs = 2000L,
                durationSeconds = 100,
                itemsScrolled = 3,
                dateKey = "2026-11-28",
            ),
            existingLocks = emptyList(),
            nowElapsedMs = 50_000L,
            nowEpochMs = 1_750_000_000_000L,
        )
        assertTrue(outcomeReels is EvaluationOutcome.TriggerNewLock)

        val outcomeGeneral = LimitEvaluator.evaluate(
            appPackage = TrackedApp.INSTAGRAM.packageName,
            currentFeed = FeedType.APP_GENERAL,
            rules = listOf(reelsRule),
            todayStats = stats,
            activeSession = null,
            existingLocks = emptyList(),
            nowElapsedMs = 50_000L,
            nowEpochMs = 1_750_000_000_000L,
        )
        assertEquals(EvaluationOutcome.Allow, outcomeGeneral)
    }

    @Test
    fun `limit evaluator enforces active lock until monotonic and epoch timers expire`() {
        val fullAppRule = LimitRuleEntity(
            id = "rule_yt_full",
            title = "YouTube Full App Cap",
            targetApp = TrackedApp.YOUTUBE.packageName,
            feedType = FeedType.APP_GENERAL.name,
            lockScope = LockScope.FULL_APP.name,
            enabled = true,
            dailyTimeLimitMinutes = 60,
            sessionTimeLimitMinutes = 30,
            dailyScrollLimit = 0,
            sessionScrollLimit = 0,
            unlockPolicy = UnlockPolicy.BIOMETRIC_OR_PIN.name,
            cooldownMinutes = 20,
            extensionMinutes = 5,
        )
        val lock = LockStateEntity(
            ruleId = "rule_yt_full",
            appPackage = TrackedApp.YOUTUBE.packageName,
            lockScope = LockScope.FULL_APP.name,
            lockedUntilElapsedMs = 100_000L,
            lockedUntilEpochMs = 2_000_000_000L,
            graceUntilElapsedMs = 0L,
            graceUntilEpochMs = 0L,
            reason = "Daily time limit reached",
            triggeredAtEpochMs = 1_999_000_000L,
        )

        // Even if user changes system epoch clock backwards/forwards, monotonic elapsedMs keeps lock active!
        val outcomeClockTampered = LimitEvaluator.evaluate(
            appPackage = TrackedApp.YOUTUBE.packageName,
            currentFeed = FeedType.APP_GENERAL,
            rules = listOf(fullAppRule),
            todayStats = emptyList(),
            activeSession = null,
            existingLocks = listOf(lock),
            nowElapsedMs = 50_000L,
            nowEpochMs = 9_999_999_999L,
        )
        assertTrue(outcomeClockTampered is EvaluationOutcome.EnforceExistingLock)

        // With active grace extension, user is temporarily allowed
        val graceLock = lock.copy(
            graceUntilElapsedMs = 80_000L,
            graceUntilEpochMs = 2_500_000_000L,
        )
        val outcomeGrace = LimitEvaluator.evaluate(
            appPackage = TrackedApp.YOUTUBE.packageName,
            currentFeed = FeedType.SHORTS,
            rules = listOf(fullAppRule),
            todayStats = emptyList(),
            activeSession = null,
            existingLocks = listOf(graceLock),
            nowElapsedMs = 60_000L,
            nowEpochMs = 2_100_000_000L,
        )
        assertEquals(EvaluationOutcome.Allow, outcomeGrace)

        // Clock-rollback bypass check: once monotonic graceUntilElapsedMs expires,
        // rolling system epoch clock backwards must NOT keep grace active.
        val outcomeRollbackBypassAttempt = LimitEvaluator.evaluate(
            appPackage = TrackedApp.YOUTUBE.packageName,
            currentFeed = FeedType.SHORTS,
            rules = listOf(fullAppRule),
            todayStats = emptyList(),
            activeSession = null,
            existingLocks = listOf(graceLock),
            nowElapsedMs = 85_000L,
            nowEpochMs = 1_000_000_000L,
        )
        assertTrue(outcomeRollbackBypassAttempt is EvaluationOutcome.EnforceExistingLock)
    }

    @Test
    fun `feed detector ignores comment sheets and non-pager scroll events`() {
        val commentNodes = listOf(
            UiNodeSnapshot(
                viewId = "com.instagram.android:id/clips_viewer_view_pager",
                className = "androidx.viewpager2.widget.ViewPager2",
                text = "",
                contentDescription = "",
                isSelected = false,
                isScrollable = true,
                heightRatio = 0.95f,
            ),
            UiNodeSnapshot(
                viewId = "com.instagram.android:id/comment_list_recycler_view",
                className = "androidx.recyclerview.widget.RecyclerView",
                text = "",
                contentDescription = "",
                isSelected = false,
                isScrollable = true,
                heightRatio = 0.60f,
            ),
            UiNodeSnapshot(
                viewId = "com.instagram.android:id/clips_author_username",
                className = "android.widget.TextView",
                text = "0:14 / 0:59",
                contentDescription = "",
                isSelected = false,
                isScrollable = false,
                heightRatio = 0.05f,
            ),
        )
        val detection = FeedDetector.detectFromNodes(TrackedApp.INSTAGRAM.packageName, commentNodes)!!
        assertTrue(detection.isOverlaySheetOpen)
        assertEquals("", detection.contentSignature)
        assertEquals(
            false,
            FeedDetector.isMainPagerScrollEvent(
                sourceViewId = "com.instagram.android:id/comment_list_recycler_view",
                sourceClassName = "androidx.recyclerview.widget.RecyclerView",
            )
        )
        assertTrue(
            FeedDetector.isMainPagerScrollEvent(
                sourceViewId = "com.instagram.android:id/clips_viewer_view_pager",
                sourceClassName = "androidx.viewpager2.widget.ViewPager2",
            )
        )
    }
}
