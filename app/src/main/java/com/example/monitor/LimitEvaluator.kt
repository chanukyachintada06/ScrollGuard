package com.example.monitor

import com.example.data.db.DailyStatEntity
import com.example.data.db.LimitRuleEntity
import com.example.data.db.LockStateEntity
import com.example.data.db.UsageSessionEntity
import com.example.domain.model.FeedType
import com.example.domain.model.LockScope

sealed class EvaluationOutcome {
    data object Allow : EvaluationOutcome()
    data class EnforceExistingLock(
        val rule: LimitRuleEntity,
        val lockState: LockStateEntity,
    ) : EvaluationOutcome()

    data class TriggerNewLock(
        val rule: LimitRuleEntity,
        val reason: String,
    ) : EvaluationOutcome()
}

object LimitEvaluator {
    fun evaluate(
        appPackage: String,
        currentFeed: FeedType,
        rules: List<LimitRuleEntity>,
        todayStats: List<DailyStatEntity>,
        activeSession: UsageSessionEntity?,
        existingLocks: List<LockStateEntity>,
        nowElapsedMs: Long,
        nowEpochMs: Long,
    ): EvaluationOutcome {
        val applicableRules = rules.filter { rule ->
            rule.enabled &&
                rule.targetApp == appPackage &&
                ruleMatchesContext(rule, currentFeed)
        }

        for (rule in applicableRules) {
            val lock = existingLocks.firstOrNull { it.ruleId == rule.id }
            if (lock != null) {
                val inGrace = lock.graceUntilElapsedMs > nowElapsedMs
                if (inGrace) {
                    continue
                }
                val stillLocked = lock.lockedUntilElapsedMs > nowElapsedMs || lock.lockedUntilEpochMs > nowEpochMs
                if (stillLocked) {
                    return EvaluationOutcome.EnforceExistingLock(rule, lock)
                }
            }

            val relevantStats = if (rule.lockScope == LockScope.FULL_APP.name) {
                todayStats.filter { it.appPackage == appPackage }
            } else {
                todayStats.filter { it.appPackage == appPackage && it.feedType == rule.feedType }
            }

            val dailySeconds = relevantStats.sumOf { it.totalSeconds }
            val dailyScrolled = relevantStats.sumOf { it.totalItemsScrolled }

            val sessionSeconds = if (activeSession != null &&
                activeSession.appPackage == appPackage &&
                (rule.lockScope == LockScope.FULL_APP.name || activeSession.feedType == rule.feedType)
            ) {
                activeSession.durationSeconds
            } else 0

            val sessionScrolled = if (activeSession != null &&
                activeSession.appPackage == appPackage &&
                (rule.lockScope == LockScope.FULL_APP.name || activeSession.feedType == rule.feedType)
            ) {
                activeSession.itemsScrolled
            } else 0

            if (rule.dailyTimeLimitMinutes > 0 && dailySeconds >= rule.dailyTimeLimitMinutes * 60) {
                return EvaluationOutcome.TriggerNewLock(
                    rule = rule,
                    reason = "Daily time limit of ${rule.dailyTimeLimitMinutes} min reached"
                )
            }
            if (rule.sessionTimeLimitMinutes > 0 && sessionSeconds >= rule.sessionTimeLimitMinutes * 60) {
                return EvaluationOutcome.TriggerNewLock(
                    rule = rule,
                    reason = "Session time limit of ${rule.sessionTimeLimitMinutes} min reached"
                )
            }
            if (rule.dailyScrollLimit > 0 && dailyScrolled >= rule.dailyScrollLimit) {
                return EvaluationOutcome.TriggerNewLock(
                    rule = rule,
                    reason = "Daily limit of ${rule.dailyScrollLimit} videos reached"
                )
            }
            if (rule.sessionScrollLimit > 0 && sessionScrolled >= rule.sessionScrollLimit) {
                return EvaluationOutcome.TriggerNewLock(
                    rule = rule,
                    reason = "Session limit of ${rule.sessionScrollLimit} videos reached"
                )
            }
        }

        return EvaluationOutcome.Allow
    }

    private fun ruleMatchesContext(rule: LimitRuleEntity, currentFeed: FeedType): Boolean {
        return when (rule.lockScope) {
            LockScope.FULL_APP.name -> true
            LockScope.FEED_ONLY.name -> rule.feedType == currentFeed.name
            else -> false
        }
    }
}
