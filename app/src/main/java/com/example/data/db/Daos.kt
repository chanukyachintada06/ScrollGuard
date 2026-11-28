package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface UsageSessionDao {
    @Query("SELECT * FROM usage_sessions ORDER BY startedAtEpochMs DESC LIMIT :limit")
    fun observeRecentSessions(limit: Int = 100): Flow<List<UsageSessionEntity>>

    @Query("SELECT * FROM usage_sessions WHERE dateKey = :dateKey ORDER BY startedAtEpochMs DESC")
    fun observeSessionsForDate(dateKey: String): Flow<List<UsageSessionEntity>>

    @Query("SELECT * FROM usage_sessions ORDER BY startedAtEpochMs ASC")
    suspend fun getAllSessions(): List<UsageSessionEntity>

    @Query("SELECT * FROM usage_sessions WHERE id = :id LIMIT 1")
    suspend fun getSessionById(id: Long): UsageSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: UsageSessionEntity): Long

    @Update
    suspend fun updateSession(session: UsageSessionEntity)

    @Query("DELETE FROM usage_sessions")
    suspend fun clearAll()
}

@Dao
interface DailyStatDao {
    @Query("SELECT * FROM daily_stats WHERE dateKey = :dateKey")
    fun observeDailyStats(dateKey: String): Flow<List<DailyStatEntity>>

    @Query("SELECT * FROM daily_stats WHERE dateKey >= :startDateKey ORDER BY dateKey ASC")
    fun observeStatsSince(startDateKey: String): Flow<List<DailyStatEntity>>

    @Query("SELECT * FROM daily_stats WHERE dateKey = :dateKey AND appPackage = :appPackage AND feedType = :feedType LIMIT 1")
    suspend fun getStat(dateKey: String, appPackage: String, feedType: String): DailyStatEntity?

    @Query("SELECT * FROM daily_stats WHERE dateKey = :dateKey AND appPackage = :appPackage")
    suspend fun getStatsForAppOnDate(dateKey: String, appPackage: String): List<DailyStatEntity>

    @Query("SELECT * FROM daily_stats")
    suspend fun getAllDailyStats(): List<DailyStatEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStat(stat: DailyStatEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(stats: List<DailyStatEntity>)

    @Query("DELETE FROM daily_stats")
    suspend fun clearAll()
}

@Dao
interface LimitRuleDao {
    @Query("SELECT * FROM limit_rules ORDER BY id ASC")
    fun observeAllRules(): Flow<List<LimitRuleEntity>>

    @Query("SELECT * FROM limit_rules")
    suspend fun getAllRules(): List<LimitRuleEntity>

    @Query("SELECT * FROM limit_rules WHERE id = :id LIMIT 1")
    suspend fun getRuleById(id: String): LimitRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRule(rule: LimitRuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rules: List<LimitRuleEntity>)

    @Query("DELETE FROM limit_rules")
    suspend fun clearAll()
}

@Dao
interface LockStateDao {
    @Query("SELECT * FROM lock_states")
    fun observeAllLocks(): Flow<List<LockStateEntity>>

    @Query("SELECT * FROM lock_states")
    suspend fun getAllLocks(): List<LockStateEntity>

    @Query("SELECT * FROM lock_states WHERE ruleId = :ruleId LIMIT 1")
    suspend fun getLockForRule(ruleId: String): LockStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLock(lock: LockStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(locks: List<LockStateEntity>)

    @Query("DELETE FROM lock_states WHERE ruleId = :ruleId")
    suspend fun deleteLockForRule(ruleId: String)

    @Query("DELETE FROM lock_states")
    suspend fun clearAll()
}
