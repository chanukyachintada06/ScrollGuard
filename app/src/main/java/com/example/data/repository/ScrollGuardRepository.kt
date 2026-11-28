package com.example.data.repository

import android.os.SystemClock
import androidx.room.withTransaction
import com.example.data.db.DailyStatEntity
import com.example.data.db.LimitRuleEntity
import com.example.data.db.LockStateEntity
import com.example.data.db.ScrollGuardDatabase
import com.example.data.db.UsageSessionEntity
import com.example.domain.model.DailyAppSummary
import com.example.domain.model.FeedType
import com.example.domain.model.LockScope
import com.example.domain.model.TrackedApp
import com.example.domain.model.UnlockPolicy
import com.example.domain.model.WeeklyDayPoint
import com.example.security.ScrollGuardBackupPayload
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class ScrollGuardRepository(
    private val database: ScrollGuardDatabase,
    private val elapsedRealtimeProvider: () -> Long = { SystemClock.elapsedRealtime() },
    private val epochTimeProvider: () -> Long = { System.currentTimeMillis() },
) {
    private val sessionDao = database.usageSessionDao()
    private val dailyStatDao = database.dailyStatDao()
    private val ruleDao = database.limitRuleDao()
    private val lockDao = database.lockStateDao()

    fun currentDateKey(epochMs: Long = epochTimeProvider()): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return fmt.format(Date(epochMs))
    }

    fun recentDateKeys(days: Int = 7): List<Pair<String, String>> {
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val labelFmt = SimpleDateFormat("EEE", Locale.US)
        val cal = Calendar.getInstance().apply {
            timeInMillis = epochTimeProvider()
            add(Calendar.DAY_OF_YEAR, -(days - 1))
        }
        return buildList {
            repeat(days) {
                val d = cal.time
                add(dateFmt.format(d) to labelFmt.format(d))
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
    }

    fun observeTodaySummary(): Flow<DailyAppSummary> {
        val today = currentDateKey()
        return dailyStatDao.observeDailyStats(today).map { stats ->
            DailyAppSummary(
                dateKey = today,
                instagramShortSeconds = stats.firstOrNull {
                    it.appPackage == TrackedApp.INSTAGRAM.packageName && it.feedType == FeedType.REELS.name
                }?.totalSeconds ?: 0,
                instagramTotalSeconds = stats.filter {
                    it.appPackage == TrackedApp.INSTAGRAM.packageName
                }.sumOf { it.totalSeconds },
                reelsCount = stats.firstOrNull {
                    it.appPackage == TrackedApp.INSTAGRAM.packageName && it.feedType == FeedType.REELS.name
                }?.totalItemsScrolled ?: 0,
                youtubeShortSeconds = stats.firstOrNull {
                    it.appPackage == TrackedApp.YOUTUBE.packageName && it.feedType == FeedType.SHORTS.name
                }?.totalSeconds ?: 0,
                youtubeTotalSeconds = stats.filter {
                    it.appPackage == TrackedApp.YOUTUBE.packageName
                }.sumOf { it.totalSeconds },
                shortsCount = stats.firstOrNull {
                    it.appPackage == TrackedApp.YOUTUBE.packageName && it.feedType == FeedType.SHORTS.name
                }?.totalItemsScrolled ?: 0,
                lockTriggers = stats.sumOf { it.lockTriggersCount },
            )
        }
    }

    fun observeWeeklyPoints(): Flow<List<WeeklyDayPoint>> {
        val keys = recentDateKeys(7)
        val startDateKey = keys.first().first
        return dailyStatDao.observeStatsSince(startDateKey).map { stats ->
            val grouped = stats.groupBy { it.dateKey }
            keys.map { (dateKey, label) ->
                val dayRows = grouped[dateKey].orEmpty()
                val reelsSec = dayRows.filter {
                    it.appPackage == TrackedApp.INSTAGRAM.packageName && it.feedType == FeedType.REELS.name
                }.sumOf { it.totalSeconds }
                val shortsSec = dayRows.filter {
                    it.appPackage == TrackedApp.YOUTUBE.packageName && it.feedType == FeedType.SHORTS.name
                }.sumOf { it.totalSeconds }
                val otherSec = dayRows.filter {
                    it.feedType == FeedType.APP_GENERAL.name
                }.sumOf { it.totalSeconds }
                WeeklyDayPoint(
                    dateKey = dateKey,
                    dayLabel = label,
                    reelsMinutes = reelsSec / 60f,
                    shortsMinutes = shortsSec / 60f,
                    otherMinutes = otherSec / 60f,
                    videosScrolled = dayRows.sumOf { it.totalItemsScrolled },
                )
            }
        }
    }

    fun observeRecentSessions(limit: Int = 100): Flow<List<UsageSessionEntity>> =
        sessionDao.observeRecentSessions(limit)

    fun observeRules(): Flow<List<LimitRuleEntity>> = ruleDao.observeAllRules()

    fun observeLocks(): Flow<List<LockStateEntity>> = lockDao.observeAllLocks()

    suspend fun seedDefaultRulesIfEmpty() {
        if (ruleDao.getAllRules().isNotEmpty()) return
        ruleDao.insertAll(defaultRules())
    }

    suspend fun upsertRule(rule: LimitRuleEntity) {
        ruleDao.upsertRule(rule)
    }

    suspend fun startSession(appPackage: String, feedType: FeedType): Long {
        val now = epochTimeProvider()
        val session = UsageSessionEntity(
            appPackage = appPackage,
            feedType = feedType.name,
            startedAtEpochMs = now,
            endedAtEpochMs = now,
            durationSeconds = 0,
            itemsScrolled = 0,
            dateKey = currentDateKey(now),
        )
        return sessionDao.insertSession(session)
    }

    suspend fun recordSessionProgress(
        sessionId: Long,
        appPackage: String,
        feedType: FeedType,
        deltaSeconds: Int,
        deltaScrolledItems: Int,
        triggeredRuleId: String? = null,
    ) {
        if (deltaSeconds <= 0 && deltaScrolledItems <= 0 && triggeredRuleId == null) return
        val now = epochTimeProvider()
        val dateKey = currentDateKey(now)

        database.withTransaction {
            val existingSession = sessionDao.getSessionById(sessionId)
            if (existingSession != null) {
                sessionDao.updateSession(
                    existingSession.copy(
                        endedAtEpochMs = now,
                        durationSeconds = existingSession.durationSeconds + deltaSeconds,
                        itemsScrolled = existingSession.itemsScrolled + deltaScrolledItems,
                        limitTriggeredRuleId = triggeredRuleId ?: existingSession.limitTriggeredRuleId,
                    )
                )
            }

            val existingStat = dailyStatDao.getStat(dateKey, appPackage, feedType.name)
            val updatedStat = if (existingStat != null) {
                existingStat.copy(
                    totalSeconds = existingStat.totalSeconds + deltaSeconds,
                    totalItemsScrolled = existingStat.totalItemsScrolled + deltaScrolledItems,
                    lockTriggersCount = existingStat.lockTriggersCount + if (triggeredRuleId != null) 1 else 0,
                )
            } else {
                DailyStatEntity(
                    dateKey = dateKey,
                    appPackage = appPackage,
                    feedType = feedType.name,
                    totalSeconds = deltaSeconds,
                    totalItemsScrolled = deltaScrolledItems,
                    lockTriggersCount = if (triggeredRuleId != null) 1 else 0,
                )
            }
            dailyStatDao.upsertStat(updatedStat)
        }
    }

    suspend fun reconcileUsageStatsFloor(
        appPackage: String,
        observedForegroundSecondsToday: Int,
    ) {
        if (observedForegroundSecondsToday <= 0) return
        val dateKey = currentDateKey()
        database.withTransaction {
            val rows = dailyStatDao.getStatsForAppOnDate(dateKey, appPackage)
            val trackedTotal = rows.sumOf { it.totalSeconds }
            val missing = observedForegroundSecondsToday - trackedTotal
            if (missing > 10) {
                val generalRow = rows.firstOrNull { it.feedType == FeedType.APP_GENERAL.name }
                val updated = if (generalRow != null) {
                    generalRow.copy(totalSeconds = generalRow.totalSeconds + missing)
                } else {
                    DailyStatEntity(
                        dateKey = dateKey,
                        appPackage = appPackage,
                        feedType = FeedType.APP_GENERAL.name,
                        totalSeconds = missing,
                        totalItemsScrolled = 0,
                        lockTriggersCount = 0,
                    )
                }
                dailyStatDao.upsertStat(updated)
            }
        }
    }

    suspend fun getSessionById(sessionId: Long): UsageSessionEntity? =
        sessionDao.getSessionById(sessionId)

    suspend fun getTodayStatsForApp(appPackage: String): List<DailyStatEntity> =
        dailyStatDao.getStatsForAppOnDate(currentDateKey(), appPackage)

    suspend fun getAllRules(): List<LimitRuleEntity> = ruleDao.getAllRules()

    suspend fun getRuleById(ruleId: String): LimitRuleEntity? = ruleDao.getRuleById(ruleId)

    suspend fun getAllLocks(): List<LockStateEntity> = lockDao.getAllLocks()

    suspend fun getLockForRule(ruleId: String): LockStateEntity? = lockDao.getLockForRule(ruleId)

    suspend fun activateLock(
        rule: LimitRuleEntity,
        reason: String,
    ): LockStateEntity {
        val nowElapsed = elapsedRealtimeProvider()
        val nowEpoch = epochTimeProvider()
        val durationMs = rule.cooldownMinutes.coerceAtLeast(1) * 60_000L
        val lock = LockStateEntity(
            ruleId = rule.id,
            appPackage = rule.targetApp,
            lockScope = rule.lockScope,
            lockedUntilElapsedMs = nowElapsed + durationMs,
            lockedUntilEpochMs = nowEpoch + durationMs,
            graceUntilElapsedMs = 0L,
            graceUntilEpochMs = 0L,
            reason = reason,
            triggeredAtEpochMs = nowEpoch,
        )
        lockDao.upsertLock(lock)
        return lock
    }

    suspend fun grantGraceExtension(ruleId: String, extensionMinutes: Int) {
        val nowElapsed = elapsedRealtimeProvider()
        val nowEpoch = epochTimeProvider()
        val rule = ruleDao.getRuleById(ruleId) ?: return
        val graceMs = extensionMinutes.coerceAtLeast(1) * 60_000L
        val updated = LockStateEntity(
            ruleId = ruleId,
            appPackage = rule.targetApp,
            lockScope = rule.lockScope,
            lockedUntilElapsedMs = 0L,
            lockedUntilEpochMs = 0L,
            graceUntilElapsedMs = nowElapsed + graceMs,
            graceUntilEpochMs = nowEpoch + graceMs,
            reason = "Extended by user",
            triggeredAtEpochMs = nowEpoch,
        )
        lockDao.upsertLock(updated)
    }

    suspend fun clearLock(ruleId: String) {
        lockDao.deleteLockForRule(ruleId)
    }

    suspend fun reconcileLocksAfterBoot() {
        val nowElapsed = elapsedRealtimeProvider()
        val nowEpoch = epochTimeProvider()
        val locks = lockDao.getAllLocks()
        for (lock in locks) {
            val remainingLockMs = (lock.lockedUntilEpochMs - nowEpoch).coerceAtLeast(0L)
            val remainingGraceMs = (lock.graceUntilEpochMs - nowEpoch).coerceAtLeast(0L)
            if (remainingLockMs == 0L && remainingGraceMs == 0L) {
                lockDao.deleteLockForRule(lock.ruleId)
            } else {
                lockDao.upsertLock(
                    lock.copy(
                        lockedUntilElapsedMs = if (remainingLockMs > 0L) nowElapsed + remainingLockMs else 0L,
                        graceUntilElapsedMs = if (remainingGraceMs > 0L) nowElapsed + remainingGraceMs else 0L,
                    )
                )
            }
        }
    }

    suspend fun exportBackupPayload(): ScrollGuardBackupPayload {
        return ScrollGuardBackupPayload(
            schemaVersion = 1,
            exportedAtEpochMs = epochTimeProvider(),
            sessions = sessionDao.getAllSessions(),
            dailyStats = dailyStatDao.getAllDailyStats(),
            rules = ruleDao.getAllRules(),
            lockStates = lockDao.getAllLocks(),
        )
    }

    suspend fun restoreBackupPayload(payload: ScrollGuardBackupPayload) {
        val nowElapsed = elapsedRealtimeProvider()
        val nowEpoch = epochTimeProvider()
        val rebasedLocks = payload.lockStates.mapNotNull { lock ->
            val remLock = (lock.lockedUntilEpochMs - nowEpoch).coerceAtLeast(0L)
            val remGrace = (lock.graceUntilEpochMs - nowEpoch).coerceAtLeast(0L)
            if (remLock == 0L && remGrace == 0L) null
            else lock.copy(
                lockedUntilElapsedMs = if (remLock > 0L) nowElapsed + remLock else 0L,
                graceUntilElapsedMs = if (remGrace > 0L) nowElapsed + remGrace else 0L,
            )
        }

        val sanitizedSessions = payload.sessions.mapNotNull { s ->
            if (TrackedApp.fromPackage(s.appPackage) == null) null
            else s.copy(
                id = 0L,
                durationSeconds = s.durationSeconds.coerceAtLeast(0),
                itemsScrolled = s.itemsScrolled.coerceAtLeast(0),
            )
        }
        val sanitizedStats = payload.dailyStats.mapNotNull { st ->
            if (TrackedApp.fromPackage(st.appPackage) == null) null
            else st.copy(
                totalSeconds = st.totalSeconds.coerceAtLeast(0),
                totalItemsScrolled = st.totalItemsScrolled.coerceAtLeast(0),
                lockTriggersCount = st.lockTriggersCount.coerceAtLeast(0),
            )
        }
        val sanitizedRules = payload.rules.mapNotNull { r ->
            if (TrackedApp.fromPackage(r.targetApp) == null) null
            else r.copy(
                lockScope = LockScope.entries.firstOrNull { it.name == r.lockScope }?.name ?: LockScope.FEED_ONLY.name,
                unlockPolicy = UnlockPolicy.entries.firstOrNull { it.name == r.unlockPolicy }?.name ?: UnlockPolicy.BOTH.name,
                dailyTimeLimitMinutes = r.dailyTimeLimitMinutes.coerceIn(0, 720),
                sessionTimeLimitMinutes = r.sessionTimeLimitMinutes.coerceIn(0, 240),
                dailyScrollLimit = r.dailyScrollLimit.coerceIn(0, 1000),
                sessionScrollLimit = r.sessionScrollLimit.coerceIn(0, 500),
                cooldownMinutes = r.cooldownMinutes.coerceIn(1, 240),
                extensionMinutes = r.extensionMinutes.coerceIn(1, 60),
            )
        }

        database.withTransaction {
            sessionDao.clearAll()
            dailyStatDao.clearAll()
            ruleDao.clearAll()
            lockDao.clearAll()

            sanitizedSessions.forEach { sessionDao.insertSession(it) }
            if (sanitizedStats.isNotEmpty()) dailyStatDao.insertAll(sanitizedStats)
            if (sanitizedRules.isNotEmpty()) ruleDao.insertAll(sanitizedRules)
            else ruleDao.insertAll(defaultRules())
            if (rebasedLocks.isNotEmpty()) lockDao.insertAll(rebasedLocks)
        }
    }

    suspend fun clearUsageHistory() {
        database.withTransaction {
            sessionDao.clearAll()
            dailyStatDao.clearAll()
        }
    }

    companion object {
        fun defaultRules(): List<LimitRuleEntity> = listOf(
            LimitRuleEntity(
                id = "rule_ig_reels",
                title = "Instagram Reels Guard",
                targetApp = TrackedApp.INSTAGRAM.packageName,
                feedType = FeedType.REELS.name,
                lockScope = LockScope.FEED_ONLY.name,
                enabled = true,
                dailyTimeLimitMinutes = 20,
                sessionTimeLimitMinutes = 10,
                dailyScrollLimit = 30,
                sessionScrollLimit = 15,
                unlockPolicy = UnlockPolicy.BOTH.name,
                cooldownMinutes = 15,
                extensionMinutes = 5,
            ),
            LimitRuleEntity(
                id = "rule_ig_full",
                title = "Instagram Full App Cap",
                targetApp = TrackedApp.INSTAGRAM.packageName,
                feedType = FeedType.APP_GENERAL.name,
                lockScope = LockScope.FULL_APP.name,
                enabled = false,
                dailyTimeLimitMinutes = 45,
                sessionTimeLimitMinutes = 20,
                dailyScrollLimit = 0,
                sessionScrollLimit = 0,
                unlockPolicy = UnlockPolicy.BIOMETRIC_OR_PIN.name,
                cooldownMinutes = 20,
                extensionMinutes = 5,
            ),
            LimitRuleEntity(
                id = "rule_yt_shorts",
                title = "YouTube Shorts Guard",
                targetApp = TrackedApp.YOUTUBE.packageName,
                feedType = FeedType.SHORTS.name,
                lockScope = LockScope.FEED_ONLY.name,
                enabled = true,
                dailyTimeLimitMinutes = 20,
                sessionTimeLimitMinutes = 10,
                dailyScrollLimit = 30,
                sessionScrollLimit = 15,
                unlockPolicy = UnlockPolicy.STRICT_COOLDOWN.name,
                cooldownMinutes = 15,
                extensionMinutes = 5,
            ),
            LimitRuleEntity(
                id = "rule_yt_full",
                title = "YouTube Full App Cap",
                targetApp = TrackedApp.YOUTUBE.packageName,
                feedType = FeedType.APP_GENERAL.name,
                lockScope = LockScope.FULL_APP.name,
                enabled = false,
                dailyTimeLimitMinutes = 60,
                sessionTimeLimitMinutes = 30,
                dailyScrollLimit = 0,
                sessionScrollLimit = 0,
                unlockPolicy = UnlockPolicy.BIOMETRIC_OR_PIN.name,
                cooldownMinutes = 20,
                extensionMinutes = 10,
            ),
        )
    }
}
