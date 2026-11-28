package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.example.security.SecurityVault
import com.example.ui.components.HairlineCard
import com.example.ui.components.canUseBiometrics
import com.example.ui.viewmodel.MainUiState

@Composable
fun OnboardingScreen(
    state: MainUiState,
    onCompleteOnboarding: (pin: String, enableBiometric: Boolean) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val biometricSupported = remember(context) { canUseBiometrics(context) }

    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var enableBiometric by remember { mutableStateOf(biometricSupported) }
    var pinError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = "ScrollGuard shield",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "ScrollGuard",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        text = "Private Reels & Shorts Focus Guard",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HairlineCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Strict Local-Only Privacy",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "All scroll counts, active time logs, and lock rules stay encrypted on your Redmi 13 with SQLCipher and Android Keystore. ScrollGuard requests zero internet permission—only you can export encrypted backups to Google Drive.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HairlineCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "Create Guard PIN",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "1. Create Guard PIN",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Protects limit edits and unlock requests once a Reels or Shorts timer triggers.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { next ->
                        if (next.length <= 8 && next.all { it.isDigit() }) {
                            pin = next
                            pinError = null
                        }
                    },
                    label = { Text("Guard PIN (4–8 digits)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_pin_input"),
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { next ->
                        if (next.length <= 8 && next.all { it.isDigit() }) {
                            confirmPin = next
                            pinError = null
                        }
                    },
                    label = { Text("Confirm Guard PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_pin_confirm_input"),
                )

                if (biometricSupported) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Fingerprint,
                                contentDescription = "Biometric unlock",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Allow fingerprint / biometric unlock",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Switch(
                            checked = enableBiometric,
                            onCheckedChange = { enableBiometric = it },
                            modifier = Modifier.testTag("onboarding_biometric_switch"),
                        )
                    }
                }

                pinError?.let { err ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            HairlineCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "2. Redmi 13 / HyperOS Setup",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Enable Accessibility monitoring so ScrollGuard can count Reels & Shorts and enforce locks. You can also configure remaining permissions later in Vault.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))
                SetupCheckRow(
                    title = "Accessibility Monitor",
                    subtitle = "Detects Reels & Shorts feeds on-device",
                    granted = state.permissionHealth.accessibilityEnabled,
                    onClick = { context.startActivity(PermissionHelper.accessibilitySettingsIntent()) },
                    tag = "onboarding_accessibility_btn",
                )
                Spacer(modifier = Modifier.height(8.dp))
                SetupCheckRow(
                    title = "Usage Access",
                    subtitle = "Cross-checks foreground Instagram & YouTube time",
                    granted = state.permissionHealth.usageStatsGranted,
                    onClick = { context.startActivity(PermissionHelper.usageAccessSettingsIntent()) },
                    tag = "onboarding_usage_btn",
                )
                Spacer(modifier = Modifier.height(8.dp))
                SetupCheckRow(
                    title = "Battery Unrestricted",
                    subtitle = "Prevents HyperOS from killing background tracking",
                    granted = state.permissionHealth.batteryOptimizationIgnored,
                    onClick = { context.startActivity(PermissionHelper.batteryOptimizationIntent(context)) },
                    tag = "onboarding_battery_btn",
                )
            }

            Button(
                onClick = {
                    when {
                        !SecurityVault.isValidPinFormat(pin) -> {
                            pinError = "Enter a 4 to 8 digit numeric PIN."
                        }
                        pin != confirmPin -> {
                            pinError = "PIN entries do not match."
                        }
                        else -> {
                            val ok = onCompleteOnboarding(pin, enableBiometric)
                            if (!ok) {
                                pinError = "Could not save PIN. Try again."
                            }
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("onboarding_continue_button"),
            ) {
                Text("Save PIN & Open Dashboard")
            }
        }
    }
}

@Composable
private fun SetupCheckRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    onClick: () -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                contentDescription = if (granted) "$title enabled" else "$title pending",
                tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier.testTag(tag),
        ) {
            Text(if (granted) "Done" else "Enable")
        }
    }
}
