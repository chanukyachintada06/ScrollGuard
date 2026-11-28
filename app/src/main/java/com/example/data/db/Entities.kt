package com.example.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
@Entity(
    tableName = "usage_sessions",
    indices = [
        Index(value = ["dateKey"]),
        Index(value = ["appPackage", "feedType"]),
    ]
)
data class UsageSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val appPackage: String,
    val feedType: String,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val durationSeconds: Int,
    val itemsScrolled: Int,
    val dateKey: String,
    val limitTriggeredRuleId: String? = null,
)

@JsonClass(generateAdapter = true)
@Entity(
    tableName = "daily_stats",
    primaryKeys = ["dateKey", "appPackage", "feedType"]
)
data class DailyStatEntity(
    val dateKey: String,
    val appPackage: String,
    val feedType: String,
    val totalSeconds: Int,
    val totalItemsScrolled: Int,
    val lockTriggersCount: Int,
)

@JsonClass(generateAdapter = true)
@Entity(tableName = "limit_rules")
data class LimitRuleEntity(
    @PrimaryKey val id: String,
    val title: String,
    val targetApp: String,
    val feedType: String,
    val lockScope: String,
    val enabled: Boolean,
    val dailyTimeLimitMinutes: Int,
    val sessionTimeLimitMinutes: Int,
    val dailyScrollLimit: Int,
    val sessionScrollLimit: Int,
    val unlockPolicy: String,
    val cooldownMinutes: Int,
    val extensionMinutes: Int,
)

@JsonClass(generateAdapter = true)
@Entity(tableName = "lock_states")
data class LockStateEntity(
    @PrimaryKey val ruleId: String,
    val appPackage: String,
    val lockScope: String,
    val lockedUntilElapsedMs: Long,
    val lockedUntilEpochMs: Long,
    val graceUntilElapsedMs: Long,
    val graceUntilEpochMs: Long,
    val reason: String,
    val triggeredAtEpochMs: Long,
)
