package com.example

import com.example.data.db.DailyStatEntity
import com.example.data.db.LimitRuleEntity
import com.example.data.db.UsageSessionEntity
import com.example.domain.model.FeedType
import com.example.domain.model.LockScope
import com.example.domain.model.TrackedApp
import com.example.domain.model.UnlockPolicy
import com.example.security.EncryptedBackupManager
import com.example.security.ScrollGuardBackupPayload
import com.example.security.SecurityVault
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.AEADBadTagException

class SecurityAndBackupTest {

    @Test
    fun `backup encrypts and decrypts payload with valid passphrase`() {
        val manager = EncryptedBackupManager()
        val payload = ScrollGuardBackupPayload(
            schemaVersion = 1,
            exportedAtEpochMs = 1_750_000_000_000L,
            sessions = listOf(
                UsageSessionEntity(
                    id = 1L,
                    appPackage = TrackedApp.INSTAGRAM.packageName,
                    feedType = FeedType.REELS.name,
                    startedAtEpochMs = 1_750_000_000_000L,
                    endedAtEpochMs = 1_750_000_120_000L,
                    durationSeconds = 120,
                    itemsScrolled = 9,
                    dateKey = "2026-11-28",
                    limitTriggeredRuleId = null,
                )
            ),
            dailyStats = listOf(
                DailyStatEntity(
                    dateKey = "2026-11-28",
                    appPackage = TrackedApp.INSTAGRAM.packageName,
                    feedType = FeedType.REELS.name,
                    totalSeconds = 120,
                    totalItemsScrolled = 9,
                    lockTriggersCount = 0,
                )
            ),
            rules = listOf(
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
                )
            ),
            lockStates = emptyList(),
        )

        val archive = manager.encryptPayload(payload, "CorrectHorseBattery9!".toCharArray())
        val restored = manager.decryptPayload(archive, "CorrectHorseBattery9!".toCharArray())
        assertEquals(1, restored.sessions.size)
        assertEquals(9, restored.sessions.first().itemsScrolled)
        assertEquals("rule_ig_reels", restored.rules.first().id)
    }

    @Test(expected = AEADBadTagException::class)
    fun `backup rejects wrong passphrase via GCM tag`() {
        val manager = EncryptedBackupManager()
        val payload = ScrollGuardBackupPayload(
            schemaVersion = 1,
            exportedAtEpochMs = 1_750_000_000_000L,
            sessions = emptyList(),
            dailyStats = emptyList(),
            rules = emptyList(),
            lockStates = emptyList(),
        )
        val archive = manager.encryptPayload(payload, "StrongPass123".toCharArray())
        manager.decryptPayload(archive, "WrongPass123!".toCharArray())
    }

    @Test(expected = AEADBadTagException::class)
    fun `backup rejects tampered ciphertext`() {
        val manager = EncryptedBackupManager()
        val payload = ScrollGuardBackupPayload(
            schemaVersion = 1,
            exportedAtEpochMs = 1_750_000_000_000L,
            sessions = emptyList(),
            dailyStats = emptyList(),
            rules = emptyList(),
            lockStates = emptyList(),
        )
        val archive = manager.encryptPayload(payload, "StrongPass123".toCharArray())
        archive[archive.lastIndex] = (archive.last().toInt() xor 0xFF).toByte()
        manager.decryptPayload(archive, "StrongPass123".toCharArray())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `backup rejects short passphrase`() {
        val manager = EncryptedBackupManager()
        val payload = ScrollGuardBackupPayload(
            schemaVersion = 1,
            exportedAtEpochMs = 1_750_000_000_000L,
            sessions = emptyList(),
            dailyStats = emptyList(),
            rules = emptyList(),
            lockStates = emptyList(),
        )
        manager.encryptPayload(payload, "short".toCharArray())
    }

    @Test
    fun `pin format validation enforces 4 to 8 numeric digits`() {
        assertFalse(SecurityVault.isValidPinFormat(""))
        assertFalse(SecurityVault.isValidPinFormat("123"))
        assertFalse(SecurityVault.isValidPinFormat("123456789"))
        assertFalse(SecurityVault.isValidPinFormat("12ab"))
        assertTrue(SecurityVault.isValidPinFormat("4826"))
        assertTrue(SecurityVault.isValidPinFormat("482619"))
    }
}
