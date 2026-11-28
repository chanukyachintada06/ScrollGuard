package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.db.LimitRuleEntity
import com.example.domain.model.DashboardTimeframe
import com.example.domain.model.FeedType
import com.example.domain.model.TrackedApp
import com.example.monitor.PermissionHelper
import com.example.ui.components.HairlineCard
import com.example.ui.components.WeeklyStackedBarChart
import com.example.ui.components.formatDurationCompact
import com.example.ui.components.formatSessionTimeRange
import com.example.ui.theme.TabularNumberStyle
import com.example.ui.viewmodel.MainUiState

@Composable
fun OverviewScreen(
    state: MainUiState,
    onSelectTimeframe: (DashboardTimeframe) -> Unit,
    onNavigateToSessions: () -> Unit,
    onNavigateToVault: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val summary = state.todaySummary
    val reelsRule = state.rules.firstOrNull {
        it.targetApp == TrackedApp.INSTAGRAM.packageName && it.feedType == FeedType.REELS.name
    }
    val shortsRule = state.rules.firstOrNull {
        it.targetApp == TrackedApp.YOUTUBE.packageName && it.feedType == FeedType.SHORTS.name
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
                MonitorStatusBanner(
                    accessibilityReady = state.permissionHealth.accessibilityEnabled,
                    serviceRunning = state.serviceRunning,
                    activeLocksCount = state.activeLocks.size,
                    onEnableAccessibility = {
                        context.startActivity(PermissionHelper.accessibilitySettingsIntent())
                    },
                    onOpenVault = onNavigateToVault,
                )

                // Hero split cards for Instagram Reels and YouTube Shorts
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FeedMetricCard(
                        title = "Instagram Reels",
                        shortSeconds = summary.instagramShortSeconds,
                        totalAppSeconds = summary.instagramTotalSeconds,
                        videoCount = summary.reelsCount,
                        rule = reelsRule,
                        isPrimaryAccent = true,
                        modifier = Modifier.weight(1f),
                    )
                    FeedMetricCard(
                        title = "YouTube Shorts",
                        shortSeconds = summary.youtubeShortSeconds,
                        totalAppSeconds = summary.youtubeTotalSeconds,
                        videoCount = summary.shortsCount,
                        rule = shortsRule,
                        isPrimaryAccent = false,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Segmented Daily / Weekly / Session Toggle
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("overview_timeframe_toggle"),
                ) {
                    DashboardTimeframe.entries.forEachIndexed { index, timeframe ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = DashboardTimeframe.entries.size
                            ),
                            onClick = { onSelectTimeframe(timeframe) },
                            selected = state.selectedTimeframe == timeframe,
                            modifier = Modifier.testTag("timeframe_${timeframe.name.lowercase()}"),
                        ) {
                            Text(timeframe.label)
                        }
                    }
                }

                when (state.selectedTimeframe) {
                    DashboardTimeframe.DAILY -> DailyBreakdownSection(state)
                    DashboardTimeframe.WEEKLY -> WeeklyBreakdownSection(state)
                    DashboardTimeframe.SESSION -> RecentSessionsPreviewSection(
                        state = state,
                        onViewAll = onNavigateToSessions,
                    )
                }
            }
        }
    }
}

@Composable
private fun MonitorStatusBanner(
    accessibilityReady: Boolean,
    serviceRunning: Boolean,
    activeLocksCount: Int,
    onEnableAccessibility: () -> Unit,
    onOpenVault: () -> Unit,
) {
    val active = accessibilityReady && serviceRunning
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = if (active) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                    contentDescription = if (active) "Monitoring active" else "Setup required",
                    tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = when {
                            active && activeLocksCount > 0 -> "Active • $activeLocksCount Lock(s) Enforced"
                            active -> "Short-Form Monitor Active"
                            accessibilityReady -> "Accessibility Ready (Waiting for Service)"
                            else -> "Accessibility Monitor Disabled"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = if (active) "On-device tracking only • Zero network calls"
                        else "Enable Accessibility Service to detect Reels & Shorts",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!accessibilityReady) {
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = onEnableAccessibility,
                    modifier = Modifier.testTag("overview_enable_accessibility_btn"),
                ) {
                    Text("Enable")
                }
            } else if (activeLocksCount > 0) {
                Spacer(modifier = Modifier.width(8.dp))
                TextButton(onClick = onOpenVault) {
                    Text("Status")
                }
            }
        }
    }
}

