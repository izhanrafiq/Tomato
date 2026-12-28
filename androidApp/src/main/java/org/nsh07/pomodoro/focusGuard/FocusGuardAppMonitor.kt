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

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import org.nsh07.pomodoro.BuildConfig
import kotlin.coroutines.coroutineContext

/**
 * Monitors the foreground app using [UsageStatsManager] without requiring an AccessibilityService
 * (avoiding banking/UPI restrictions triggered by enabled accessibility services).
 *
 * Zero polling occurs when Focus Guard is disabled, paused, on break, or idle: [start] is called
 * only while `effectiveState.isFocusSessionEnforced && effectiveState.shouldBlockApps`, and [stop]
 * cancels the loop immediately.
 */
class FocusGuardAppMonitor(
    private val context: Context,
    private val safetyAllowlist: FocusGuardSafetyAllowlist
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val usageStatsManager by lazy {
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
    }
    private val powerManager by lazy {
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    }

    private val stateLock = Any()
    private val evaluator = ForegroundBlockEvaluator(
        selfPackageName = context.packageName,
        initialLookbackMs = INITIAL_LOOKBACK_MS,
        queryOverlapMs = QUERY_OVERLAP_MS,
        blockDebounceMs = BLOCK_DEBOUNCE_MS
    )

    private var monitorJob: Job? = null

    fun start(
        effectiveStateProvider: () -> FocusGuardEffectiveState,
        onAppDeflected: () -> Unit
    ) {
        synchronized(stateLock) {
            if (monitorJob?.isActive == true) return
            evaluator.reset(System.currentTimeMillis())

            monitorJob = scope.launch {
                val ownerJob = coroutineContext.job
                while (isActive) {
                    val interactive = powerManager?.isInteractive ?: true
                    if (interactive) {
                        val nextDelayMs = tick(ownerJob, effectiveStateProvider, onAppDeflected)
                        if (nextDelayMs < 0L) break
                        delay(nextDelayMs)
                    } else {
                        delay(SCREEN_OFF_POLL_INTERVAL_MS)
                    }
                }
            }
        }
    }

    fun stop() {
        synchronized(stateLock) {
            monitorJob?.cancel()
            monitorJob = null
            evaluator.reset(System.currentTimeMillis())
        }
    }

    private fun tick(
        ownerJob: Job,
        effectiveStateProvider: () -> FocusGuardEffectiveState,
        onAppDeflected: () -> Unit
    ): Long {
        if (!FocusGuardPermissions.isUsageStatsEnabled(context)) {
            return MISSING_PERMISSION_POLL_INTERVAL_MS
        }

        val effective = effectiveStateProvider()
        if (!effective.isFocusSessionEnforced || !effective.shouldBlockApps) {
            synchronized(stateLock) {
                // Only clear if no newer start() replaced this job
                if (monitorJob === ownerJob) {
                    monitorJob = null
                    evaluator.reset(System.currentTimeMillis())
                }
            }
            return STOP_MONITOR
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            !FocusGuardPermissions.isOverlayEnabled(context)
        ) {
            return MISSING_PERMISSION_POLL_INTERVAL_MS
        }

        val usm = usageStatsManager ?: return MISSING_PERMISSION_POLL_INTERVAL_MS
        val nowWallMs = System.currentTimeMillis()
        val nowElapsedMs = SystemClock.elapsedRealtime()
        val protected = safetyAllowlist.getProtectedPackages()
        val homeLaunchers = safetyAllowlist.getHomeLauncherPackages()

        val windowStartMs = synchronized(stateLock) {
            if (monitorJob !== ownerJob) return STOP_MONITOR
            evaluator.nextQueryStartMs(nowWallMs)
        }

        val events = queryForegroundEvents(usm, windowStartMs, nowWallMs)

        val packageToBlock = synchronized(stateLock) {
            if (monitorJob !== ownerJob) return STOP_MONITOR
            evaluator.evaluate(
                events = events,
                effective = effective,
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = nowElapsedMs
            )
        } ?: return POLL_INTERVAL_MS

        val blockIntent = Intent(context, FocusGuardBlockActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
            putExtra(FocusGuardBlockActivity.EXTRA_BLOCKED_PACKAGE, packageToBlock)
        }
        runCatching { context.startActivity(blockIntent) }
            .onFailure { e ->
                if (BuildConfig.DEBUG) {
                    Log.w(TAG, "Failed to launch block screen for $packageToBlock: ${e.message}")
                }
            }
            .onSuccess {
                onAppDeflected()
                if (BuildConfig.DEBUG) {
                    Log.d(TAG, "Blocked $packageToBlock")
                }
            }
        return POLL_INTERVAL_MS
    }

    private fun queryForegroundEvents(
        usm: UsageStatsManager,
        windowStartMs: Long,
        nowWallMs: Long
    ): List<ForegroundEvent> {
        val rawEvents = runCatching { usm.queryEvents(windowStartMs, nowWallMs) }.getOrNull()
            ?: return emptyList()

        val foregroundEventType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            UsageEvents.Event.ACTIVITY_RESUMED
        } else {
            @Suppress("DEPRECATION")
            UsageEvents.Event.MOVE_TO_FOREGROUND
        }

        val result = mutableListOf<ForegroundEvent>()
        val event = UsageEvents.Event()
        while (rawEvents.hasNextEvent()) {
            rawEvents.getNextEvent(event)
            if (event.eventType == foregroundEventType && !event.packageName.isNullOrBlank()) {
                result.add(ForegroundEvent(event.packageName, event.timeStamp))
            }
        }
        return result
    }

    private companion object {
        const val TAG = "FocusGuardMonitor"
        const val STOP_MONITOR = -1L
        const val POLL_INTERVAL_MS = 250L
        const val MISSING_PERMISSION_POLL_INTERVAL_MS = 2_000L
        const val SCREEN_OFF_POLL_INTERVAL_MS = 1_000L
        const val INITIAL_LOOKBACK_MS = 5_000L
        const val QUERY_OVERLAP_MS = 1_500L
        const val BLOCK_DEBOUNCE_MS = 600L
    }
}
