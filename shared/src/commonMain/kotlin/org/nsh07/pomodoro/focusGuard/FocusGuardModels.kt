/*
 * Copyright (c) 2026 Nishant Mishra
 *
 * This file is part of Tomato - a minimalist pomodoro timer for Android.
 *
 * Tomato is free software: you can redistribute it and/or modify it under the terms of the GNU
 * General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * Tomato is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even
 * the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General
 * Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with Tomato.
 * If not, see <https://www.gnu.org/licenses/>.
 */

package org.nsh07.pomodoro.focusGuard

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.nsh07.pomodoro.data.FocusAppGroupWithPackages
import org.nsh07.pomodoro.ui.timerScreen.viewModel.TimerMode

/** Preference keys stored in the existing key-value preference tables. */
object FocusGuardPrefKeys {
    const val ENABLED = "focus_guard_enabled"
    const val MODE = "focus_guard_mode"
    const val BLOCK_APPS = "focus_guard_block_apps"
    const val SUPPRESS_NOTIFICATIONS = "focus_guard_suppress_notifications"
    const val DISMISS_EXISTING_NOTIFICATIONS = "focus_guard_dismiss_existing_notifications"
    const val ALLOW_TEMP_UNLOCK = "focus_guard_allow_temp_unlock"
    const val TEMP_UNLOCK_DURATION_MINUTES = "focus_guard_temp_unlock_duration_minutes"
    const val ACTIVE_GROUP_IDS = "focus_guard_active_group_ids"
    const val ACTIVE_ALLOWLIST_GROUP_IDS = "focus_guard_active_allowlist_group_ids"
    const val TOPIC_GROUP_IDS_PREFIX = "focus_guard_topic_groups_"
    const val TOPIC_ALLOWLIST_GROUP_IDS_PREFIX = "focus_guard_topic_allowlist_groups_"

    fun topicGroupIdsKey(topicId: Long, mode: FocusGuardMode = FocusGuardMode.BLOCKLIST): String =
        when (mode) {
            FocusGuardMode.BLOCKLIST -> "$TOPIC_GROUP_IDS_PREFIX$topicId"
            FocusGuardMode.ALLOWLIST -> "$TOPIC_ALLOWLIST_GROUP_IDS_PREFIX$topicId"
        }
}

/**
 * Enforcement mode for Focus Guard:
 * - [BLOCKLIST]: block/silence only apps belonging to the active App Groups (default).
 * - [ALLOWLIST]: allow only apps belonging to the active App Groups (plus essential system apps).
 */
enum class FocusGuardMode {
    BLOCKLIST, ALLOWLIST;

    companion object {
        fun fromStored(raw: String?): FocusGuardMode =
            entries.find { it.name.equals(raw, ignoreCase = true) } ?: BLOCKLIST
    }
}

/** User configuration for Focus Guard (orthogonal to Tomato Topics and system DND). */
data class FocusGuardConfig(
    val enabled: Boolean = false,
    val mode: FocusGuardMode = FocusGuardMode.BLOCKLIST,
    val blockApps: Boolean = true,
    val suppressNotifications: Boolean = true,
    val dismissExistingNotifications: Boolean = false,
    val allowTempUnlock: Boolean = true,
    val tempUnlockDurationMinutes: Int = DEFAULT_TEMP_UNLOCK_MINUTES,
    val activeGroupIds: Set<Long> = emptySet(),
    val activeAllowlistGroupIds: Set<Long> = emptySet(),
    val topicGroupOverrides: Map<Long, Set<Long>> = emptyMap(),
    val topicAllowlistGroupOverrides: Map<Long, Set<Long>> = emptyMap()
) {
    /** Clamped temp unlock duration in minutes (`1..5`). */
    val clampedTempUnlockMinutes: Int
        get() = clampTempUnlockMinutes(tempUnlockDurationMinutes)

    fun activeGroupIdsFor(mode: FocusGuardMode = this.mode): Set<Long> = when (mode) {
        FocusGuardMode.BLOCKLIST -> activeGroupIds
        FocusGuardMode.ALLOWLIST -> activeAllowlistGroupIds
    }

    fun topicOverridesFor(mode: FocusGuardMode = this.mode): Map<Long, Set<Long>> = when (mode) {
        FocusGuardMode.BLOCKLIST -> topicGroupOverrides
        FocusGuardMode.ALLOWLIST -> topicAllowlistGroupOverrides
    }

    /**
     * Returns the App Group IDs to enforce for [topicId] under [mode]: its custom preset if
     * configured for that mode, otherwise that mode's global selection.
     */
    fun effectiveGroupIdsFor(
        topicId: Long?,
        mode: FocusGuardMode = this.mode
    ): Set<Long> {
        val overrides = topicOverridesFor(mode)
        if (topicId != null && topicId in overrides) {
            return overrides[topicId].orEmpty()
        }
        return activeGroupIdsFor(mode)
    }

    companion object {
        const val MIN_TEMP_UNLOCK_MINUTES = 1
        const val MAX_TEMP_UNLOCK_MINUTES = 5
        const val DEFAULT_TEMP_UNLOCK_MINUTES = 5

        fun clampTempUnlockMinutes(minutes: Int): Int =
            minutes.coerceIn(MIN_TEMP_UNLOCK_MINUTES, MAX_TEMP_UNLOCK_MINUTES)
    }
}

