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

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.nsh07.pomodoro.data.FocusAppGroupRepository
import org.nsh07.pomodoro.data.PreferenceRepository
import org.nsh07.pomodoro.data.StateRepository
import org.nsh07.pomodoro.data.TopicRepository
import org.nsh07.pomodoro.ui.timerScreen.viewModel.TimerMode
import java.util.concurrent.atomic.AtomicLong

/**
 * Runtime enforcement snapshot mirrored into [SharedPreferences] so OS-restarted
 * [FocusGuardAccessibilityService] and [FocusGuardNotificationListenerService] instances always
 * see the latest policy and temporary unlocks even after process death.
 */
object FocusGuardSnapshotStore {
    private const val PREFS_NAME = "focus_guard_runtime"
    private const val KEY_ENFORCED = "enforced"
    private const val KEY_MODE = "mode"
    private const val KEY_BLOCK_APPS = "block_apps"
    private const val KEY_SUPPRESS_NOTIFICATIONS = "suppress_notifications"
    private const val KEY_ALLOW_TEMP_UNLOCK = "allow_temp_unlock"
    private const val KEY_TEMP_UNLOCK_DURATION_MINUTES = "temp_unlock_duration_minutes"
    private const val KEY_TARGET_PACKAGES = "target_packages"
    private const val KEY_TEMP_UNLOCKS = "temp_unlocks"
    private const val KEY_TEMP_UNLOCK_GRANTS = "temp_unlock_grants"
    private const val KEY_DEFLECTED_COUNT = "deflected_count"
    private const val KEY_DISMISSED_BY_PKG = "dismissed_by_pkg"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(context: Context, state: FocusGuardEffectiveState) {
        val unlockEntries = state.tempUnlockedUntilElapsedMs
            .mapTo(mutableSetOf()) { (pkg, until) -> "$pkg=$until" }
        val grantEntries = state.tempUnlockGrantedAtElapsedMs
            .mapTo(mutableSetOf()) { (pkg, grantedAt) -> "$pkg=$grantedAt" }
        prefs(context).edit(commit = true) {
            putBoolean(KEY_ENFORCED, state.isFocusSessionEnforced)
            putString(KEY_MODE, state.mode.name)
            putBoolean(KEY_BLOCK_APPS, state.shouldBlockApps)
            putBoolean(KEY_SUPPRESS_NOTIFICATIONS, state.shouldSuppressNotifications)
            putBoolean(KEY_ALLOW_TEMP_UNLOCK, state.allowTempUnlock)
            putInt(
                KEY_TEMP_UNLOCK_DURATION_MINUTES,
                FocusGuardConfig.clampTempUnlockMinutes(state.tempUnlockDurationMinutes)
            )
            putStringSet(KEY_TARGET_PACKAGES, state.targetPackages)
            putStringSet(KEY_TEMP_UNLOCKS, unlockEntries)
            putStringSet(KEY_TEMP_UNLOCK_GRANTS, grantEntries)
        }
    }

