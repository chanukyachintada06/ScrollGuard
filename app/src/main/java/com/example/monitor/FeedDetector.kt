package com.example.monitor

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.example.domain.model.FeedType
import com.example.domain.model.TrackedApp

data class UiNodeSnapshot(
    val viewId: String,
    val className: String,
    val text: String,
    val contentDescription: String,
    val isSelected: Boolean,
    val isScrollable: Boolean,
    val heightRatio: Float,
)

data class FeedDetectionResult(
    val app: TrackedApp,
    val feedType: FeedType,
    val contentSignature: String,
    val isOverlaySheetOpen: Boolean = false,
)

object FeedDetector {
    private val instagramReelsIds = setOf(
        "clips_viewer_view_pager",
        "clips_video_container",
        "reel_viewer_root",
        "clips_swipe_refresh_container",
        "clips_ufi_container",
        "clips_media_container",
        "clips_author_info_container",
    )

    private val youtubeShortsIds = setOf(
        "reel_recycler",
        "reel_player_page_container",
        "shorts_player_container",
        "reel_watch_fragment_root",
        "reel_progress_bar",
        "shorts_pivot_button",
        "reel_player_overlay_view",
    )

    private val overlaySheetTokens = listOf(
        "comment",
        "bottom_sheet",
        "engagement_panel",
        "share_sheet",
        "action_sheet",
    )

    fun detectFromNodes(
        packageName: String,
        nodes: List<UiNodeSnapshot>,
    ): FeedDetectionResult? {
        val app = TrackedApp.fromPackage(packageName) ?: return null
        return when (app) {
            TrackedApp.INSTAGRAM -> detectInstagramFeed(nodes)
            TrackedApp.YOUTUBE -> detectYoutubeFeed(nodes)
        }
    }

    private fun detectInstagramFeed(nodes: List<UiNodeSnapshot>): FeedDetectionResult {
        val hasReelsId = nodes.any { node ->
            val idSuffix = node.viewId.substringAfterLast('/')
            idSuffix in instagramReelsIds || idSuffix.contains("clips_viewer")
        }

        val hasSelectedReelsTab = nodes.any { node ->
            node.isSelected && (
                node.contentDescription.equals("Reels", ignoreCase = true) ||
                    node.text.equals("Reels", ignoreCase = true)
                )
        }

        val hasFullScreenPager = nodes.any { node ->
            node.isScrollable &&
                node.heightRatio >= 0.72f &&
                (node.className.contains("ViewPager", ignoreCase = true) ||
                    node.className.contains("RecyclerView", ignoreCase = true))
        }

        val isOverlayOpen = nodes.any { node ->
            val id = node.viewId.substringAfterLast('/').lowercase()
            overlaySheetTokens.any { token -> id.contains(token) } && node.heightRatio >= 0.30f
        }

        val isReels = hasReelsId || (hasSelectedReelsTab && hasFullScreenPager)
        val signature = nodes
            .firstOrNull { node ->
                val id = node.viewId.substringAfterLast('/').lowercase()
                (id.contains("clips_author") || id.contains("username") || id.contains("clips_caption")) &&
                    isStableLabel(node.text)
            }
            ?.let { "${it.viewId}:${it.text.trim()}" }
            .orEmpty()

        return FeedDetectionResult(
            app = TrackedApp.INSTAGRAM,
            feedType = if (isReels) FeedType.REELS else FeedType.APP_GENERAL,
            contentSignature = signature,
            isOverlaySheetOpen = isOverlayOpen,
        )
    }