/**
 * Privacy-preserving session counters. Stores only total app-block deflections and per-package
 * counts of dismissed notifications—never notification text, titles, or extras.
 */
data class FocusGuardSessionStats(
    val deflectedAppsCount: Int = 0,
    val dismissedNotificationsByPackage: Map<String, Int> = emptyMap()
) {
    val totalDismissedNotifications: Int
        get() = dismissedNotificationsByPackage.values.sum()

    val hasActivity: Boolean
        get() = deflectedAppsCount > 0 || dismissedNotificationsByPackage.isNotEmpty()
}

/** Computed enforcement decision for the current timer state and Focus Guard config. */
data class FocusGuardEffectiveState(
    val isFocusSessionEnforced: Boolean = false,
    val mode: FocusGuardMode = FocusGuardMode.BLOCKLIST,
    val shouldBlockApps: Boolean = false,
    val shouldSuppressNotifications: Boolean = false,
    val shouldDismissExistingOnStart: Boolean = false,
    val allowTempUnlock: Boolean = false,
    val tempUnlockDurationMinutes: Int = FocusGuardConfig.DEFAULT_TEMP_UNLOCK_MINUTES,
    val targetPackages: Set<String> = emptySet(),
    val tempUnlockedUntilElapsedMs: Map<String, Long> = emptyMap(),
    val tempUnlockGrantedAtElapsedMs: Map<String, Long> = emptyMap()
) {
    val tempUnlockDurationMs: Long
        get() = FocusGuardConfig.clampTempUnlockMinutes(tempUnlockDurationMinutes) * 60_000L

    fun isTempUnlocked(packageName: String, nowElapsedMs: Long): Boolean {
        val until = tempUnlockedUntilElapsedMs[packageName] ?: return false
        return nowElapsedMs < until
    }

    /**
     * Returns elapsed time in milliseconds for an active temp unlock of [packageName], or `null`
     * if it is not currently unlocked. Falls back to `until - tempUnlockDurationMs` if the grant
     * timestamp is absent.
     */
    fun tempUnlockElapsedMs(packageName: String, nowElapsedMs: Long): Long? {
        val until = tempUnlockedUntilElapsedMs[packageName] ?: return null
        if (nowElapsedMs >= until) return null
        val grantedAt = tempUnlockGrantedAtElapsedMs[packageName] ?: (until - tempUnlockDurationMs)
        val totalMs = (until - grantedAt).coerceAtLeast(1L)
        return (nowElapsedMs - grantedAt).coerceIn(0L, totalMs)
    }

    /** Total duration in milliseconds of [packageName]'s active temp unlock pass, or `null`. */
    fun tempUnlockTotalMs(packageName: String, nowElapsedMs: Long): Long? {
        val until = tempUnlockedUntilElapsedMs[packageName] ?: return null
        if (nowElapsedMs >= until) return null
        val grantedAt = tempUnlockGrantedAtElapsedMs[packageName] ?: (until - tempUnlockDurationMs)
        return (until - grantedAt).coerceAtLeast(1L)
    }

    /** Packages whose temp unlock pass is still active at [nowElapsedMs], sorted by earliest expiry. */
    fun activeTempUnlockedPackages(nowElapsedMs: Long): List<String> =
        tempUnlockedUntilElapsedMs.entries
            .filter { it.value > nowElapsedMs }
            .sortedBy { it.value }
            .map { it.key }

    fun shouldBlockPackage(
        packageName: String,
        protectedPackages: Set<String>,
        nowElapsedMs: Long
    ): Boolean {
        if (!isFocusSessionEnforced || !shouldBlockApps) return false
        if (packageName.isBlank() || packageName in protectedPackages) return false
        if (isTempUnlocked(packageName, nowElapsedMs)) return false
        return when (mode) {
            FocusGuardMode.BLOCKLIST -> packageName in targetPackages
            FocusGuardMode.ALLOWLIST -> packageName !in targetPackages
        }
    }

    fun shouldSuppressNotificationForPackage(
        packageName: String,
        protectedPackages: Set<String>,
        nowElapsedMs: Long
    ): Boolean {
        if (!isFocusSessionEnforced || !shouldSuppressNotifications) return false
        if (packageName.isBlank() || packageName in protectedPackages) return false
        if (isTempUnlocked(packageName, nowElapsedMs)) return false
        return when (mode) {
            FocusGuardMode.BLOCKLIST -> packageName in targetPackages
            FocusGuardMode.ALLOWLIST -> packageName !in targetPackages
        }
    }

    companion object {
        const val MAX_TEMP_UNLOCK_DURATION_MS =
            FocusGuardConfig.MAX_TEMP_UNLOCK_MINUTES * 60_000L
        const val TEMP_UNLOCK_DURATION_MS =
            FocusGuardConfig.DEFAULT_TEMP_UNLOCK_MINUTES * 60_000L
        val Inactive = FocusGuardEffectiveState()
    }
}