@Composable
private fun FeedMetricCard(
    title: String,
    shortSeconds: Int,
    totalAppSeconds: Int,
    videoCount: Int,
    rule: LimitRuleEntity?,
    isPrimaryAccent: Boolean,
    modifier: Modifier = Modifier,
) {
    val accent = if (isPrimaryAccent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
    val limitSeconds = ((rule?.dailyTimeLimitMinutes ?: 0) * 60).coerceAtLeast(1)
    val progress = if (rule != null && rule.dailyTimeLimitMinutes > 0) {
        (shortSeconds.toFloat() / limitSeconds.toFloat()).coerceIn(0f, 1f)
    } else 0f

    HairlineCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (isPrimaryAccent) Icons.Filled.SlowMotionVideo else Icons.Filled.PlayCircle,
                contentDescription = title,
                tint = accent,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = formatDurationCompact(shortSeconds),
            style = TabularNumberStyle.copy(
                fontSize = MaterialTheme.typography.headlineMedium.fontSize,
                fontWeight = FontWeight.Bold,
            ),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "$videoCount videos • Total app ${formatDurationCompact(totalAppSeconds)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (rule != null && rule.enabled && rule.dailyTimeLimitMinutes > 0) {
            Spacer(modifier = Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { progress },
                color = if (progress >= 0.9f) MaterialTheme.colorScheme.error else accent,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Daily cap ${rule.dailyTimeLimitMinutes}m / ${rule.dailyScrollLimit} vids",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DailyBreakdownSection(state: MainUiState) {
    val s = state.todaySummary
    val totalShort = s.totalShortSeconds
    val totalApp = s.totalAppSeconds
    val nonShort = (totalApp - totalShort).coerceAtLeast(0)

    HairlineCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Today's Attention Split",
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(modifier = Modifier.height(12.dp))
        StatRow("Total Short-Form Time", formatDurationCompact(totalShort))
        StatRow("General App Time (DMs / Search / Long Video)", formatDurationCompact(nonShort))
        StatRow("Total Videos Scrolled", "${s.totalVideosScrolled} videos")
        StatRow("Lock Triggers Today", "${s.lockTriggers}")
    }
}

@Composable
private fun WeeklyBreakdownSection(state: MainUiState) {
    val totalVideos = state.weeklyPoints.sumOf { it.videosScrolled }
    val totalReelsMin = state.weeklyPoints.sumOf { it.reelsMinutes.toDouble() }.toInt()
    val totalShortsMin = state.weeklyPoints.sumOf { it.shortsMinutes.toDouble() }.toInt()

    HairlineCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Last 7 Days",
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "${totalReelsMin}m Reels • ${totalShortsMin}m Shorts • $totalVideos videos",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        WeeklyStackedBarChart(points = state.weeklyPoints)
        Spacer(modifier = Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendChip("Reels", MaterialTheme.colorScheme.primary)
            LegendChip("Shorts", MaterialTheme.colorScheme.tertiary)
            LegendChip("General", MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
        }
    }
}

@Composable
private fun LegendChip(label: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RecentSessionsPreviewSection(
    state: MainUiState,
    onViewAll: () -> Unit,
) {
    HairlineCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Recent Sessions",
                style = MaterialTheme.typography.titleLarge,
            )
            TextButton(
                onClick = onViewAll,
                modifier = Modifier.testTag("overview_view_all_sessions_btn"),
            ) {
                Text("View All")
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        if (state.recentSessions.isEmpty()) {
            Text(
                text = "No sessions recorded yet. Open Instagram or YouTube after enabling Accessibility monitoring to see real-time Reels and Shorts sessions.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            state.recentSessions.take(5).forEach { session ->
                val appName = TrackedApp.fromPackage(session.appPackage)?.displayName ?: session.appPackage
                val feedLabel = FeedType.entries.firstOrNull { it.name == session.feedType }?.label ?: session.feedType
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "$appName • $feedLabel",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            if (session.limitTriggeredRuleId != null) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = "Limit triggered",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        Text(
                            text = formatSessionTimeRange(session.startedAtEpochMs, session.endedAtEpochMs),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = formatDurationCompact(session.durationSeconds),
                            style = TabularNumberStyle.copy(
                                fontSize = MaterialTheme.typography.titleMedium.fontSize,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                        Text(
                            text = "${session.itemsScrolled} videos",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = TabularNumberStyle.copy(
                fontSize = MaterialTheme.typography.titleMedium.fontSize,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}
