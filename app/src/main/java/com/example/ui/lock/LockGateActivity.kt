package com.example.ui.lock

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.ScrollGuardApp
import com.example.data.db.LimitRuleEntity
import com.example.data.db.LockStateEntity
import com.example.domain.model.UnlockPolicy
import com.example.security.SecurityVault
import com.example.ui.components.HairlineCard
import com.example.ui.components.canUseBiometrics
import com.example.ui.components.formatCountdownClock
import com.example.ui.components.launchBiometricPrompt
import com.example.ui.theme.ScrollGuardTheme
import com.example.ui.theme.TabularNumberStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class LockGateActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as ScrollGuardApp
        val ruleId = intent.getStringExtra(EXTRA_RULE_ID).orEmpty()
        val reason = intent.getStringExtra(EXTRA_REASON) ?: "Focus limit reached"
        val isPreview = intent.getBooleanExtra(EXTRA_PREVIEW_MODE, false)

        setContent {
            ScrollGuardTheme {
                LockGateScreen(
                    app = app,
                    ruleId = ruleId,
                    initialReason = reason,
                    isPreview = isPreview,
                    activity = this,
                    onExitToHome = {
                        if (!isPreview) {
                            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                                addCategory(Intent.CATEGORY_HOME)
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            }
                            startActivity(homeIntent)
                        }
                        finish()
                    },
                    onUnlocked = { finish() },
                )
            }
        }
    }

    companion object {
        const val EXTRA_RULE_ID = "extra_rule_id"
        const val EXTRA_REASON = "extra_reason"
        const val EXTRA_PREVIEW_MODE = "extra_preview_mode"
    }
}

@Composable
private fun LockGateScreen(
    app: ScrollGuardApp,
    ruleId: String,
    initialReason: String,
    isPreview: Boolean,
    activity: FragmentActivity,
    onExitToHome: () -> Unit,
    onUnlocked: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var rule by remember { mutableStateOf<LimitRuleEntity?>(null) }
    var lockState by remember { mutableStateOf<LockStateEntity?>(null) }
    var remainingMs by remember { mutableLongStateOf(0L) }
    var showPinEntry by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(ruleId, isPreview) {
        rule = app.repository.getRuleById(ruleId)
        lockState = app.repository.getLockForRule(ruleId)
        val previewDurationMs = ((rule?.cooldownMinutes ?: 15) * 60_000L)
        val targetElapsed = lockState?.lockedUntilElapsedMs?.takeIf { it > 0L }
            ?: (SystemClock.elapsedRealtime() + previewDurationMs)

        while (true) {
            val left = (targetElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            remainingMs = left
            if (left == 0L && !isPreview && lockState != null) {
                app.repository.clearLock(ruleId)
                onUnlocked()
                break
            }
            delay(1_000L)
        }
    }

    // Prevent hardware Back gesture from bypassing an active lock
    BackHandler(enabled = !isPreview) {
        onExitToHome()
    }

    val policy = UnlockPolicy.entries.firstOrNull { it.name == rule?.unlockPolicy }
        ?: UnlockPolicy.STRICT_COOLDOWN
    val canEarlyUnlock = policy != UnlockPolicy.STRICT_COOLDOWN
    val biometricAllowed = canEarlyUnlock &&
        app.securityVault.isBiometricEnabled() &&
        canUseBiometrics(activity)

    fun grantExtension() {
        scope.launch {
            if (!isPreview) {
                app.repository.grantGraceExtension(
                    ruleId = ruleId,
                    extensionMinutes = rule?.extensionMinutes ?: 5,
                )
            }
            onUnlocked()
        }
    }

    Scaffold { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .safeDrawingPadding()
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "App or feed locked",
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier
                            .padding(18.dp)
                            .size(36.dp),
                    )
                }

                Text(
                    text = rule?.title ?: "Focus Limit Reached",
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = lockState?.reason ?: initialReason,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                HairlineCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "COOLDOWN REMAINING",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = formatCountdownClock(remainingMs),
                            style = TabularNumberStyle.copy(
                                fontSize = MaterialTheme.typography.headlineLarge.fontSize,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("lock_gate_countdown"),
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (canEarlyUnlock) {
                                "Pause scrolling, or verify PIN / Biometrics for +${rule?.extensionMinutes ?: 5} min."
                            } else {
                                "Strict Cooldown Mode is active. Early unlock is disabled for this rule."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                if (canEarlyUnlock && showPinEntry) {
                    HairlineCard(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = { next ->
                                if (next.length <= 8 && next.all { it.isDigit() }) {
                                    pinInput = next
                                    errorMessage = null
                                }
                            },
                            label = { Text("Enter Guard PIN") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lock_gate_pin_input"),
                        )
                        errorMessage?.let {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = it,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = {
                                when (val res = app.securityVault.verifyPin(pinInput)) {
                                    SecurityVault.PinCheckResult.Verified,
                                    SecurityVault.PinCheckResult.NotConfigured -> grantExtension()
                                    is SecurityVault.PinCheckResult.Invalid -> {
                                        errorMessage = "Incorrect PIN (${res.attemptsRemainingBeforeLockout} attempts before cooldown)"
                                    }
                                    is SecurityVault.PinCheckResult.LockedOut -> {
                                        errorMessage = "PIN locked for ${DateUtils.formatElapsedTime(res.remainingSeconds)}."
                                    }
                                }
                            },
                            enabled = pinInput.length >= 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lock_gate_pin_submit_btn"),
                        ) {
                            Text("Unlock +${rule?.extensionMinutes ?: 5} min")
                        }
                    }
                }

                Button(
                    onClick = onExitToHome,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("lock_gate_home_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Home,
                        contentDescription = "Return to home screen",
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isPreview) "Close Preview" else "Return to Home Screen")
                }

                if (canEarlyUnlock) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (biometricAllowed) {
                            OutlinedButton(
                                onClick = {
                                    launchBiometricPrompt(
                                        activity = activity,
                                        title = "Unlock ${rule?.title ?: "ScrollGuard"}",
                                        subtitle = "Grant +${rule?.extensionMinutes ?: 5} min extension",
                                        onSuccess = { grantExtension() },
                                        onError = { msg -> errorMessage = msg }
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("lock_gate_biometric_btn"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Fingerprint,
                                    contentDescription = "Biometric unlock",
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Biometric")
                            }
                        }
                        OutlinedButton(
                            onClick = { showPinEntry = !showPinEntry },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("lock_gate_toggle_pin_btn"),
                        ) {
                            Text(if (showPinEntry) "Hide PIN" else "Unlock with PIN")
                        }
                    }
                }
            }
        }
    }
}