/**
 * Pure policy resolver used by Android runtime enforcement and unit tests.
 *
 * Restrictions are active only while a Focus interval is actively running (`timerRunning &&
 * timerMode == TimerMode.FOCUS`), matching Tomato's existing pause/break behavior for DND.
 */
object FocusGuardPolicyResolver {

    fun parseGroupIds(raw: String?): Set<Long> {
        if (raw.isNullOrBlank()) return emptySet()
        return raw.split(',')
            .mapNotNull { it.trim().toLongOrNull() }
            .toSet()
    }

    fun formatGroupIds(groupIds: Set<Long>): String =
        groupIds.sorted().joinToString(",")

    fun resolvePackages(
        groups: List<FocusAppGroupWithPackages>,
        activeGroupIds: Set<Long>
    ): Set<String> {
        if (activeGroupIds.isEmpty()) return emptySet()
        val result = mutableSetOf<String>()
        for (groupWithPackages in groups) {
            if (groupWithPackages.group.id in activeGroupIds) {
                for (pkg in groupWithPackages.packages) {
                    result.add(pkg.packageName)
                }
            }
        }
        return result
    }

    fun resolveEffectiveState(
        config: FocusGuardConfig,
        groups: List<FocusAppGroupWithPackages>,
        timerRunning: Boolean,
        timerMode: TimerMode,
        topicId: Long? = null,
        safetyExcludedPackages: Set<String> = emptySet(),
        tempUnlockedUntilElapsedMs: Map<String, Long> = emptyMap(),
        tempUnlockGrantedAtElapsedMs: Map<String, Long> = emptyMap(),
        nowElapsedMs: Long = 0L
    ): FocusGuardEffectiveState {
        val groupIds = config.effectiveGroupIdsFor(topicId)
        val packages = resolvePackages(groups, groupIds)
        return resolveEffectiveState(
            config = config,
            selectedPackages = packages,
            timerRunning = timerRunning,
            timerMode = timerMode,
            safetyExcludedPackages = safetyExcludedPackages,
            tempUnlockedUntilElapsedMs = tempUnlockedUntilElapsedMs,
            tempUnlockGrantedAtElapsedMs = tempUnlockGrantedAtElapsedMs,
            nowElapsedMs = nowElapsedMs
        )
    }

