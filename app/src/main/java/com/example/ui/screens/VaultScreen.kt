package com.example.ui.screens

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.monitor.PermissionHelper
import com.example.security.EncryptedBackupManager
import com.example.security.SecurityVault
import com.example.ui.components.HairlineCard
import com.example.ui.components.PinChallengeDialog
import com.example.ui.components.canUseBiometrics
import com.example.ui.viewmodel.BackupStatus
import com.example.ui.viewmodel.MainUiState

@Composable
fun VaultScreen(
    state: MainUiState,
    onExportBackup: (Uri, String) -> Unit,
    onImportBackup: (Uri, String) -> Unit,
    onClearBackupStatus: () -> Unit,
    onUpdatePin: (String) -> Boolean,
    onSetBiometricEnabled: (Boolean) -> Unit,
    onSetSettingsLockEnabled: (Boolean) -> Unit,
    onVerifyPin: (String) -> SecurityVault.PinCheckResult,
    onClearUsageHistory: () -> Unit,
    onRefreshStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val biometricSupported = remember(context) { canUseBiometrics(context) }

    var showExportPassphraseDialog by remember { mutableStateOf(false) }
    var pendingExportPassphrase by remember { mutableStateOf<String?>(null) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var showChangePinDialog by remember { mutableStateOf(false) }
    var pendingAuthAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val pass = pendingExportPassphrase
        pendingExportPassphrase = null
        if (uri != null && !pass.isNullOrEmpty()) {
            onExportBackup(uri, pass)
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingRestoreUri = uri
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onRefreshStatus()
    }

    fun requireAuthIfEnabled(action: () -> Unit) {
        if (state.settingsLockEnabled && state.pinConfigured) {
            pendingAuthAction = action
        } else {
            action()
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = "Vault & Device Readiness",
                    style = MaterialTheme.typography.headlineMedium,
                )

                // Encrypted Google Drive Backup Card
                HairlineCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = "Encrypted Google Drive backup",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Encrypted Google Drive Backup",
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Exports an AES-256-GCM passphrase-encrypted .sguard archive via Android's Storage Picker so you can save directly into your Google Drive without granting network access to ScrollGuard.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    when (val status = state.backupStatus) {
                        BackupStatus.Idle -> Unit
                        is BackupStatus.Working -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(bottom = 12.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(status.message, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        is BackupStatus.Success -> {
                            StatusNotice(
                                text = status.message,
                                isError = false,
                                onDismiss = onClearBackupStatus,
                            )
                        }
                        is BackupStatus.Error -> {
                            StatusNotice(
                                text = status.message,
                                isError = true,
                                onDismiss = onClearBackupStatus,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { showExportPassphraseDialog = true },
                            enabled = state.backupStatus !is BackupStatus.Working,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vault_export_backup_btn"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CloudUpload,
                                contentDescription = "Export backup",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Export")
                        }
                        OutlinedButton(
                            onClick = {
                                openDocumentLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                            },
                            enabled = state.backupStatus !is BackupStatus.Working,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vault_restore_backup_btn"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CloudDownload,
                                contentDescription = "Restore backup",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Restore")
                        }
                    }
                }

                // Security Controls Card
                HairlineCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Key,
                            contentDescription = "Lock & PIN security",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Lock & PIN Controls", style = MaterialTheme.typography.titleLarge)
                    }
                    Spacer(modifier = Modifier.height(10.dp))

                    if (biometricSupported) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Biometric Unlock", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Allow fingerprint unlock when permitted by rule",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = state.biometricEnabled,
                                onCheckedChange = { next ->
                                    requireAuthIfEnabled { onSetBiometricEnabled(next) }
                                },
                                modifier = Modifier.testTag("vault_biometric_switch"),
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Require PIN for Rule Edits", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Prevents disabling limits impulsively during a session",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.settingsLockEnabled,
                            onCheckedChange = { next ->
                                requireAuthIfEnabled { onSetSettingsLockEnabled(next) }
                            },
                            modifier = Modifier.testTag("vault_settings_lock_switch"),
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { requireAuthIfEnabled { showChangePinDialog = true } },
                            modifier = Modifier.testTag("vault_change_pin_btn"),
                        ) {
                            Text(if (state.pinConfigured) "Change Guard PIN" else "Set Guard PIN")
                        }
                        OutlinedButton(
                            onClick = { requireAuthIfEnabled { onClearUsageHistory() } },
                            modifier = Modifier.testTag("vault_reset_stats_btn"),
                        ) {
                            Text("Reset Stats")
                        }
                    }
                }

                // Redmi 13 / HyperOS Readiness Card
                HairlineCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Redmi 13 / HyperOS Readiness",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "For reliable Reels/Shorts locking on Xiaomi HyperOS, grant Accessibility, Usage Access, and set Battery Saver to No Restrictions in App Info.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    PermissionRow(
                        title = "Accessibility Service",
                        detail = "Detects Reels & Shorts feeds and exits locked feeds",
                        granted = state.permissionHealth.accessibilityEnabled,
                        onAction = { context.startActivity(PermissionHelper.accessibilitySettingsIntent()) },
                        tag = "vault_perm_accessibility",
                    )
                    PermissionRow(
                        title = "Usage Access",
                        detail = "Reconciles total foreground Instagram & YouTube time",
                        granted = state.permissionHealth.usageStatsGranted,
                        onAction = { context.startActivity(PermissionHelper.usageAccessSettingsIntent()) },
                        tag = "vault_perm_usage",
                    )
                    PermissionRow(
                        title = "Display Over Other Apps",
                        detail = "Improves instant lock launch on MIUI / HyperOS",
                        granted = state.permissionHealth.overlayGranted,
                        onAction = { context.startActivity(PermissionHelper.overlaySettingsIntent(context)) },
                        tag = "vault_perm_overlay",
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        PermissionRow(
                            title = "Notifications",
                            detail = "Notifies when daily or session limits trigger",
                            granted = state.permissionHealth.notificationsGranted,
                            onAction = {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            },
                            tag = "vault_perm_notifications",
                        )
                    }
                    PermissionRow(
                        title = "Battery Unrestricted",
                        detail = "Stops HyperOS from killing background monitoring",
                        granted = state.permissionHealth.batteryOptimizationIgnored,
                        onAction = { context.startActivity(PermissionHelper.batteryOptimizationIntent(context)) },
                        tag = "vault_perm_battery",
                    )

                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { context.startActivity(PermissionHelper.appDetailsSettingsIntent(context)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_hyperos_app_info_btn"),
                    ) {
                        Text("Open Redmi App Info (Autostart & Pop-ups)")
                    }
                }

                // Local-Only Security Posture Card
                HairlineCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = "Local security posture",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Verified Local-Only Posture", style = MaterialTheme.typography.titleLarge)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    PostureLine("Network / INTERNET Permission", "Not Requested (OS Blocked)")
                    PostureLine("Database Encryption", "SQLCipher AES-256")
                    PostureLine(
                        "Hardware Keystore Key Wrap",
                        if (state.hardwareKeystoreReady) "Active (AES-256-GCM)" else "Device Keystore"
                    )
                    PostureLine("Backup Archive Crypto", "PBKDF2 (210k) + AES-256-GCM")
                    PostureLine("OS Unencrypted Auto-Backup", "Disabled (allowBackup=false)")
                }
            }
        }
    }

    if (showExportPassphraseDialog) {
        PassphraseDialog(
            title = "Encrypt Backup Archive",
            subtitle = "Choose a strong passphrase (min 8 chars). You will need this exact passphrase to restore from Google Drive.",
            confirmLabel = "Choose Drive Destination",
            requireConfirmation = true,
            onConfirm = { pass ->
                showExportPassphraseDialog = false
                pendingExportPassphrase = pass
                val filename = "scrollguard-backup-${state.todaySummary.dateKey.ifBlank { "latest" }}.sguard"
                createDocumentLauncher.launch(filename)
            },
            onDismiss = { showExportPassphraseDialog = false },
        )
    }

    pendingRestoreUri?.let { uri ->
        PassphraseDialog(
            title = "Decrypt Backup Archive",
            subtitle = "Enter the passphrase used when this .sguard archive was created.",
            confirmLabel = "Verify & Restore",
            requireConfirmation = false,
            onConfirm = { pass ->
                pendingRestoreUri = null
                onImportBackup(uri, pass)
            },
            onDismiss = { pendingRestoreUri = null },
        )
    }

    if (showChangePinDialog) {
        ChangePinDialog(
            onSave = { newPin ->
                val ok = onUpdatePin(newPin)
                if (ok) showChangePinDialog = false
                ok
            },
            onDismiss = { showChangePinDialog = false },
        )
    }

    pendingAuthAction?.let { action ->
        PinChallengeDialog(
            title = "Verify Guard PIN",
            subtitle = "Authenticate to modify ScrollGuard security controls.",
            biometricAllowed = state.biometricEnabled,
            onVerifyPin = onVerifyPin,
            onAuthenticated = {
                pendingAuthAction = null
                action()
            },
            onDismiss = { pendingAuthAction = null },
        )
    }
}