    fun load(context: Context): FocusGuardEffectiveState {
        val p = prefs(context)
        val enforced = p.getBoolean(KEY_ENFORCED, false)
        if (!enforced) return FocusGuardEffectiveState.Inactive
        val targets = p.getStringSet(KEY_TARGET_PACKAGES, emptySet())?.toSet() ?: emptySet()
        if (targets.isEmpty()) return FocusGuardEffectiveState.Inactive
        val now = SystemClock.elapsedRealtime()
        val unlocks = p.getStringSet(KEY_TEMP_UNLOCKS, emptySet())
            .orEmpty()
            .mapNotNull { entry ->
                val sep = entry.lastIndexOf('=')
                if (sep <= 0) return@mapNotNull null
                val pkg = entry.substring(0, sep)
                val until = entry.substring(sep + 1).toLongOrNull() ?: return@mapNotNull null
                // Guard against stale elapsedRealtime values left over from before a reboot
                if (until > now && (until - now) <= FocusGuardEffectiveState.MAX_TEMP_UNLOCK_DURATION_MS) {
                    pkg to until
                } else {
                    null
                }
            }
            .toMap()

        val grants = p.getStringSet(KEY_TEMP_UNLOCK_GRANTS, emptySet())
            .orEmpty()
            .mapNotNull { entry ->
                val sep = entry.lastIndexOf('=')
                if (sep <= 0) return@mapNotNull null
                val pkg = entry.substring(0, sep)
                val grantedAt = entry.substring(sep + 1).toLongOrNull() ?: return@mapNotNull null
                if (pkg in unlocks && grantedAt <= now) pkg to grantedAt else null
            }
            .toMap()

        val durationMinutes = FocusGuardConfig.clampTempUnlockMinutes(
            p.getInt(KEY_TEMP_UNLOCK_DURATION_MINUTES, FocusGuardConfig.DEFAULT_TEMP_UNLOCK_MINUTES)
        )

        return FocusGuardEffectiveState(
            isFocusSessionEnforced = true,
            mode = FocusGuardMode.fromStored(p.getString(KEY_MODE, null)),
            shouldBlockApps = p.getBoolean(KEY_BLOCK_APPS, false),
            shouldSuppressNotifications = p.getBoolean(KEY_SUPPRESS_NOTIFICATIONS, false),
            allowTempUnlock = p.getBoolean(KEY_ALLOW_TEMP_UNLOCK, false),
            tempUnlockDurationMinutes = durationMinutes,
            targetPackages = targets,
            tempUnlockedUntilElapsedMs = unlocks,
            tempUnlockGrantedAtElapsedMs = grants
        )
    }

    fun saveStats(context: Context, stats: FocusGuardSessionStats) {
        val dismissedEntries = stats.dismissedNotificationsByPackage
            .mapTo(mutableSetOf()) { (pkg, count) -> "$pkg=$count" }
        prefs(context).edit(commit = true) {
            putInt(KEY_DEFLECTED_COUNT, stats.deflectedAppsCount)
            putStringSet(KEY_DISMISSED_BY_PKG, dismissedEntries)
        }
    }

    fun loadStats(context: Context): FocusGuardSessionStats {
        val p = prefs(context)
        val deflected = p.getInt(KEY_DEFLECTED_COUNT, 0)
        val dismissed = p.getStringSet(KEY_DISMISSED_BY_PKG, emptySet())
            .orEmpty()
            .mapNotNull { entry ->
                val sep = entry.lastIndexOf('=')
                if (sep <= 0) return@mapNotNull null
                val pkg = entry.substring(0, sep)
                val count = entry.substring(sep + 1).toIntOrNull() ?: return@mapNotNull null
                if (count > 0) pkg to count else null
            }
            .toMap()
        return FocusGuardSessionStats(
            deflectedAppsCount = deflected,
            dismissedNotificationsByPackage = dismissed
        )
    }

    fun clear(context: Context) {
        prefs(context).edit(commit = true) {
            putBoolean(KEY_ENFORCED, false)
            putBoolean(KEY_BLOCK_APPS, false)
            putBoolean(KEY_SUPPRESS_NOTIFICATIONS, false)
            putBoolean(KEY_ALLOW_TEMP_UNLOCK, false)
            remove(KEY_TARGET_PACKAGES)
            remove(KEY_TEMP_UNLOCKS)
            remove(KEY_TEMP_UNLOCK_GRANTS)
        }
    }
}

