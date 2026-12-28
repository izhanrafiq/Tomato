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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ForegroundBlockEvaluatorTest {

    private val selfPkg = "org.nsh07.pomodoro"
    private val homeLaunchers = setOf("com.launcher.one", "com.launcher.two")
    private val protected = setOf(selfPkg, "com.google.android.permissioncontroller") + homeLaunchers

    private fun blockState(
        targets: Set<String> = setOf("com.google.android.calendar", "com.google.android.contacts"),
        tempUnlockedUntil: Map<String, Long> = emptyMap()
    ) = FocusGuardEffectiveState(
        isFocusSessionEnforced = true,
        mode = FocusGuardMode.BLOCKLIST,
        shouldBlockApps = true,
        shouldSuppressNotifications = true,
        allowTempUnlock = true,
        tempUnlockDurationMinutes = 3,
        targetPackages = targets,
        tempUnlockedUntilElapsedMs = tempUnlockedUntil
    )

    @Test
    fun blocksAppThatImmediatelyOpensPermissionDialogOrSignIn() {
        val evaluator = ForegroundBlockEvaluator(selfPackageName = selfPkg)
        evaluator.reset(nowWallMs = 10_000L)

        val toBlock = evaluator.evaluate(
            events = listOf(
                ForegroundEvent("com.google.android.contacts", 10_100L),
                ForegroundEvent("com.google.android.permissioncontroller", 10_120L)
            ),
            effective = blockState(),
            protectedPackages = protected,
            homeLauncherPackages = homeLaunchers,
            nowElapsedMs = 1_000L
        )

        assertEquals("com.google.android.contacts", toBlock)
    }

    @Test
    fun cancelsBlockingWhenUserReturnsToAnyHomeLauncherInSameBatch() {
        val evaluator = ForegroundBlockEvaluator(selfPackageName = selfPkg)
        evaluator.reset(nowWallMs = 10_000L)

        val toBlock = evaluator.evaluate(
            events = listOf(
                ForegroundEvent("com.google.android.calendar", 10_100L),
                ForegroundEvent("com.launcher.two", 10_150L)
            ),
            effective = blockState(),
            protectedPackages = protected,
            homeLauncherPackages = homeLaunchers,
            nowElapsedMs = 1_000L
        )

        assertNull(toBlock)
    }

    @Test
    fun reblocksGoogleSignInScreenAfterTempUnlockIsRevoked() {
        val evaluator = ForegroundBlockEvaluator(selfPackageName = selfPkg)
        evaluator.reset(nowWallMs = 10_000L)

        // Calendar is temporarily unlocked and launches Google Sign-In
        assertNull(
            evaluator.evaluate(
                events = listOf(
                    ForegroundEvent("com.google.android.calendar", 10_100L),
                    ForegroundEvent("com.google.android.gms", 10_120L)
                ),
                effective = blockState(tempUnlockedUntil = mapOf("com.google.android.calendar" to 200_000L)),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_000L
            )
        )

        // User switches back to Tomato and taps Re-block, then returns to Calendar's gms task
        assertNull(
            evaluator.evaluate(
                events = listOf(ForegroundEvent(selfPkg, 11_000L)),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 2_000L
            )
        )

        val afterReturn = evaluator.evaluate(
            events = listOf(ForegroundEvent("com.google.android.gms", 12_000L)),
            effective = blockState(),
            protectedPackages = protected,
            homeLauncherPackages = homeLaunchers,
            nowElapsedMs = 3_000L
        )

        assertEquals("com.google.android.calendar", afterReturn)
    }

    @Test
    fun allowedAppOverwritesTransientHelperOwner() {
        val evaluator = ForegroundBlockEvaluator(selfPackageName = selfPkg)
        evaluator.reset(nowWallMs = 10_000L)

        // Calendar opens gms while unlocked
        evaluator.evaluate(
            events = listOf(
                ForegroundEvent("com.google.android.calendar", 10_100L),
                ForegroundEvent("com.google.android.gms", 10_110L)
            ),
            effective = blockState(tempUnlockedUntil = mapOf("com.google.android.calendar" to 200_000L)),
            protectedPackages = protected,
            homeLauncherPackages = homeLaunchers,
            nowElapsedMs = 1_000L
        )

        // User opens Gmail (allowed), which then opens gms
        val result = evaluator.evaluate(
            events = listOf(
                ForegroundEvent("com.google.android.gm", 11_000L),
                ForegroundEvent("com.google.android.gms", 11_050L)
            ),
            effective = blockState(),
            protectedPackages = protected,
            homeLauncherPackages = homeLaunchers,
            nowElapsedMs = 2_000L
        )

        assertNull(result)
    }

    @Test
    fun handlesSameMillisecondLateFlushedEventsWithoutSkippingOrDoubleCounting() {
        val evaluator = ForegroundBlockEvaluator(selfPackageName = selfPkg)
        evaluator.reset(nowWallMs = 10_000L)

        // First batch delivers Calendar at ts=10_100 (allowed via temp unlock)
        assertNull(
            evaluator.evaluate(
                events = listOf(ForegroundEvent("com.google.android.calendar", 10_100L)),
                effective = blockState(tempUnlockedUntil = mapOf("com.google.android.calendar" to 200_000L)),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_000L
            )
        )

        // Second batch replays Calendar at ts=10_100 AND delivers gms flushed late at same ts=10_100
        assertNull(
            evaluator.evaluate(
                events = listOf(
                    ForegroundEvent("com.google.android.calendar", 10_100L),
                    ForegroundEvent("com.google.android.gms", 10_100L)
                ),
                effective = blockState(tempUnlockedUntil = mapOf("com.google.android.calendar" to 200_000L)),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_250L
            )
        )

        // Once pass is revoked, gms is STILL recognized as belonging to Calendar
        val blocked = evaluator.evaluate(
            events = listOf(ForegroundEvent("com.google.android.gms", 10_100L)),
            effective = blockState(),
            protectedPackages = protected,
            homeLauncherPackages = homeLaunchers,
            nowElapsedMs = 1_500L
        )
        assertEquals("com.google.android.calendar", blocked)
    }

    @Test
    fun recoversWhenWallClockMovesBackwards() {
        val evaluator = ForegroundBlockEvaluator(selfPackageName = selfPkg, initialLookbackMs = 5_000L)
        evaluator.reset(nowWallMs = 100_000L)

        // Advance lastEventTimestampMs far ahead
        evaluator.evaluate(
            events = listOf(ForegroundEvent("com.google.android.gm", 120_000L)),
            effective = blockState(),
            protectedPackages = protected,
            homeLauncherPackages = homeLaunchers,
            nowElapsedMs = 1_000L
        )
        assertEquals(120_000L, evaluator.lastEventTimestampMs)

        // Wall clock jumps backwards to 60_000
        val startMs = evaluator.nextQueryStartMs(nowWallMs = 60_000L)
        assertTrue(startMs <= 60_000L)

        val blocked = evaluator.evaluate(
            events = listOf(ForegroundEvent("com.google.android.calendar", 59_900L)),
            effective = blockState(),
            protectedPackages = protected,
            homeLauncherPackages = homeLaunchers,
            nowElapsedMs = 2_000L
        )
        assertEquals("com.google.android.calendar", blocked)
    }

    @Test
    fun ignoresReplayedEventOlderThanLastTimestamp() {
        val evaluator = ForegroundBlockEvaluator(selfPackageName = selfPkg)
        evaluator.reset(nowWallMs = 10_000L)

        // User is on Home at ts=10_200
        assertNull(
            evaluator.evaluate(
                events = listOf(ForegroundEvent("com.launcher.one", 10_200L)),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_000L
            )
        )

        // Next overlapping window replays an older Calendar event at ts=9_900
        val afterReplay = evaluator.evaluate(
            events = listOf(ForegroundEvent("com.google.android.calendar", 9_900L)),
            effective = blockState(),
            protectedPackages = protected,
            homeLauncherPackages = homeLaunchers,
            nowElapsedMs = 1_250L
        )

        assertNull(afterReplay)
        assertEquals("com.launcher.one", evaluator.currentForegroundPackage)
    }

    @Test
    fun debouncesRepeatedBlockAndResetsAfterLeavingApp() {
        val evaluator = ForegroundBlockEvaluator(selfPackageName = selfPkg, blockDebounceMs = 600L)
        evaluator.reset(nowWallMs = 10_000L)

        assertEquals(
            "com.google.android.calendar",
            evaluator.evaluate(
                events = listOf(ForegroundEvent("com.google.android.calendar", 10_100L)),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_000L
            )
        )

        // Within 600ms debounce window: suppressed
        assertNull(
            evaluator.evaluate(
                events = emptyList(),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_500L
            )
        )

        // Past 600ms debounce window: allowed to re-launch
        assertEquals(
            "com.google.android.calendar",
            evaluator.evaluate(
                events = emptyList(),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_650L
            )
        )

        // Visiting another non-Tomato app resets debounce so returning blocks immediately
        assertNull(
            evaluator.evaluate(
                events = listOf(ForegroundEvent("com.google.android.gm", 10_200L)),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_700L
            )
        )
        assertEquals(
            "com.google.android.calendar",
            evaluator.evaluate(
                events = listOf(ForegroundEvent("com.google.android.calendar", 10_250L)),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_750L
            )
        )
    }

    @Test
    fun blocksCalendarWhenItFlushesAfterGoogleSignIn() {
        val evaluator = ForegroundBlockEvaluator(selfPackageName = selfPkg)
        evaluator.reset(nowWallMs = 10_000L)

        // User starts on Home at ts=9_900
        assertNull(
            evaluator.evaluate(
                events = listOf(ForegroundEvent("com.launcher.one", 9_900L)),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 900L
            )
        )

        // Tick 1: UsageStats flushes Google Sign-In (gms) before Calendar's earlier resume event
        assertNull(
            evaluator.evaluate(
                events = listOf(ForegroundEvent("com.google.android.gms", 10_050L)),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_050L
            )
        )

        // Tick 2: overlapping window now delivers Calendar at ts=10_010 alongside replayed gms
        assertEquals(
            "com.google.android.calendar",
            evaluator.evaluate(
                events = listOf(
                    ForegroundEvent("com.google.android.calendar", 10_010L),
                    ForegroundEvent("com.google.android.gms", 10_050L)
                ),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_300L
            )
        )

        // User returns to Tomato, then goes back to the same gms screen: still blocked as Calendar
        assertNull(
            evaluator.evaluate(
                events = listOf(ForegroundEvent(selfPkg, 10_500L)),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_800L
            )
        )
        assertEquals(
            "com.google.android.calendar",
            evaluator.evaluate(
                events = listOf(ForegroundEvent("com.google.android.gms", 11_000L)),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 2_300L
            )
        )
    }

    @Test
    fun lateFlushedAllowedAppReclaimsGoogleSignInOwnership() {
        val evaluator = ForegroundBlockEvaluator(selfPackageName = selfPkg)
        evaluator.reset(nowWallMs = 10_000L)

        // Previously Calendar owned gms
        assertEquals(
            "com.google.android.calendar",
            evaluator.evaluate(
                events = listOf(
                    ForegroundEvent("com.google.android.calendar", 9_000L),
                    ForegroundEvent("com.google.android.gms", 9_020L)
                ),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 500L
            )
        )

        // Return Home, then open Gmail which immediately opens gms (gms flushed first)
        assertNull(
            evaluator.evaluate(
                events = listOf(ForegroundEvent("com.launcher.one", 9_500L)),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_000L
            )
        )
        // gms arrives before Gmail's resume event
        assertEquals(
            "com.google.android.calendar",
            evaluator.evaluate(
                events = listOf(ForegroundEvent("com.google.android.gms", 10_050L)),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_200L
            )
        )
        // Next tick delivers Gmail at ts=10_010; it reclaims gms ownership so gms stops blocking
        assertNull(
            evaluator.evaluate(
                events = listOf(
                    ForegroundEvent("com.google.android.gm", 10_010L),
                    ForegroundEvent("com.google.android.gms", 10_050L)
                ),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_450L
            )
        )
    }

    @Test
    fun doesNotFalselyBlockAllowedAppAfterDirectSwitchFromBlockedApp() {
        val sameBatchEvaluator = ForegroundBlockEvaluator(selfPackageName = selfPkg)
        sameBatchEvaluator.reset(nowWallMs = 10_000L)

        // Same batch: user switches directly from Calendar to Gmail (no Home event between them)
        assertNull(
            sameBatchEvaluator.evaluate(
                events = listOf(
                    ForegroundEvent("com.google.android.calendar", 10_010L),
                    ForegroundEvent("com.google.android.gm", 10_050L)
                ),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_000L
            )
        )

        val lateFlushEvaluator = ForegroundBlockEvaluator(selfPackageName = selfPkg)
        lateFlushEvaluator.reset(nowWallMs = 10_000L)

        // Tick 1: only Gmail flushed
        assertNull(
            lateFlushEvaluator.evaluate(
                events = listOf(ForegroundEvent("com.google.android.gm", 10_000L)),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_000L
            )
        )

        // Tick 2: older Calendar resume event flushes late inside overlap window
        assertNull(
            lateFlushEvaluator.evaluate(
                events = listOf(ForegroundEvent("com.google.android.calendar", 9_800L)),
                effective = blockState(),
                protectedPackages = protected,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_250L
            )
        )
        assertEquals("com.google.android.gm", lateFlushEvaluator.currentForegroundPackage)
    }

    @Test
    fun blocksCalendarWhenSignInPassesThroughSettingsTrampoline() {
        val evaluator = ForegroundBlockEvaluator(selfPackageName = selfPkg)
        evaluator.reset(nowWallMs = 10_000L)
        val protectedWithSettings = protected + "com.android.settings"

        assertEquals(
            "com.google.android.calendar",
            evaluator.evaluate(
                events = listOf(
                    ForegroundEvent("com.google.android.calendar", 10_010L),
                    ForegroundEvent("com.android.settings", 10_020L),
                    ForegroundEvent("com.google.android.gms", 10_030L)
                ),
                effective = blockState(),
                protectedPackages = protectedWithSettings,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_000L
            )
        )

        // Returning to Tomato and then straight back to gms still blocks as Calendar
        assertNull(
            evaluator.evaluate(
                events = listOf(ForegroundEvent(selfPkg, 10_500L)),
                effective = blockState(),
                protectedPackages = protectedWithSettings,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_500L
            )
        )
        assertEquals(
            "com.google.android.calendar",
            evaluator.evaluate(
                events = listOf(ForegroundEvent("com.google.android.gms", 11_000L)),
                effective = blockState(),
                protectedPackages = protectedWithSettings,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 2_000L
            )
        )

        // Fresh launch of Home -> Settings -> gms after an earlier Calendar session stays unblocked
        val fresh = ForegroundBlockEvaluator(selfPackageName = selfPkg)
        fresh.reset(nowWallMs = 10_000L)
        assertEquals(
            "com.google.android.calendar",
            fresh.evaluate(
                events = listOf(ForegroundEvent("com.google.android.calendar", 9_000L)),
                effective = blockState(),
                protectedPackages = protectedWithSettings,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 500L
            )
        )
        assertNull(
            fresh.evaluate(
                events = listOf(
                    ForegroundEvent("com.launcher.one", 9_500L),
                    ForegroundEvent("com.android.settings", 10_000L),
                    ForegroundEvent("com.google.android.gms", 10_050L)
                ),
                effective = blockState(),
                protectedPackages = protectedWithSettings,
                homeLauncherPackages = homeLaunchers,
                nowElapsedMs = 1_200L
            )
        )
    }
}
