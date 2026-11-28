package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ScrollGuardApp
import com.example.data.db.LimitRuleEntity
import com.example.data.db.LockStateEntity
import com.example.data.db.UsageSessionEntity
import com.example.domain.model.DailyAppSummary
import com.example.domain.model.DashboardTimeframe
import com.example.domain.model.PermissionHealth
import com.example.domain.model.WeeklyDayPoint
import com.example.monitor.PermissionHelper
import com.example.monitor.ShortFormMonitorService
import com.example.security.SecurityVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class BackupStatus {
    data object Idle : BackupStatus()
    data class Working(val message: String) : BackupStatus()
    data class Success(val message: String) : BackupStatus()
    data class Error(val message: String) : BackupStatus()
}

data class MainUiState(
    val onboardingCompleted: Boolean = false,
    val pinConfigured: Boolean = false,
    val biometricEnabled: Boolean = false,
    val settingsLockEnabled: Boolean = true,
    val hardwareKeystoreReady: Boolean = false,
    val serviceRunning: Boolean = false,
    val permissionHealth: PermissionHealth = PermissionHealth(false, false, false, false, false),
    val selectedTimeframe: DashboardTimeframe = DashboardTimeframe.DAILY,
    val todaySummary: DailyAppSummary = DailyAppSummary(""),
    val weeklyPoints: List<WeeklyDayPoint> = emptyList(),
    val recentSessions: List<UsageSessionEntity> = emptyList(),
    val rules: List<LimitRuleEntity> = emptyList(),
    val activeLocks: List<LockStateEntity> = emptyList(),
    val backupStatus: BackupStatus = BackupStatus.Idle,
)