    /**
     * Computes enforcement directly from pre-resolved packages for the active Topic.
     * In [FocusGuardMode.BLOCKLIST], protected packages are removed from `targetPackages`.
     * In [FocusGuardMode.ALLOWLIST], protected packages are always permitted by
     * [FocusGuardEffectiveState.shouldBlockPackage] / [FocusGuardEffectiveState.shouldSuppressNotificationForPackage].
     * Empty group selection safely leaves enforcement inactive in both modes.
     */
    fun resolveEffectiveState(
        config: FocusGuardConfig,
        selectedPackages: Set<String>,
        timerRunning: Boolean,
        timerMode: TimerMode,
        safetyExcludedPackages: Set<String> = emptySet(),
        tempUnlockedUntilElapsedMs: Map<String, Long> = emptyMap(),
        tempUnlockGrantedAtElapsedMs: Map<String, Long> = emptyMap(),
        nowElapsedMs: Long = 0L
    ): FocusGuardEffectiveState {
        val isFocusRunning = timerRunning && timerMode == TimerMode.FOCUS
        if (!config.enabled || !isFocusRunning) return FocusGuardEffectiveState.Inactive

        val targetPackages = when (config.mode) {
            FocusGuardMode.BLOCKLIST -> selectedPackages - safetyExcludedPackages
            FocusGuardMode.ALLOWLIST -> selectedPackages
        }
        if (targetPackages.isEmpty()) return FocusGuardEffectiveState.Inactive

        val shouldBlock = config.blockApps
        val shouldSuppress = config.suppressNotifications
        if (!shouldBlock && !shouldSuppress) return FocusGuardEffectiveState.Inactive

        val clampedMinutes = config.clampedTempUnlockMinutes
        val activeUnlocks = if (config.allowTempUnlock) {
            tempUnlockedUntilElapsedMs.filterValues { it > nowElapsedMs }
        } else {
            emptyMap()
        }
        val activeGrants = if (activeUnlocks.isNotEmpty()) {
            tempUnlockGrantedAtElapsedMs.filterKeys { it in activeUnlocks }
        } else {
            emptyMap()
        }

        return FocusGuardEffectiveState(
            isFocusSessionEnforced = true,
            mode = config.mode,
            shouldBlockApps = shouldBlock,
            shouldSuppressNotifications = shouldSuppress,
            shouldDismissExistingOnStart = shouldSuppress && config.dismissExistingNotifications,
            allowTempUnlock = config.allowTempUnlock,
            tempUnlockDurationMinutes = clampedMinutes,
            targetPackages = targetPackages,
            tempUnlockedUntilElapsedMs = activeUnlocks,
            tempUnlockGrantedAtElapsedMs = activeGrants
        )
    }

    /**
     * Returns whether Focus Guard is genuinely armed for [topicId]—i.e. enabled, at least one
     * enforcement action is on, and at least one non-protected installed app would actually be
     * restricted when a Focus session runs.
     */
    fun isArmed(
        config: FocusGuardConfig,
        groups: List<FocusAppGroupWithPackages>,
        topicId: Long?,
        installedPackages: Set<String>,
        safetyExcludedPackages: Set<String> = emptySet()
    ): Boolean {
        if (!config.enabled) return false
        if (!config.blockApps && !config.suppressNotifications) return false

        val effectiveGroupIds = config.effectiveGroupIdsFor(topicId)
        val selectedPackages = resolvePackages(groups, effectiveGroupIds)
        if (selectedPackages.isEmpty()) return false

        val candidates = installedPackages - safetyExcludedPackages
        return when (config.mode) {
            FocusGuardMode.BLOCKLIST -> {
                val blockable = selectedPackages - safetyExcludedPackages
                if (installedPackages.isEmpty()) blockable.isNotEmpty()
                else blockable.any { it in candidates }
            }

            FocusGuardMode.ALLOWLIST -> {
                if (installedPackages.isEmpty()) false
                else (candidates - selectedPackages).isNotEmpty()
            }
        }
    }

