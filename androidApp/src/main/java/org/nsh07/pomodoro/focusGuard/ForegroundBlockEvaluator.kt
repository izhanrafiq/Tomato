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

/** Single foreground-resume event fed into [ForegroundBlockEvaluator]. */
data class ForegroundEvent(
    val packageName: String,
    val timestampMs: Long
)

/**
 * Pure, testable decision engine for [FocusGuardAppMonitor].
 *
 * Handles:
 * - Batch inspection so a blocked app that immediately bounces to a permission dialog
 *   (`*.permissioncontroller`) or Google Sign-In (`gms`/`gsf`) is still caught.
 * - Cancelling interception when the user explicitly returns to Home or Tomato in the same batch.
 * - Remembering which real app launched a transient helper (even while temporarily unlocked) so
 *   tapping **Re-block** or letting a temp pass expire still blocks returning to the helper screen.
 * - Deduplicating events across the query overlap window via `seenEvents` so late-flushed events
 *   with timestamps earlier than `lastEventTimestampMs` (e.g., Calendar flushed just after Google
 *   Sign-In) are still caught without letting replayed pre-Home events move foreground state back.
 * - Wall-clock rollback recovery (`lastEventTimestampMs > nowWallMs`).
 */
class ForegroundBlockEvaluator(
    private val selfPackageName: String,
    private val initialLookbackMs: Long = 5_000L,
    private val queryOverlapMs: Long = 1_500L,
    private val blockDebounceMs: Long = 600L
) {
    var lastEventTimestampMs: Long = 0L
        private set

    var currentForegroundPackage: String? = null
        private set

    private var currentForegroundTimestampMs: Long = 0L
    private var lastHomeOrTomatoTimestampMs: Long = 0L
    private var lastRealAppPackage: String? = null
    private var lastRealAppTimestampMs: Long = 0L
    private val transientHelperOwners = mutableMapOf<String, String>()
    private val transientHelperOwnerTimestamps = mutableMapOf<String, Long>()
    private val seenEvents = mutableSetOf<ForegroundEvent>()
    private var lastBlockedPackage: String? = null
    private var lastBlockLaunchElapsedMs: Long = 0L

    fun reset(nowWallMs: Long) {
        lastEventTimestampMs = nowWallMs - initialLookbackMs
        currentForegroundPackage = null
        currentForegroundTimestampMs = 0L
        lastHomeOrTomatoTimestampMs = 0L
        lastRealAppPackage = null
        lastRealAppTimestampMs = 0L
        transientHelperOwners.clear()
        transientHelperOwnerTimestamps.clear()
        seenEvents.clear()
        lastBlockedPackage = null
        lastBlockLaunchElapsedMs = 0L
    }

    /**
     * Computes the `queryEvents` window start timestamp, recovering automatically if the wall
     * clock shifted backwards past [lastEventTimestampMs].
     */
    fun nextQueryStartMs(nowWallMs: Long): Long {
        if (lastEventTimestampMs > nowWallMs) {
            lastEventTimestampMs = nowWallMs - initialLookbackMs
            currentForegroundTimestampMs = 0L
            lastHomeOrTomatoTimestampMs = 0L
            lastRealAppTimestampMs = 0L
            transientHelperOwnerTimestamps.clear()
            seenEvents.clear()
        }
        return (lastEventTimestampMs - queryOverlapMs).coerceAtMost(nowWallMs)
    }

    /**
     * Evaluates a chronologically ordered batch of resumed events and returns the package to block,
     * or `null` if no block screen should be launched on this tick.
     */
    fun evaluate(
        events: List<ForegroundEvent>,
        effective: FocusGuardEffectiveState,
        protectedPackages: Set<String>,
        homeLauncherPackages: Set<String>,
        nowElapsedMs: Long
    ): String? {
        var blockedInBatch: String? = null
        var blockedInBatchTimestamp = -1L
        var latestTimestamp = lastEventTimestampMs
        var latestFgPackage = currentForegroundPackage
        var latestFgTimestamp = currentForegroundTimestampMs
        val minValidTimestamp = (lastEventTimestampMs - queryOverlapMs).coerceAtLeast(0L)

        for (event in events) {
            val ts = event.timestampMs
            val pkg = event.packageName
            if (pkg.isBlank()) continue
            if (ts < minValidTimestamp || !seenEvents.add(event)) continue

            if (ts > latestTimestamp) {
                latestTimestamp = ts
            }

            // Ignore late-flushed events older than a confirmed return to Home or Tomato
            if (ts < lastHomeOrTomatoTimestampMs) continue

            val isHomeOrTomato = pkg in homeLauncherPackages || pkg == selfPackageName
            val isHelper = isTransientHelper(pkg)

            if (isHomeOrTomato) {
                if (ts > lastHomeOrTomatoTimestampMs) {
                    lastHomeOrTomatoTimestampMs = ts
                }
            } else if (!isHelper) {
                if (pkg !in protectedPackages) {
                    if (ts >= lastRealAppTimestampMs) {
                        lastRealAppPackage = pkg
                        lastRealAppTimestampMs = ts
                    }
                    // Late-flushed real app arriving after its own helper (e.g., Calendar flushed
                    // just after Google Sign-In) claims ownership of that active helper screen.
                    val fg = latestFgPackage
                    if (fg != null && isTransientHelper(fg) && ts <= latestFgTimestamp) {
                        updateHelperOwner(fg, pkg, ts)
                    }
                }
            } else {
                val prevFg = latestFgPackage
                if (prevFg != null && !isTransientHelper(prevFg) &&
                    prevFg != selfPackageName && prevFg !in homeLauncherPackages &&
                    prevFg !in protectedPackages
                ) {
                    updateHelperOwner(pkg, prevFg, latestFgTimestamp)
                } else if ((prevFg == null || prevFg in protectedPackages) &&
                    lastRealAppPackage != null &&
                    lastRealAppTimestampMs >= lastHomeOrTomatoTimestampMs
                ) {
                    updateHelperOwner(pkg, lastRealAppPackage!!, lastRealAppTimestampMs)
                }
            }

            val effectivePkg = if (isHelper) transientHelperOwners[pkg] ?: pkg else pkg
            val isCurrentFgHelper = latestFgPackage != null && isTransientHelper(latestFgPackage)
            if (effective.shouldBlockPackage(effectivePkg, protectedPackages, nowElapsedMs)) {
                if (ts >= blockedInBatchTimestamp && (ts >= latestFgTimestamp || isCurrentFgHelper)) {
                    blockedInBatch = effectivePkg
                    blockedInBatchTimestamp = ts
                }
            } else if ((isHomeOrTomato || (!isHelper && pkg !in protectedPackages)) &&
                ts >= blockedInBatchTimestamp
            ) {
                blockedInBatch = null
            }

            if (ts >= latestFgTimestamp) {
                latestFgTimestamp = ts
                latestFgPackage = pkg
            }
        }

        lastEventTimestampMs = latestTimestamp
        currentForegroundPackage = latestFgPackage
        currentForegroundTimestampMs = latestFgTimestamp
        val cutoffMs = (latestTimestamp - queryOverlapMs).coerceAtLeast(0L)
        seenEvents.removeAll { it.timestampMs < cutoffMs }

        val packageToBlock = when {
            blockedInBatch != null -> blockedInBatch
            else -> {
                val fg = currentForegroundPackage ?: return null
                val effectiveFg = if (isTransientHelper(fg)) transientHelperOwners[fg] ?: fg else fg
                if (effective.shouldBlockPackage(effectiveFg, protectedPackages, nowElapsedMs)) {
                    effectiveFg
                } else {
                    null
                }
            }
        }

        if (packageToBlock == null) {
            val fg = currentForegroundPackage
            if (fg != null && fg != selfPackageName && !isTransientHelper(fg)) {
                lastBlockedPackage = null
            }
            return null
        }

        if (packageToBlock == lastBlockedPackage &&
            nowElapsedMs - lastBlockLaunchElapsedMs < blockDebounceMs
        ) {
            return null
        }

        lastBlockedPackage = packageToBlock
        lastBlockLaunchElapsedMs = nowElapsedMs
        return packageToBlock
    }

    private fun updateHelperOwner(helper: String, owner: String, ownerTimestampMs: Long) {
        val prevOwnerTs = transientHelperOwnerTimestamps[helper] ?: Long.MIN_VALUE
        if (ownerTimestampMs >= prevOwnerTs) {
            transientHelperOwners[helper] = owner
            transientHelperOwnerTimestamps[helper] = ownerTimestampMs
        }
    }

    private fun isTransientHelper(packageName: String): Boolean =
        packageName.endsWith(".permissioncontroller") ||
            packageName.endsWith(".packageinstaller") ||
            packageName == "com.google.android.gms" ||
            packageName == "com.google.android.gsf"
}
