package com.example.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.unit.dp
import com.example.data.db.LimitRuleEntity
import com.example.domain.model.LockScope
import com.example.domain.model.UnlockPolicy
import com.example.security.SecurityVault
import com.example.ui.components.HairlineCard
import com.example.ui.components.PinChallengeDialog
import com.example.ui.lock.LockGateActivity
import com.example.ui.viewmodel.MainUiState

@Composable
fun RulesScreen(
    state: MainUiState,
    onSaveRule: (LimitRuleEntity) -> Unit,
    onClearLock: (String) -> Unit,
    onVerifyPin: (String) -> SecurityVault.PinCheckResult,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var editingRule by remember { mutableStateOf<LimitRuleEntity?>(null) }
    var pendingProtectedAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun runWithSettingsLock(action: () -> Unit) {
        if (state.settingsLockEnabled && state.pinConfigured) {
            pendingProtectedAction = action
        } else {
            action()
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
            ) {
                Text(
                    text = "Limits & App Lock Rules",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Configure feed-level blocks (Reels / Shorts only) or full-app locks with PIN, Biometric, or strict cooldown timers.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        items(state.rules, key = { it.id }) { rule ->
            val activeLock = state.activeLocks.firstOrNull { it.ruleId == rule.id }
            val strictLocked = activeLock != null && rule.unlockPolicy == UnlockPolicy.STRICT_COOLDOWN.name
            val scopeLabel = LockScope.entries.firstOrNull { it.name == rule.lockScope }?.label ?: rule.lockScope
            val policyLabel = UnlockPolicy.entries.firstOrNull { it.name == rule.unlockPolicy }?.label ?: rule.unlockPolicy

            HairlineCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(rule.title, style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "$scopeLabel • $policyLabel",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = rule.enabled,
                        enabled = !strictLocked,
                        onCheckedChange = { checked ->
                            runWithSettingsLock {
                                onSaveRule(rule.copy(enabled = checked))
                            }
                        },
                        modifier = Modifier.testTag("rule_toggle_${rule.id}"),
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = buildString {
                        append("Daily: ${if (rule.dailyTimeLimitMinutes > 0) "${rule.dailyTimeLimitMinutes}m" else "Off"}")
                        if (rule.dailyScrollLimit > 0) append(" / ${rule.dailyScrollLimit} videos")
                        append("  •  Session: ${if (rule.sessionTimeLimitMinutes > 0) "${rule.sessionTimeLimitMinutes}m" else "Off"}")
                        if (rule.sessionScrollLimit > 0) append(" / ${rule.sessionScrollLimit} videos")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Cooldown: ${rule.cooldownMinutes}m • Grace extension: +${rule.extensionMinutes}m",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (activeLock != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = "Currently locked",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Locked: ${activeLock.reason}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                            if (rule.unlockPolicy != UnlockPolicy.STRICT_COOLDOWN.name) {
                                TextButton(
                                    onClick = {
                                        runWithSettingsLock { onClearLock(rule.id) }
                                    },
                                    modifier = Modifier.testTag("clear_lock_${rule.id}"),
                                ) {
                                    Text("Unlock")
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { runWithSettingsLock { editingRule = rule } },
                        enabled = !strictLocked,
                        modifier = Modifier.testTag("edit_rule_${rule.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Edit rule",
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (strictLocked) "Cooldown Active" else "Edit Limits")
                    }
                    OutlinedButton(
                        onClick = {
                            context.startActivity(
                                Intent(context, LockGateActivity::class.java).apply {
                                    putExtra(LockGateActivity.EXTRA_RULE_ID, rule.id)
                                    putExtra(LockGateActivity.EXTRA_REASON, "Preview of ${rule.title} lock gate")
                                    putExtra(LockGateActivity.EXTRA_PREVIEW_MODE, true)
                                }
                            )
                        },
                        modifier = Modifier.testTag("preview_lock_${rule.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Timer,
                            contentDescription = "Preview lock screen",
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Test Lock Screen")
                    }
                }
            }
        }
    }

    pendingProtectedAction?.let { action ->
        PinChallengeDialog(
            title = "Verify Guard PIN",
            subtitle = "Authentication is required before changing focus limits or overriding locks.",
            biometricAllowed = state.biometricEnabled,
            onVerifyPin = onVerifyPin,
            onAuthenticated = {
                pendingProtectedAction = null
                action()
            },
            onDismiss = { pendingProtectedAction = null },
        )
    }

    editingRule?.let { rule ->
        RuleEditorDialog(
            rule = rule,
            onSave = { updated ->
                onSaveRule(updated)
                editingRule = null
            },
            onDismiss = { editingRule = null },
        )
    }
}

@Composable
private fun RuleEditorDialog(
    rule: LimitRuleEntity,
    onSave: (LimitRuleEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    var dailyMin by remember { mutableStateOf(rule.dailyTimeLimitMinutes.toString()) }
    var sessionMin by remember { mutableStateOf(rule.sessionTimeLimitMinutes.toString()) }
    var dailyVideos by remember { mutableStateOf(rule.dailyScrollLimit.toString()) }
    var sessionVideos by remember { mutableStateOf(rule.sessionScrollLimit.toString()) }
    var cooldownMin by remember { mutableStateOf(rule.cooldownMinutes.toString()) }
    var extensionMin by remember { mutableStateOf(rule.extensionMinutes.toString()) }
    var lockScope by remember { mutableStateOf(rule.lockScope) }
    var unlockPolicy by remember { mutableStateOf(rule.unlockPolicy) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit ${rule.title}", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Lock Enforcement Scope", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LockScope.entries.forEach { scope ->
                        FilterChip(
                            selected = lockScope == scope.name,
                            onClick = { lockScope = scope.name },
                            label = { Text(scope.label) },
                        )
                    }
                }

                Text("Unlock Policy", style = MaterialTheme.typography.labelLarge)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    UnlockPolicy.entries.forEach { policy ->
                        FilterChip(
                            selected = unlockPolicy == policy.name,
                            onClick = { unlockPolicy = policy.name },
                            label = { Text(policy.label) },
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumericField(
                        value = dailyMin,
                        onValueChange = { dailyMin = it },
                        label = "Daily (min)",
                        modifier = Modifier.weight(1f),
                    )
                    NumericField(
                        value = sessionMin,
                        onValueChange = { sessionMin = it },
                        label = "Session (min)",
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumericField(
                        value = dailyVideos,
                        onValueChange = { dailyVideos = it },
                        label = "Daily Videos",
                        modifier = Modifier.weight(1f),
                    )
                    NumericField(
                        value = sessionVideos,
                        onValueChange = { sessionVideos = it },
                        label = "Session Videos",
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumericField(
                        value = cooldownMin,
                        onValueChange = { cooldownMin = it },
                        label = "Cooldown (min)",
                        modifier = Modifier.weight(1f),
                    )
                    NumericField(
                        value = extensionMin,
                        onValueChange = { extensionMin = it },
                        label = "Grace (+min)",
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        rule.copy(
                            lockScope = lockScope,
                            unlockPolicy = unlockPolicy,
                            dailyTimeLimitMinutes = (dailyMin.toIntOrNull() ?: 0).coerceIn(0, 720),
                            sessionTimeLimitMinutes = (sessionMin.toIntOrNull() ?: 0).coerceIn(0, 240),
                            dailyScrollLimit = (dailyVideos.toIntOrNull() ?: 0).coerceIn(0, 1000),
                            sessionScrollLimit = (sessionVideos.toIntOrNull() ?: 0).coerceIn(0, 500),
                            cooldownMinutes = (cooldownMin.toIntOrNull() ?: 15).coerceIn(1, 240),
                            extensionMinutes = (extensionMin.toIntOrNull() ?: 5).coerceIn(1, 60),
                        )
                    )
                },
                modifier = Modifier.testTag("save_rule_dialog_btn"),
            ) {
                Text("Save Rule")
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
private fun NumericField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { next ->
            if (next.length <= 4 && next.all { it.isDigit() }) {
                onValueChange(next)
            }
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
