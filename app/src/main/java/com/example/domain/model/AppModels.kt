package com.example.domain.model

enum class TrackedApp(
    val packageName: String,
    val displayName: String,
) {
    INSTAGRAM("com.instagram.android", "Instagram"),
    YOUTUBE("com.google.android.youtube", "YouTube");

    companion object {
        fun fromPackage(packageName: String): TrackedApp? =
            entries.firstOrNull { it.packageName == packageName }
    }
}

enum class FeedType(val label: String) {
    REELS("Reels"),
    SHORTS("Shorts"),
    APP_GENERAL("General App"),
}

enum class LockScope(val label: String, val description: String) {
    FEED_ONLY(
        label = "Reels / Shorts Only",
        description = "Blocks short-form feeds while allowing messages or regular videos."
    ),
    FULL_APP(
        label = "Entire App",
        description = "Locks the full Instagram or YouTube app once the limit hits."
    ),
}

enum class UnlockPolicy(val label: String, val description: String) {
    BIOMETRIC_OR_PIN(
        label = "PIN / Biometric Unlock",
        description = "Verify your PIN or fingerprint to grant a bounded extension."
    ),
    STRICT_COOLDOWN(
        label = "Strict Cooldown Timer",
        description = "No early bypass until the cooldown countdown completes."
    ),
    BOTH(
        label = "Cooldown + PIN / Biometric",
        description = "Requires cooldown or authenticated emergency unlock."
    ),
}

enum class DashboardTimeframe(val label: String) {
    DAILY("Daily"),
    WEEKLY("Weekly"),
    SESSION("Sessions"),
}

data class DailyAppSummary(
    val dateKey: String,
    val instagramShortSeconds: Int = 0,
    val instagramTotalSeconds: Int = 0,
    val reelsCount: Int = 0,
    val youtubeShortSeconds: Int = 0,
    val youtubeTotalSeconds: Int = 0,
    val shortsCount: Int = 0,
    val lockTriggers: Int = 0,
) {
    val totalShortSeconds: Int get() = instagramShortSeconds + youtubeShortSeconds
    val totalAppSeconds: Int get() = instagramTotalSeconds + youtubeTotalSeconds
    val totalVideosScrolled: Int get() = reelsCount + shortsCount
}

data class WeeklyDayPoint(
    val dateKey: String,
    val dayLabel: String,
    val reelsMinutes: Float,
    val shortsMinutes: Float,
    val otherMinutes: Float,
    val videosScrolled: Int,
)

data class PermissionHealth(
    val accessibilityEnabled: Boolean,
    val usageStatsGranted: Boolean,
    val overlayGranted: Boolean,
    val notificationsGranted: Boolean,
    val batteryOptimizationIgnored: Boolean,
) {
    val coreMonitoringReady: Boolean
        get() = accessibilityEnabled

    val fullHyperOsReady: Boolean
        get() = accessibilityEnabled && usageStatsGranted && overlayGranted && batteryOptimizationIgnored
}