private data class VaultFlags(
    val onboardingCompleted: Boolean,
    val pinConfigured: Boolean,
    val biometricEnabled: Boolean,
    val settingsLockEnabled: Boolean,
    val hardwareKeystoreReady: Boolean,
    val serviceRunning: Boolean,
    val permissionHealth: PermissionHealth,
    val selectedTimeframe: DashboardTimeframe,
    val backupStatus: BackupStatus,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ScrollGuardApp
    private val repository = app.repository
    private val vault = app.securityVault
    private val backupManager = app.backupManager

    private val localState = MutableStateFlow(
        VaultFlags(
            onboardingCompleted = vault.isOnboardingCompleted(),
            pinConfigured = vault.isPinConfigured(),
            biometricEnabled = vault.isBiometricEnabled(),
            settingsLockEnabled = vault.isSettingsLockEnabled(),
            hardwareKeystoreReady = vault.isHardwareKeystoreAvailable(),
            serviceRunning = ShortFormMonitorService.isServiceRunning,
            permissionHealth = PermissionHelper.checkHealth(application),
            selectedTimeframe = DashboardTimeframe.DAILY,
            backupStatus = BackupStatus.Idle,
        )
    )

    val uiState: StateFlow<MainUiState> = combine(
        localState,
        repository.observeTodaySummary(),
        repository.observeWeeklyPoints(),
        repository.observeRecentSessions(100),
        repository.observeRules(),
        repository.observeLocks(),
    ) { values ->
        val flags = values[0] as VaultFlags
        @Suppress("UNCHECKED_CAST")
        val weekly = values[2] as List<WeeklyDayPoint>
        @Suppress("UNCHECKED_CAST")
        val sessions = values[3] as List<UsageSessionEntity>
        @Suppress("UNCHECKED_CAST")
        val rules = values[4] as List<LimitRuleEntity>
        @Suppress("UNCHECKED_CAST")
        val locks = values[5] as List<LockStateEntity>
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowEpoch = System.currentTimeMillis()
        val currentLocks = locks.filter {
            it.lockedUntilElapsedMs > nowElapsed || it.lockedUntilEpochMs > nowEpoch
        }

        MainUiState(
            onboardingCompleted = flags.onboardingCompleted,
            pinConfigured = flags.pinConfigured,
            biometricEnabled = flags.biometricEnabled,
            settingsLockEnabled = flags.settingsLockEnabled,
            hardwareKeystoreReady = flags.hardwareKeystoreReady,
            serviceRunning = flags.serviceRunning,
            permissionHealth = flags.permissionHealth,
            selectedTimeframe = flags.selectedTimeframe,
            todaySummary = values[1] as DailyAppSummary,
            weeklyPoints = weekly,
            recentSessions = sessions,
            rules = rules,
            activeLocks = currentLocks,
            backupStatus = flags.backupStatus,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MainUiState(
            onboardingCompleted = vault.isOnboardingCompleted(),
            pinConfigured = vault.isPinConfigured(),
            biometricEnabled = vault.isBiometricEnabled(),
            settingsLockEnabled = vault.isSettingsLockEnabled(),
        ),
    )

    fun refreshEnvironmentStatus() {
        localState.update {
            it.copy(
                serviceRunning = ShortFormMonitorService.isServiceRunning,
                permissionHealth = PermissionHelper.checkHealth(app),
                hardwareKeystoreReady = vault.isHardwareKeystoreAvailable(),
                pinConfigured = vault.isPinConfigured(),
                biometricEnabled = vault.isBiometricEnabled(),
                settingsLockEnabled = vault.isSettingsLockEnabled(),
                onboardingCompleted = vault.isOnboardingCompleted(),
            )
        }
    }

    fun selectTimeframe(timeframe: DashboardTimeframe) {
        localState.update { it.copy(selectedTimeframe = timeframe) }
    }

    fun configurePinAndFinishOnboarding(pin: String, enableBiometric: Boolean): Boolean {
        val saved = vault.setPin(pin)
        if (!saved) return false
        vault.setBiometricEnabled(enableBiometric)
        vault.setOnboardingCompleted(true)
        refreshEnvironmentStatus()
        return true
    }

    fun updatePin(newPin: String): Boolean {
        val saved = vault.setPin(newPin)
        if (saved) refreshEnvironmentStatus()
        return saved
    }

    fun setBiometricEnabled(enabled: Boolean) {
        vault.setBiometricEnabled(enabled)
        refreshEnvironmentStatus()
    }

    fun setSettingsLockEnabled(enabled: Boolean) {
        vault.setSettingsLockEnabled(enabled)
        refreshEnvironmentStatus()
    }

    fun verifyPin(candidate: String): SecurityVault.PinCheckResult = vault.verifyPin(candidate)

    fun saveRule(rule: LimitRuleEntity) {
        viewModelScope.launch {
            repository.upsertRule(rule)
        }
    }

    fun clearLock(ruleId: String) {
        viewModelScope.launch {
            repository.clearLock(ruleId)
        }
    }

    fun clearUsageHistory() {
        viewModelScope.launch {
            repository.clearUsageHistory()
        }
    }

    fun exportEncryptedBackup(uri: Uri, passphrase: String) {
        viewModelScope.launch {
            localState.update { it.copy(backupStatus = BackupStatus.Working("Encrypting and exporting archive...")) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val payload = repository.exportBackupPayload()
                    val chars = passphrase.toCharArray()
                    try {
                        backupManager.exportToUri(uri, payload, chars)
                    } finally {
                        chars.fill('\u0000')
                    }
                }
            }
            localState.update { state ->
                state.copy(
                    backupStatus = result.fold(
                        onSuccess = {
                            BackupStatus.Success("Encrypted backup saved. Upload or keep it safe in your Google Drive.")
                        },
                        onFailure = { err ->
                            BackupStatus.Error(err.message ?: "Export failed.")
                        }
                    )
                )
            }
        }
    }

    fun importEncryptedBackup(uri: Uri, passphrase: String) {
        viewModelScope.launch {
            localState.update { it.copy(backupStatus = BackupStatus.Working("Decrypting and verifying archive...")) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val chars = passphrase.toCharArray()
                    val payload = try {
                        backupManager.importFromUri(uri, chars)
                    } finally {
                        chars.fill('\u0000')
                    }
                    repository.restoreBackupPayload(payload)
                    payload
                }
            }
            localState.update { state ->
                state.copy(
                    backupStatus = result.fold(
                        onSuccess = { payload ->
                            BackupStatus.Success(
                                "Restored ${payload.sessions.size} sessions and ${payload.rules.size} rules."
                            )
                        },
                        onFailure = { err ->
                            BackupStatus.Error(
                                err.message ?: "Decryption failed. Check your backup passphrase and file."
                            )
                        }
                    )
                )
            }
        }
    }

    fun clearBackupStatus() {
        localState.update { it.copy(backupStatus = BackupStatus.Idle) }
    }
}
