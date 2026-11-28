package com.example.ui.components

import android.content.Context
import android.text.format.DateUtils
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.domain.model.WeeklyDayPoint
import com.example.security.SecurityVault
import com.example.ui.theme.TabularNumberStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HairlineCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content,
        )
    }
}

fun formatDurationCompact(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val h = safe / 3600
    val m = (safe % 3600) / 60
    val s = safe % 60
    return when {
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m ${s}s"
        else -> "${s}s"
    }
}

fun formatCountdownClock(remainingMillis: Long): String {
    val totalSec = ((remainingMillis + 999L) / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

fun formatSessionTimeRange(startMs: Long, endMs: Long): String {
    val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
    val endFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    return "${fmt.format(Date(startMs))} – ${endFmt.format(Date(endMs.coerceAtLeast(startMs)))}"
}

fun canUseBiometrics(context: Context): Boolean {
    val bm = BiometricManager.from(context)
    val result = bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
    return result == BiometricManager.BIOMETRIC_SUCCESS
}

fun launchBiometricPrompt(
    activity: FragmentActivity,
    title: String,
    subtitle: String,
    onSuccess: () -> Unit,
    onError: (String) -> Unit,
) {
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                    errorCode != BiometricPrompt.ERROR_USER_CANCELED
                ) {
                    onError(errString.toString())
                }
            }
        }
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setNegativeButtonText("Use PIN")
        .build()
    prompt.authenticate(info)
}

@Composable
fun PinChallengeDialog(
    title: String,
    subtitle: String,
    biometricAllowed: Boolean,
    onVerifyPin: (String) -> SecurityVault.PinCheckResult,
    onAuthenticated: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var pinInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = "Guard PIN verification",
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium)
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
                        .testTag("pin_challenge_input"),
                )
                errorMessage?.let { msg ->
                    Text(
                        text = msg,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (biometricAllowed && canUseBiometrics(context) && context is FragmentActivity) {
                    OutlinedButton(
                        onClick = {
                            launchBiometricPrompt(
                                activity = context,
                                title = title,
                                subtitle = "Verify fingerprint or biometrics",
                                onSuccess = onAuthenticated,
                                onError = { msg -> errorMessage = msg }
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pin_dialog_biometric_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Fingerprint,
                            contentDescription = "Use biometric unlock",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Use Biometrics")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when (val res = onVerifyPin(pinInput)) {
                        SecurityVault.PinCheckResult.Verified -> onAuthenticated()
                        SecurityVault.PinCheckResult.NotConfigured -> onAuthenticated()
                        is SecurityVault.PinCheckResult.Invalid -> {
                            errorMessage = "Incorrect PIN (${res.attemptsRemainingBeforeLockout} attempts before cooldown)"
                        }
                        is SecurityVault.PinCheckResult.LockedOut -> {
                            errorMessage = "Too many attempts. Wait ${DateUtils.formatElapsedTime(res.remainingSeconds)}."
                        }
                    }
                },
                enabled = pinInput.length >= 4,
                modifier = Modifier.testTag("pin_challenge_confirm_button"),
            ) {
                Text("Verify")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("pin_challenge_cancel_button")
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun WeeklyStackedBarChart(
    points: List<WeeklyDayPoint>,
    modifier: Modifier = Modifier,
) {
    val reelsColor = MaterialTheme.colorScheme.primary
    val shortsColor = MaterialTheme.colorScheme.tertiary
    val otherColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)
    val guideColor = MaterialTheme.colorScheme.outline

    val maxMinutes = remember(points) {
        (points.maxOfOrNull { it.reelsMinutes + it.shortsMinutes + it.otherMinutes } ?: 10f)
            .coerceAtLeast(10f)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val barSlotWidth = if (points.isEmpty()) size.width else size.width / points.size
                val barWidth = (barSlotWidth * 0.42f).coerceAtMost(28.dp.toPx())
                val chartHeight = size.height - 8.dp.toPx()

                // Horizontal hairline guides
                for (step in 1..3) {
                    val y = chartHeight * (1f - step / 3f)
                    drawLine(
                        color = guideColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                points.forEachIndexed { idx, p ->
                    val centerX = barSlotWidth * idx + barSlotWidth / 2f
                    val left = centerX - barWidth / 2f

                    val reelsH = (p.reelsMinutes / maxMinutes) * chartHeight
                    val shortsH = (p.shortsMinutes / maxMinutes) * chartHeight
                    val otherH = (p.otherMinutes / maxMinutes) * chartHeight

                    var cursorY = chartHeight
                    if (otherH > 0f) {
                        cursorY -= otherH
                        drawRoundRect(
                            color = otherColor,
                            topLeft = Offset(left, cursorY),
                            size = Size(barWidth, otherH),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                        )
                    }
                    if (shortsH > 0f) {
                        cursorY -= shortsH
                        drawRoundRect(
                            color = shortsColor,
                            topLeft = Offset(left, cursorY),
                            size = Size(barWidth, shortsH),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                        )
                    }
                    if (reelsH > 0f) {
                        cursorY -= reelsH
                        drawRoundRect(
                            color = reelsColor,
                            topLeft = Offset(left, cursorY),
                            size = Size(barWidth, reelsH),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            points.forEach { p ->
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = p.dayLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${p.videosScrolled}",
                        style = TabularNumberStyle.copy(
                            fontSize = MaterialTheme.typography.labelSmall.fontSize,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