@Composable
private fun StatusNotice(
    text: String,
    isError: Boolean,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (isError) MaterialTheme.colorScheme.errorContainer
        else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) MaterialTheme.colorScheme.onErrorContainer
                else MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text("Dismiss")
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    detail: String,
    granted: Boolean,
    onAction: () -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                contentDescription = if (granted) "$title granted" else "$title missing",
                tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        OutlinedButton(
            onClick = onAction,
            modifier = Modifier.testTag(tag),
        ) {
            Text(if (granted) "OK" else "Grant")
        }
    }
}

@Composable
private fun PostureLine(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun PassphraseDialog(
    title: String,
    subtitle: String,
    confirmLabel: String,
    requireConfirmation: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var pass by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = pass,
                    onValueChange = {
                        pass = it
                        error = null
                    },
                    label = { Text("Backup Passphrase") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_passphrase_input"),
                )
                if (requireConfirmation) {
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = {
                            confirm = it
                            error = null
                        },
                        label = { Text("Confirm Passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("backup_passphrase_confirm_input"),
                    )
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        pass.length < EncryptedBackupManager.MIN_PASSPHRASE_LENGTH -> {
                            error = "Use at least ${EncryptedBackupManager.MIN_PASSPHRASE_LENGTH} characters."
                        }
                        requireConfirmation && pass != confirm -> {
                            error = "Passphrases do not match."
                        }
                        else -> onConfirm(pass)
                    }
                },
                modifier = Modifier.testTag("backup_passphrase_confirm_btn"),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun ChangePinDialog(
    onSave: (String) -> Boolean,
    onDismiss: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update Guard PIN", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { next ->
                        if (next.length <= 8 && next.all { it.isDigit() }) {
                            pin = next
                            error = null
                        }
                    },
                    label = { Text("New PIN (4–8 digits)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = confirm,
                    onValueChange = { next ->
                        if (next.length <= 8 && next.all { it.isDigit() }) {
                            confirm = next
                            error = null
                        }
                    },
                    label = { Text("Confirm New PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        !SecurityVault.isValidPinFormat(pin) -> error = "Enter 4 to 8 digits."
                        pin != confirm -> error = "PINs do not match."
                        !onSave(pin) -> error = "Unable to update PIN."
                    }
                }
            ) {
                Text("Save PIN")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
