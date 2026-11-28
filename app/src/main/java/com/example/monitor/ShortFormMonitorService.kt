package com.example.monitor

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.ScrollGuardApp
import com.example.data.db.LimitRuleEntity
import com.example.data.repository.ScrollGuardRepository
import com.example.domain.model.FeedType
import com.example.domain.model.LockScope
import com.example.domain.model.TrackedApp
import com.example.ui.lock.LockGateActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class ShortFormMonitorService : AccessibilityService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var repository: ScrollGuardRepository

    private var tickerJob: Job? = null
    private var currentPackage: String? = null
    private var currentFeed: FeedType = FeedType.APP_GENERAL
    private var activeSessionId: Long? = null
    private var lastScrollCountedElapsedMs: Long = 0L
    private var lastScrollSignature: String = ""
    private var lastPagerIndex: Int = -1
    private var lastLockLaunchElapsedMs: Long = 0L
    private val evaluating = AtomicBoolean(false)

    override fun onServiceConnected() {
        super.onServiceConnected()
        val app = application as ScrollGuardApp
        repository = app.repository
        createNotificationChannel()
        isServiceRunning = true

        serviceScope.launch {
            repository.seedDefaultRulesIfEmpty()
            repository.reconcileLocksAfterBoot()
        }

        startActiveTicker()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && currentPackage != null) {
                clearActiveContext()
            }
            return
        }

        val tracked = TrackedApp.fromPackage(pkg)
        if (tracked == null) {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && currentPackage != null) {
                clearActiveContext()
            }
            return
        }

        val screenHeight = resources.displayMetrics.heightPixels
        val nodes = FeedDetector.snapshotHierarchy(rootInActiveWindow, screenHeight)
        val detection = FeedDetector.detectFromNodes(pkg, nodes) ?: return

        val feedChanged = currentPackage != pkg || currentFeed != detection.feedType
        if (feedChanged) {
            currentPackage = pkg
            currentFeed = detection.feedType
            lastScrollSignature = detection.contentSignature
            lastPagerIndex = -1
            val isShortForm = detection.feedType == FeedType.REELS || detection.feedType == FeedType.SHORTS
            val nowElapsed = SystemClock.elapsedRealtime()
            if (isShortForm) {
                lastScrollCountedElapsedMs = nowElapsed
            }
            serviceScope.launch {
                val sid = repository.startSession(pkg, detection.feedType)
                activeSessionId = sid
                if (isShortForm) {
                    // Count the initial Reel/Short opened upon entering the feed
                    repository.recordSessionProgress(
                        sessionId = sid,
                        appPackage = pkg,
                        feedType = detection.feedType,
                        deltaSeconds = 0,
                        deltaScrolledItems = 1,
                    )
                }
                evaluateAndEnforce(pkg, detection.feedType)
            }
            return
        }

        if ((detection.feedType == FeedType.REELS || detection.feedType == FeedType.SHORTS) &&
            !detection.isOverlaySheetOpen
        ) {
            val nowElapsed = SystemClock.elapsedRealtime()
            val signatureChanged = detection.contentSignature.isNotBlank() &&
                detection.contentSignature != lastScrollSignature

            val isPagerScroll = event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED &&
                FeedDetector.isMainPagerScrollEvent(
                    sourceViewId = event.source?.viewIdResourceName.orEmpty(),
                    sourceClassName = event.className?.toString().orEmpty(),
                )

            val pagerIndex = event.fromIndex
            val pagerIndexChanged = isPagerScroll && pagerIndex >= 0 && pagerIndex != lastPagerIndex
            val scrollWithoutIndex = isPagerScroll && pagerIndex < 0 &&
                (nowElapsed - lastScrollCountedElapsedMs >= SCROLL_DEBOUNCE_MS)

            val shouldCountVideo = when {
                pagerIndexChanged -> true
                signatureChanged && (nowElapsed - lastScrollCountedElapsedMs >= SIGNATURE_DEBOUNCE_MS) -> true
                scrollWithoutIndex -> true
                else -> false
            }

            if (shouldCountVideo) {
                lastScrollCountedElapsedMs = nowElapsed
                if (detection.contentSignature.isNotBlank()) {
                    lastScrollSignature = detection.contentSignature
                }
                if (pagerIndex >= 0) {
                    lastPagerIndex = pagerIndex
                }
                val sid = activeSessionId
                serviceScope.launch {
                    val resolvedId = sid ?: repository.startSession(pkg, detection.feedType).also {
                        activeSessionId = it
                    }
                    repository.recordSessionProgress(
                        sessionId = resolvedId,
                        appPackage = pkg,
                        feedType = detection.feedType,
                        deltaSeconds = 0,
                        deltaScrolledItems = 1,
                    )
                    evaluateAndEnforce(pkg, detection.feedType)
                }
            }
        }
    }

    override fun onInterrupt() {
        clearActiveContext()
    }

    override fun onDestroy() {
        isServiceRunning = false
        tickerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun clearActiveContext() {
        currentPackage = null
        currentFeed = FeedType.APP_GENERAL
        activeSessionId = null
        lastScrollSignature = ""
        lastPagerIndex = -1
    }

    private fun startActiveTicker() {
        tickerJob?.cancel()
        tickerJob = serviceScope.launch {
            while (isActive) {
                delay(1_000L)
                val pkg = currentPackage ?: continue
                if (!isDeviceInteractiveAndUnlocked()) continue

                val feed = currentFeed
                val sid = activeSessionId ?: repository.startSession(pkg, feed).also {
                    activeSessionId = it
                }
                repository.recordSessionProgress(
                    sessionId = sid,
                    appPackage = pkg,
                    feedType = feed,
                    deltaSeconds = 1,
                    deltaScrolledItems = 0,
                )

                evaluateAndEnforce(pkg, feed)
            }
        }
    }

    private suspend fun evaluateAndEnforce(appPackage: String, feed: FeedType) {
        if (!evaluating.compareAndSet(false, true)) return
        try {
            val rules = repository.getAllRules()
            val stats = repository.getTodayStatsForApp(appPackage)
            val session = activeSessionId?.let { repository.getSessionById(it) }
            val locks = repository.getAllLocks()
            val nowElapsed = SystemClock.elapsedRealtime()
            val nowEpoch = System.currentTimeMillis()

            when (
                val outcome = LimitEvaluator.evaluate(
                    appPackage = appPackage,
                    currentFeed = feed,
                    rules = rules,
                    todayStats = stats,
                    activeSession = session,
                    existingLocks = locks,
                    nowElapsedMs = nowElapsed,
                    nowEpochMs = nowEpoch,
                )
            ) {
                EvaluationOutcome.Allow -> Unit
                is EvaluationOutcome.EnforceExistingLock -> {
                    enforceLock(outcome.rule, outcome.lockState.reason)
                }
                is EvaluationOutcome.TriggerNewLock -> {
                    val lock = repository.activateLock(outcome.rule, outcome.reason)
                    activeSessionId?.let { sid ->
                        repository.recordSessionProgress(
                            sessionId = sid,
                            appPackage = appPackage,
                            feedType = feed,
                            deltaSeconds = 0,
                            deltaScrolledItems = 0,
                            triggeredRuleId = outcome.rule.id,
                        )
                    }
                    postLockNotification(outcome.rule, lock.reason)
                    enforceLock(outcome.rule, lock.reason)
                }
            }
        } finally {
            evaluating.set(false)
        }
    }

    private fun enforceLock(rule: LimitRuleEntity, reason: String) {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (nowElapsed - lastLockLaunchElapsedMs < LOCK_LAUNCH_THROTTLE_MS) {
            return
        }
        lastLockLaunchElapsedMs = nowElapsed

        if (rule.lockScope == LockScope.FEED_ONLY.name) {
            performGlobalAction(GLOBAL_ACTION_BACK)
        } else {
            performGlobalAction(GLOBAL_ACTION_HOME)
        }

        val intent = Intent(this, LockGateActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            putExtra(LockGateActivity.EXTRA_RULE_ID, rule.id)
            putExtra(LockGateActivity.EXTRA_REASON, reason)
        }
        runCatching { startActivity(intent) }
    }

    private fun isDeviceInteractiveAndUnlocked(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        if (!pm.isInteractive) return false
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return true
        return !km.isKeyguardLocked
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_guard_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.notification_channel_guard_desc)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun postLockNotification(rule: LimitRuleEntity, reason: String) {
        if (!PermissionHelper.isNotificationPermissionGranted(this)) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("${rule.title} Locked")
            .setContentText(reason)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        nm.notify(rule.id.hashCode(), notification)
    }

    companion object {
        private const val SCROLL_DEBOUNCE_MS = 1_500L
        private const val SIGNATURE_DEBOUNCE_MS = 1_000L
        private const val LOCK_LAUNCH_THROTTLE_MS = 1_500L
        private const val CHANNEL_ID = "scrollguard_locks"

        @Volatile
        var isServiceRunning: Boolean = false
            private set
    }
}