    private fun detectYoutubeFeed(nodes: List<UiNodeSnapshot>): FeedDetectionResult {
        val hasShortsId = nodes.any { node ->
            val idSuffix = node.viewId.substringAfterLast('/')
            idSuffix in youtubeShortsIds || idSuffix.startsWith("reel_player")
        }

        val hasSelectedShortsTab = nodes.any { node ->
            node.isSelected && (
                node.contentDescription.equals("Shorts", ignoreCase = true) ||
                    node.text.equals("Shorts", ignoreCase = true)
                )
        }

        val hasShortsOverlayControls = nodes.count { node ->
            val label = (node.text.ifBlank { node.contentDescription }).lowercase()
            label == "remix" || label == "dislike" || label == "comments" || label == "share"
        } >= 2

        val hasFullScreenPager = nodes.any { node ->
            node.isScrollable &&
                node.heightRatio >= 0.72f &&
                (node.className.contains("RecyclerView", ignoreCase = true) ||
                    node.className.contains("ViewPager", ignoreCase = true))
        }

        val isOverlayOpen = nodes.any { node ->
            val id = node.viewId.substringAfterLast('/').lowercase()
            overlaySheetTokens.any { token -> id.contains(token) } && node.heightRatio >= 0.30f
        }

        val isShorts = hasShortsId || (hasSelectedShortsTab && hasFullScreenPager) ||
            (hasShortsOverlayControls && hasFullScreenPager)

        val signature = nodes
            .firstOrNull { node ->
                val id = node.viewId.substringAfterLast('/').lowercase()
                (id.contains("reel_main_title") || id.contains("reel_channel") || id.contains("channel_name")) &&
                    isStableLabel(node.text)
            }
            ?.let { "${it.viewId}:${it.text.trim()}" }
            .orEmpty()

        return FeedDetectionResult(
            app = TrackedApp.YOUTUBE,
            feedType = if (isShorts) FeedType.SHORTS else FeedType.APP_GENERAL,
            contentSignature = signature,
            isOverlaySheetOpen = isOverlayOpen,
        )
    }

    private fun isStableLabel(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length !in 2..80) return false
        // Reject live playback timers ("0:14 / 0:59"), view counts ("12.4K"), or pure digits
        val letterCount = trimmed.count { it.isLetter() }
        return letterCount >= 2 && !trimmed.contains(Regex("""\d+:\d+"""))
    }

    fun isMainPagerScrollEvent(
        sourceViewId: String,
        sourceClassName: String,
    ): Boolean {
        val idLower = sourceViewId.substringAfterLast('/').lowercase()
        if (overlaySheetTokens.any { idLower.contains(it) } || idLower.contains("tray")) {
            return false
        }
        return idLower.contains("clips_viewer") ||
            idLower.contains("reel_recycler") ||
            idLower.contains("view_pager") ||
            sourceClassName.contains("ViewPager", ignoreCase = true) ||
            sourceClassName.contains("RecyclerView", ignoreCase = true)
    }

    fun snapshotHierarchy(
        root: AccessibilityNodeInfo?,
        screenHeightPx: Int,
        maxDepth: Int = 14,
        maxNodes: Int = 140,
    ): List<UiNodeSnapshot> {
        if (root == null) return emptyList()
        val result = ArrayList<UiNodeSnapshot>(64)
        val rect = Rect()
        val safeHeight = screenHeightPx.coerceAtLeast(1).toFloat()

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > maxDepth || result.size >= maxNodes) return
            node.getBoundsInScreen(rect)
            val heightRatio = (rect.height().coerceAtLeast(0) / safeHeight).coerceIn(0f, 1.5f)
            result.add(
                UiNodeSnapshot(
                    viewId = node.viewIdResourceName.orEmpty(),
                    className = node.className?.toString().orEmpty(),
                    text = node.text?.toString().orEmpty(),
                    contentDescription = node.contentDescription?.toString().orEmpty(),
                    isSelected = node.isSelected,
                    isScrollable = node.isScrollable,
                    heightRatio = heightRatio,
                )
            )
            val childCount = node.childCount
            for (i in 0 until childCount) {
                if (result.size >= maxNodes) break
                val child = node.getChild(i) ?: continue
                try {
                    visit(child, depth + 1)
                } finally {
                    @Suppress("DEPRECATION")
                    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        child.recycle()
                    }
                }
            }
        }

        visit(root, 0)
        return result
    }
}