class AndroidFocusGuardController(
    private val context: Context,
    private val preferenceRepository: PreferenceRepository,
    private val groupRepository: FocusAppGroupRepository,
    private val topicRepository: TopicRepository,
    private val stateRepository: StateRepository,
    private val safetyAllowlist: FocusGuardSafetyAllowlist
) : FocusGuardController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val _config = MutableStateFlow(FocusGuardConfig())
    override val config: StateFlow<FocusGuardConfig> = _config.asStateFlow()

    private val _effectiveState = MutableStateFlow(FocusGuardEffectiveState.Inactive)
    override val effectiveState: StateFlow<FocusGuardEffectiveState> = _effectiveState.asStateFlow()

    private val _sessionStats = MutableStateFlow(FocusGuardSessionStats())
    override val sessionStats: StateFlow<FocusGuardSessionStats> = _sessionStats.asStateFlow()

    private val tempUnlocks = mutableMapOf<String, Long>()
    private val tempUnlockGrants = mutableMapOf<String, Long>()

    @Volatile
    private var configLoaded = false

    private val stateGeneration = AtomicLong(0L)

    @Volatile
    var onSweepExistingNotifications: (() -> Unit)? = null

    init {
        _sessionStats.value = FocusGuardSnapshotStore.loadStats(context)

        // Hydrate any valid (non-expired, pre-reboot-safe) temp unlocks after process death
        val snapshot = FocusGuardSnapshotStore.load(context)
        if (snapshot.tempUnlockedUntilElapsedMs.isNotEmpty()) {
            synchronized(tempUnlocks) {
                tempUnlocks.putAll(snapshot.tempUnlockedUntilElapsedMs)
                tempUnlockGrants.putAll(snapshot.tempUnlockGrantedAtElapsedMs)
            }
        }

        scope.launch {
            loadConfigFromDb()
            val timerState = stateRepository.timerState.value
            syncTimerState(timerState.timerRunning, timerState.timerMode)
        }

        // Re-sync per-Topic presets automatically if the active Topic changes
        scope.launch {
            stateRepository.currentTopicId
                .drop(1)
                .collect {
                    val timerState = stateRepository.timerState.value
                    syncTimerState(timerState.timerRunning, timerState.timerMode)
                }
        }
    }

    private suspend fun loadConfigFromDb(): FocusGuardConfig {
        val blocklistOverrides = mutableMapOf<Long, Set<Long>>()
        val allowlistOverrides = mutableMapOf<Long, Set<Long>>()
        for (topicId in topicRepository.getTopicIds()) {
            val rawBlock = preferenceRepository.getStringPreference(
                FocusGuardPrefKeys.topicGroupIdsKey(topicId, FocusGuardMode.BLOCKLIST)
            )
            if (rawBlock != null && rawBlock != NO_OVERRIDE_SENTINEL) {
                blocklistOverrides[topicId] = FocusGuardPolicyResolver.parseGroupIds(rawBlock)
            }
            val rawAllow = preferenceRepository.getStringPreference(
                FocusGuardPrefKeys.topicGroupIdsKey(topicId, FocusGuardMode.ALLOWLIST)
            )
            if (rawAllow != null && rawAllow != NO_OVERRIDE_SENTINEL) {
                allowlistOverrides[topicId] = FocusGuardPolicyResolver.parseGroupIds(rawAllow)
            }
        }

        val durationMinutes = FocusGuardConfig.clampTempUnlockMinutes(
            preferenceRepository.getIntPreference(FocusGuardPrefKeys.TEMP_UNLOCK_DURATION_MINUTES)
                ?: FocusGuardConfig.DEFAULT_TEMP_UNLOCK_MINUTES
        )

        val loaded = FocusGuardConfig(
            enabled = preferenceRepository.getBooleanPreference(FocusGuardPrefKeys.ENABLED) ?: false,
            mode = FocusGuardMode.fromStored(
                preferenceRepository.getStringPreference(FocusGuardPrefKeys.MODE)
            ),
            blockApps = preferenceRepository.getBooleanPreference(FocusGuardPrefKeys.BLOCK_APPS) ?: true,
            suppressNotifications = preferenceRepository.getBooleanPreference(
                FocusGuardPrefKeys.SUPPRESS_NOTIFICATIONS
            ) ?: true,
            dismissExistingNotifications = preferenceRepository.getBooleanPreference(
                FocusGuardPrefKeys.DISMISS_EXISTING_NOTIFICATIONS
            ) ?: false,
            allowTempUnlock = preferenceRepository.getBooleanPreference(
                FocusGuardPrefKeys.ALLOW_TEMP_UNLOCK
            ) ?: true,
            tempUnlockDurationMinutes = durationMinutes,
            activeGroupIds = FocusGuardPolicyResolver.parseGroupIds(
                preferenceRepository.getStringPreference(FocusGuardPrefKeys.ACTIVE_GROUP_IDS)
            ),
            activeAllowlistGroupIds = FocusGuardPolicyResolver.parseGroupIds(
                preferenceRepository.getStringPreference(FocusGuardPrefKeys.ACTIVE_ALLOWLIST_GROUP_IDS)
            ),
            topicGroupOverrides = blocklistOverrides,
            topicAllowlistGroupOverrides = allowlistOverrides
        )
        _config.value = loaded
        configLoaded = true
        return loaded
    }

    private suspend fun saveConfigToDb(cfg: FocusGuardConfig) {
        preferenceRepository.saveBooleanPreference(FocusGuardPrefKeys.ENABLED, cfg.enabled)
        preferenceRepository.saveStringPreference(FocusGuardPrefKeys.MODE, cfg.mode.name)
        preferenceRepository.saveBooleanPreference(FocusGuardPrefKeys.BLOCK_APPS, cfg.blockApps)
        preferenceRepository.saveBooleanPreference(
            FocusGuardPrefKeys.SUPPRESS_NOTIFICATIONS,
            cfg.suppressNotifications
        )
        preferenceRepository.saveBooleanPreference(
            FocusGuardPrefKeys.DISMISS_EXISTING_NOTIFICATIONS,
            cfg.dismissExistingNotifications
        )
        preferenceRepository.saveBooleanPreference(
            FocusGuardPrefKeys.ALLOW_TEMP_UNLOCK,
            cfg.allowTempUnlock
        )
        preferenceRepository.saveIntPreference(
            FocusGuardPrefKeys.TEMP_UNLOCK_DURATION_MINUTES,
            cfg.clampedTempUnlockMinutes
        )
        preferenceRepository.saveStringPreference(
            FocusGuardPrefKeys.ACTIVE_GROUP_IDS,
            FocusGuardPolicyResolver.formatGroupIds(cfg.activeGroupIds)
        )
        preferenceRepository.saveStringPreference(
            FocusGuardPrefKeys.ACTIVE_ALLOWLIST_GROUP_IDS,
            FocusGuardPolicyResolver.formatGroupIds(cfg.activeAllowlistGroupIds)
        )
        for ((topicId, groupIds) in cfg.topicGroupOverrides) {
            preferenceRepository.saveStringPreference(
                FocusGuardPrefKeys.topicGroupIdsKey(topicId, FocusGuardMode.BLOCKLIST),
                FocusGuardPolicyResolver.formatGroupIds(groupIds)
            )
        }
        for ((topicId, groupIds) in cfg.topicAllowlistGroupOverrides) {
            preferenceRepository.saveStringPreference(
                FocusGuardPrefKeys.topicGroupIdsKey(topicId, FocusGuardMode.ALLOWLIST),
                FocusGuardPolicyResolver.formatGroupIds(groupIds)
            )
        }
    }

    override suspend fun syncTimerState(
        timerRunning: Boolean,
        timerMode: TimerMode,
        triggerInitialNotificationSweep: Boolean
    ) {
        val generation = stateGeneration.incrementAndGet()
        mutex.withLock {
            // Abort if a newer sync or releaseAll() superseded this call while waiting
            if (stateGeneration.get() != generation) return@withLock

            val currentConfig = if (configLoaded) _config.value else loadConfigFromDb()
            val wasEnforced = _effectiveState.value.isFocusSessionEnforced
            val now = SystemClock.elapsedRealtime()
            val topicId = stateRepository.currentTopicId.value

            // Prune expired or post-reboot stale temp unlocks
            val (unlocksCopy, grantsCopy) = synchronized(tempUnlocks) {
                tempUnlocks.entries.removeAll { (_, until) ->
                    until <= now || (until - now) > FocusGuardEffectiveState.MAX_TEMP_UNLOCK_DURATION_MS
                }
                tempUnlockGrants.entries.removeAll { (pkg, _) -> pkg !in tempUnlocks }
                tempUnlocks.toMap() to tempUnlockGrants.toMap()
            }

            val resolved = if (currentConfig.enabled && timerRunning && timerMode == TimerMode.FOCUS) {
                val effectiveGroupIds = currentConfig.effectiveGroupIdsFor(topicId)
                val packages = groupRepository.getPackageNamesForGroups(effectiveGroupIds)
                val protected = safetyAllowlist.getProtectedPackages()

                FocusGuardPolicyResolver.resolveEffectiveState(
                    config = currentConfig,
                    selectedPackages = packages,
                    timerRunning = timerRunning,
                    timerMode = timerMode,
                    safetyExcludedPackages = protected,
                    tempUnlockedUntilElapsedMs = unlocksCopy,
                    tempUnlockGrantedAtElapsedMs = grantsCopy,
                    nowElapsedMs = now
                )
            } else {
                FocusGuardEffectiveState.Inactive
            }

            if (stateGeneration.get() != generation) return@withLock

            // Reset counters when a brand-new focus session starts
            if (!wasEnforced && resolved.isFocusSessionEnforced && triggerInitialNotificationSweep) {
                clearSessionStats()
            }

            _effectiveState.value = resolved
            FocusGuardSnapshotStore.save(context, resolved)

            if (resolved.isFocusSessionEnforced && resolved.shouldSuppressNotifications) {
                requestNotificationListenerRebindIfNeeded()
                if (resolved.shouldDismissExistingOnStart && (triggerInitialNotificationSweep || !wasEnforced)) {
                    onSweepExistingNotifications?.invoke()
                }
            }
        }
    }

    override fun releaseAll() {
        stateGeneration.incrementAndGet()
        synchronized(tempUnlocks) {
            tempUnlocks.clear()
            tempUnlockGrants.clear()
        }
        _effectiveState.value = FocusGuardEffectiveState.Inactive
        FocusGuardSnapshotStore.clear(context)
    }

    override suspend fun updateConfig(transform: (FocusGuardConfig) -> FocusGuardConfig) {
        val updated = mutex.withLock {
            val current = if (configLoaded) _config.value else loadConfigFromDb()
            val rawNext = transform(current)
            val next = rawNext.copy(
                tempUnlockDurationMinutes = FocusGuardConfig.clampTempUnlockMinutes(
                    rawNext.tempUnlockDurationMinutes
                )
            )
            _config.value = next
            saveConfigToDb(next)
            next
        }
        val timerState = stateRepository.timerState.value
        syncTimerState(
            timerRunning = timerState.timerRunning,
            timerMode = timerState.timerMode,
            triggerInitialNotificationSweep = updated.dismissExistingNotifications
        )
    }

    override suspend fun setTopicGroupOverride(
        topicId: Long,
        groupIds: Set<Long>?,
        mode: FocusGuardMode
    ) {
        mutex.withLock {
            val current = if (configLoaded) _config.value else loadConfigFromDb()
            val nextOverrides = current.topicOverridesFor(mode).toMutableMap()
            val key = FocusGuardPrefKeys.topicGroupIdsKey(topicId, mode)
            if (groupIds == null) {
                nextOverrides.remove(topicId)
                preferenceRepository.saveStringPreference(key, NO_OVERRIDE_SENTINEL)
            } else {
                nextOverrides[topicId] = groupIds
                preferenceRepository.saveStringPreference(
                    key,
                    FocusGuardPolicyResolver.formatGroupIds(groupIds)
                )
            }
            _config.value = when (mode) {
                FocusGuardMode.BLOCKLIST -> current.copy(topicGroupOverrides = nextOverrides)
                FocusGuardMode.ALLOWLIST -> current.copy(topicAllowlistGroupOverrides = nextOverrides)
            }
        }
        val timerState = stateRepository.timerState.value
        syncTimerState(timerRunning = timerState.timerRunning, timerMode = timerState.timerMode)
    }

    override fun grantTempUnlock(packageName: String, durationMs: Long) {
        val now = SystemClock.elapsedRealtime()
        val clampedMs = durationMs.coerceIn(1_000L, FocusGuardEffectiveState.MAX_TEMP_UNLOCK_DURATION_MS)
        val until = now + clampedMs
        val (unlocksCopy, grantsCopy) = synchronized(tempUnlocks) {
            tempUnlocks[packageName] = until
            tempUnlockGrants[packageName] = now
            tempUnlocks.toMap() to tempUnlockGrants.toMap()
        }
        val current = _effectiveState.value
        if (current.isFocusSessionEnforced) {
            val updated = current.copy(
                tempUnlockedUntilElapsedMs = unlocksCopy,
                tempUnlockGrantedAtElapsedMs = grantsCopy
            )
            _effectiveState.value = updated
            FocusGuardSnapshotStore.save(context, updated)
        }
    }

    override fun revokeTempUnlock(packageName: String) {
        val (unlocksCopy, grantsCopy) = synchronized(tempUnlocks) {
            tempUnlocks.remove(packageName)
            tempUnlockGrants.remove(packageName)
            tempUnlocks.toMap() to tempUnlockGrants.toMap()
        }
        val current = _effectiveState.value
        if (current.isFocusSessionEnforced) {
            val updated = current.copy(
                tempUnlockedUntilElapsedMs = unlocksCopy,
                tempUnlockGrantedAtElapsedMs = grantsCopy
            )
            _effectiveState.value = updated
            FocusGuardSnapshotStore.save(context, updated)
        }
    }

    override fun clearAllTempUnlocks() {
        synchronized(tempUnlocks) {
            tempUnlocks.clear()
            tempUnlockGrants.clear()
        }
        val current = _effectiveState.value
        if (current.isFocusSessionEnforced) {
            val updated = current.copy(
                tempUnlockedUntilElapsedMs = emptyMap(),
                tempUnlockGrantedAtElapsedMs = emptyMap()
            )
            _effectiveState.value = updated
            FocusGuardSnapshotStore.save(context, updated)
        }
    }

    override fun recordAppDeflected() {
        val updated = _sessionStats.updateAndGet { current ->
            current.copy(deflectedAppsCount = current.deflectedAppsCount + 1)
        }
        FocusGuardSnapshotStore.saveStats(context, updated)
    }

    override fun recordNotificationDismissed(packageName: String) {
        val updated = _sessionStats.updateAndGet { current ->
            val nextMap = current.dismissedNotificationsByPackage.toMutableMap()
            nextMap[packageName] = (nextMap[packageName] ?: 0) + 1
            current.copy(dismissedNotificationsByPackage = nextMap)
        }
        FocusGuardSnapshotStore.saveStats(context, updated)
    }

    override fun clearSessionStats() {
        val empty = FocusGuardSessionStats()
        _sessionStats.value = empty
        FocusGuardSnapshotStore.saveStats(context, empty)
    }

    override suspend fun onGroupDeleted(groupId: Long) {
        updateConfig { current ->
            current.copy(
                activeGroupIds = current.activeGroupIds - groupId,
                activeAllowlistGroupIds = current.activeAllowlistGroupIds - groupId,
                topicGroupOverrides = current.topicGroupOverrides.mapValues { (_, ids) -> ids - groupId },
                topicAllowlistGroupOverrides = current.topicAllowlistGroupOverrides.mapValues { (_, ids) -> ids - groupId }
            )
        }
    }

    override fun getProtectedPackages(): Set<String> = safetyAllowlist.getProtectedPackages()

    private fun requestNotificationListenerRebindIfNeeded() {
        if (!FocusGuardPermissions.isNotificationListenerEnabled(context)) return
        if (FocusGuardNotificationListenerService.isConnected) return
        runCatching {
            NotificationListenerService.requestRebind(
                ComponentName(context, FocusGuardNotificationListenerService::class.java)
            )
        }
    }

    companion object {
        const val NO_OVERRIDE_SENTINEL = "__GLOBAL__"
    }
}