    /** Formats elapsed/total milliseconds as `M:SS / M:SS` (e.g. `1:24 / 3:00`). */
    fun formatElapsedAndTotal(elapsedMs: Long, totalMs: Long): String =
        "${formatMinutesSeconds(elapsedMs)} / ${formatMinutesSeconds(totalMs)}"

    fun formatMinutesSeconds(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L)) / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val secStr = if (seconds < 10L) "0$seconds" else seconds.toString()
        return "$minutes:$secStr"
    }
}

/**
 * Platform controller for Focus Guard enforcement.
 * On Desktop this resolves to [None].
 */
interface FocusGuardController {
    val config: StateFlow<FocusGuardConfig>
    val effectiveState: StateFlow<FocusGuardEffectiveState>
    val sessionStats: StateFlow<FocusGuardSessionStats>

    /** Reloads config and group packages, then recomputes enforcement for the given timer state. */
    suspend fun syncTimerState(
        timerRunning: Boolean,
        timerMode: TimerMode,
        triggerInitialNotificationSweep: Boolean = false
    )

    /** Immediately clears all active Focus Guard restrictions and temporary unlocks. */
    fun releaseAll()

    /** Updates persisted configuration and re-evaluates enforcement against current timer state. */
    suspend fun updateConfig(transform: (FocusGuardConfig) -> FocusGuardConfig)

    /**
     * Sets or clears a per-Topic App Group preset for [mode]. Pass `null` for [groupIds] to revert
     * the Topic back to that mode's global selection.
     */
    suspend fun setTopicGroupOverride(
        topicId: Long,
        groupIds: Set<Long>?,
        mode: FocusGuardMode = config.value.mode
    )

    /** Grants a temporary unlock pass for [packageName] during the current Focus session. */
    fun grantTempUnlock(
        packageName: String,
        durationMs: Long = FocusGuardEffectiveState.TEMP_UNLOCK_DURATION_MS
    )

    /** Immediately revokes an active temporary unlock pass for [packageName]. */
    fun revokeTempUnlock(packageName: String)

    /** Immediately revokes all active temporary unlock passes. */
    fun clearAllTempUnlocks()

    /** Increments the deflected-app counter for the current session. */
    fun recordAppDeflected()

    /** Increments the dismissed-notification count for [packageName] (no content stored). */
    fun recordNotificationDismissed(packageName: String)

    /** Clears session deflection and dismissed-notification counters. */
    fun clearSessionStats()

    /** Removes a deleted group ID from global & per-Topic selections and re-evaluates. */
    suspend fun onGroupDeleted(groupId: Long)

    /** Returns packages exempt from Focus Guard enforcement (system safety allowlist). */
    fun getProtectedPackages(): Set<String> = emptySet()

    object None : FocusGuardController {
        override val config: StateFlow<FocusGuardConfig> = MutableStateFlow(FocusGuardConfig())
        override val effectiveState: StateFlow<FocusGuardEffectiveState> =
            MutableStateFlow(FocusGuardEffectiveState.Inactive)
        override val sessionStats: StateFlow<FocusGuardSessionStats> =
            MutableStateFlow(FocusGuardSessionStats())

        override suspend fun syncTimerState(
            timerRunning: Boolean,
            timerMode: TimerMode,
            triggerInitialNotificationSweep: Boolean
        ) = Unit

        override fun releaseAll() = Unit
        override suspend fun updateConfig(transform: (FocusGuardConfig) -> FocusGuardConfig) = Unit
        override suspend fun setTopicGroupOverride(
            topicId: Long,
            groupIds: Set<Long>?,
            mode: FocusGuardMode
        ) = Unit
        override fun grantTempUnlock(packageName: String, durationMs: Long) = Unit
        override fun revokeTempUnlock(packageName: String) = Unit
        override fun clearAllTempUnlocks() = Unit
        override fun recordAppDeflected() = Unit
        override fun recordNotificationDismissed(packageName: String) = Unit
        override fun clearSessionStats() = Unit
        override suspend fun onGroupDeleted(groupId: Long) = Unit
    }
}
