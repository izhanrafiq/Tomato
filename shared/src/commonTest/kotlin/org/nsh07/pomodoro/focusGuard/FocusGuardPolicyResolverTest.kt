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

import org.nsh07.pomodoro.data.FocusAppGroup
import org.nsh07.pomodoro.data.FocusAppGroupPackage
import org.nsh07.pomodoro.data.FocusAppGroupWithPackages
import org.nsh07.pomodoro.ui.timerScreen.viewModel.TimerMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FocusGuardPolicyResolverTest {

    private val socialGroup = FocusAppGroupWithPackages(
        group = FocusAppGroup(id = 1L, name = "Social"),
        packages = listOf(
            FocusAppGroupPackage(1L, "com.example.social"),
            FocusAppGroupPackage(1L, "com.example.chat")
        )
    )

    private val entertainmentGroup = FocusAppGroupWithPackages(
        group = FocusAppGroup(id = 2L, name = "Entertainment"),
        packages = listOf(
            FocusAppGroupPackage(2L, "com.example.video"),
            FocusAppGroupPackage(2L, "com.example.social") // overlapping membership
        )
    )

    @Test
    fun parseAndFormatGroupIds_roundTripsSortedUniqueIds() {
        assertEquals(emptySet(), FocusGuardPolicyResolver.parseGroupIds(null))
        assertEquals(emptySet(), FocusGuardPolicyResolver.parseGroupIds(""))
        assertEquals(emptySet(), FocusGuardPolicyResolver.parseGroupIds("abc, ,"))
        assertEquals(setOf(1L, 3L, 9L), FocusGuardPolicyResolver.parseGroupIds("9, 1, 3, 1, bad"))
        assertEquals("1,3,9", FocusGuardPolicyResolver.formatGroupIds(setOf(9L, 1L, 3L)))
    }

    @Test
    fun resolvePackages_unionsMultipleSelectedGroups() {
        val packages = FocusGuardPolicyResolver.resolvePackages(
            groups = listOf(socialGroup, entertainmentGroup),
            activeGroupIds = setOf(1L, 2L)
        )
        assertEquals(
            setOf("com.example.social", "com.example.chat", "com.example.video"),
            packages
        )
    }

    @Test
    fun resolveEffectiveState_inactiveWhenDisabledOrPausedOrBreak() {
        val cfg = FocusGuardConfig(enabled = true, activeGroupIds = setOf(1L))
        val groups = listOf(socialGroup)

        assertFalse(
            FocusGuardPolicyResolver.resolveEffectiveState(
                config = cfg.copy(enabled = false),
                groups = groups,
                timerRunning = true,
                timerMode = TimerMode.FOCUS
            ).isFocusSessionEnforced
        )
        assertFalse(
            FocusGuardPolicyResolver.resolveEffectiveState(
                config = cfg,
                groups = groups,
                timerRunning = false,
                timerMode = TimerMode.FOCUS
            ).isFocusSessionEnforced
        )
        assertFalse(
            FocusGuardPolicyResolver.resolveEffectiveState(
                config = cfg,
                groups = groups,
                timerRunning = true,
                timerMode = TimerMode.SHORT_BREAK
            ).isFocusSessionEnforced
        )
        assertFalse(
            FocusGuardPolicyResolver.resolveEffectiveState(
                config = cfg,
                groups = groups,
                timerRunning = true,
                timerMode = TimerMode.LONG_BREAK
            ).isFocusSessionEnforced
        )
    }

    @Test
    fun resolveEffectiveState_respectsIndependentBlockAndSuppressToggles() {
        val groups = listOf(socialGroup)

        val blockOnly = FocusGuardPolicyResolver.resolveEffectiveState(
            config = FocusGuardConfig(
                enabled = true,
                blockApps = true,
                suppressNotifications = false,
                dismissExistingNotifications = true,
                activeGroupIds = setOf(1L)
            ),
            groups = groups,
            timerRunning = true,
            timerMode = TimerMode.FOCUS
        )
        assertTrue(blockOnly.isFocusSessionEnforced)
        assertTrue(blockOnly.shouldBlockApps)
        assertFalse(blockOnly.shouldSuppressNotifications)
        assertFalse(blockOnly.shouldDismissExistingOnStart)

        val suppressOnly = FocusGuardPolicyResolver.resolveEffectiveState(
            config = FocusGuardConfig(
                enabled = true,
                blockApps = false,
                suppressNotifications = true,
                dismissExistingNotifications = true,
                activeGroupIds = setOf(1L)
            ),
            groups = groups,
            timerRunning = true,
            timerMode = TimerMode.FOCUS
        )
        assertTrue(suppressOnly.isFocusSessionEnforced)
        assertFalse(suppressOnly.shouldBlockApps)
        assertTrue(suppressOnly.shouldSuppressNotifications)
        assertTrue(suppressOnly.shouldDismissExistingOnStart)

        val neither = FocusGuardPolicyResolver.resolveEffectiveState(
            config = FocusGuardConfig(
                enabled = true,
                blockApps = false,
                suppressNotifications = false,
                activeGroupIds = setOf(1L)
            ),
            groups = groups,
            timerRunning = true,
            timerMode = TimerMode.FOCUS
        )
        assertFalse(neither.isFocusSessionEnforced)
    }

    @Test
    fun resolveEffectiveState_excludesSafetyProtectedPackages() {
        val cfg = FocusGuardConfig(enabled = true, activeGroupIds = setOf(1L))
        val state = FocusGuardPolicyResolver.resolveEffectiveState(
            config = cfg,
            groups = listOf(socialGroup),
            timerRunning = true,
            timerMode = TimerMode.FOCUS,
            safetyExcludedPackages = setOf("com.example.chat")
        )
        assertEquals(setOf("com.example.social"), state.targetPackages)
    }

    @Test
    fun allowlistMode_blocksUnlistedAppsWhileProtectingSafetyPackages() {
        val protected = setOf("org.nsh07.pomodoro", "com.android.systemui", "com.android.settings")
        val cfg = FocusGuardConfig(
            enabled = true,
            mode = FocusGuardMode.ALLOWLIST,
            activeGroupIds = setOf(2L), // Blocklist selection must NOT leak into Allowlist
            activeAllowlistGroupIds = setOf(1L)
        )
        val state = FocusGuardPolicyResolver.resolveEffectiveState(
            config = cfg,
            groups = listOf(socialGroup, entertainmentGroup),
            timerRunning = true,
            timerMode = TimerMode.FOCUS,
            safetyExcludedPackages = protected
        )

        assertTrue(state.isFocusSessionEnforced)
        assertEquals(FocusGuardMode.ALLOWLIST, state.mode)
        // Allowed group apps pass through
        assertFalse(state.shouldBlockPackage("com.example.social", protected, nowElapsedMs = 1_000L))
        assertFalse(state.shouldSuppressNotificationForPackage("com.example.chat", protected, 1_000L))
        // Unlisted app (even though in Blocklist's group 2) is blocked and silenced
        assertTrue(state.shouldBlockPackage("com.example.video", protected, nowElapsedMs = 1_000L))
        assertTrue(state.shouldSuppressNotificationForPackage("com.example.video", protected, 1_000L))
        // Safety-protected packages are never blocked
        assertFalse(state.shouldBlockPackage("com.android.systemui", protected, nowElapsedMs = 1_000L))
        assertFalse(state.shouldBlockPackage("org.nsh07.pomodoro", protected, nowElapsedMs = 1_000L))
    }

    @Test
    fun allowlistMode_staysInactiveWhenNoGroupsSelected() {
        val cfg = FocusGuardConfig(
            enabled = true,
            mode = FocusGuardMode.ALLOWLIST,
            activeGroupIds = setOf(1L), // Must not bleed into Allowlist
            activeAllowlistGroupIds = emptySet()
        )
        val state = FocusGuardPolicyResolver.resolveEffectiveState(
            config = cfg,
            groups = listOf(socialGroup),
            timerRunning = true,
            timerMode = TimerMode.FOCUS
        )
        assertFalse(state.isFocusSessionEnforced)
    }

    @Test
    fun topicGroupOverrides_staySeparatedBetweenBlocklistAndAllowlist() {
        val cfg = FocusGuardConfig(
            enabled = true,
            mode = FocusGuardMode.BLOCKLIST,
            activeGroupIds = setOf(1L),
            activeAllowlistGroupIds = setOf(2L),
            topicGroupOverrides = mapOf(5L to setOf(1L)),
            topicAllowlistGroupOverrides = mapOf(5L to setOf(2L))
        )

        assertEquals(setOf(1L), cfg.effectiveGroupIdsFor(topicId = 5L, mode = FocusGuardMode.BLOCKLIST))
        assertEquals(setOf(2L), cfg.effectiveGroupIdsFor(topicId = 5L, mode = FocusGuardMode.ALLOWLIST))
        assertEquals(setOf(1L), cfg.effectiveGroupIdsFor(topicId = 99L, mode = FocusGuardMode.BLOCKLIST))
        assertEquals(setOf(2L), cfg.effectiveGroupIdsFor(topicId = 99L, mode = FocusGuardMode.ALLOWLIST))
    }

    @Test
    fun tempUnlock_exemptsPackageUntilExpiryAndRespectsToggle() {
        val cfg = FocusGuardConfig(
            enabled = true,
            allowTempUnlock = true,
            activeGroupIds = setOf(1L)
        )
        val unlocks = mapOf("com.example.social" to 300_000L)

        val active = FocusGuardPolicyResolver.resolveEffectiveState(
            config = cfg,
            groups = listOf(socialGroup),
            timerRunning = true,
            timerMode = TimerMode.FOCUS,
            tempUnlockedUntilElapsedMs = unlocks,
            nowElapsedMs = 100_000L
        )
        assertFalse(active.shouldBlockPackage("com.example.social", emptySet(), nowElapsedMs = 100_000L))
        assertFalse(active.shouldSuppressNotificationForPackage("com.example.social", emptySet(), 100_000L))
        // Other packages remain blocked
        assertTrue(active.shouldBlockPackage("com.example.chat", emptySet(), nowElapsedMs = 100_000L))
        // After expiry, re-blocks automatically
        assertTrue(active.shouldBlockPackage("com.example.social", emptySet(), nowElapsedMs = 300_000L))

        val disabledUnlock = FocusGuardPolicyResolver.resolveEffectiveState(
            config = cfg.copy(allowTempUnlock = false),
            groups = listOf(socialGroup),
            timerRunning = true,
            timerMode = TimerMode.FOCUS,
            tempUnlockedUntilElapsedMs = unlocks,
            nowElapsedMs = 100_000L
        )
        assertTrue(disabledUnlock.shouldBlockPackage("com.example.social", emptySet(), 100_000L))
    }

    @Test
    fun topicGroupOverrides_overrideGlobalSelectionAndAllowEmptyOverride() {
        val cfg = FocusGuardConfig(
            enabled = true,
            activeGroupIds = setOf(1L),
            topicGroupOverrides = mapOf(
                2L to setOf(2L),
                3L to emptySet()
            )
        )
        // Topic 1 has no override -> falls back to global (group 1)
        val topic1 = FocusGuardPolicyResolver.resolveEffectiveState(
            config = cfg,
            groups = listOf(socialGroup, entertainmentGroup),
            timerRunning = true,
            timerMode = TimerMode.FOCUS,
            topicId = 1L
        )
        assertEquals(setOf("com.example.social", "com.example.chat"), topic1.targetPackages)

        // Topic 2 uses its custom override (group 2)
        val topic2 = FocusGuardPolicyResolver.resolveEffectiveState(
            config = cfg,
            groups = listOf(socialGroup, entertainmentGroup),
            timerRunning = true,
            timerMode = TimerMode.FOCUS,
            topicId = 2L
        )
        assertEquals(setOf("com.example.video", "com.example.social"), topic2.targetPackages)

        // Topic 3 explicitly disables blocking via empty override
        val topic3 = FocusGuardPolicyResolver.resolveEffectiveState(
            config = cfg,
            groups = listOf(socialGroup, entertainmentGroup),
            timerRunning = true,
            timerMode = TimerMode.FOCUS,
            topicId = 3L
        )
        assertFalse(topic3.isFocusSessionEnforced)
    }

    @Test
    fun sessionStats_computesTotalsAndActivityFlag() {
        val empty = FocusGuardSessionStats()
        assertFalse(empty.hasActivity)
        assertEquals(0, empty.totalDismissedNotifications)

        val active = FocusGuardSessionStats(
            deflectedAppsCount = 2,
            dismissedNotificationsByPackage = mapOf("com.a" to 3, "com.b" to 4)
        )
        assertTrue(active.hasActivity)
        assertEquals(7, active.totalDismissedNotifications)
    }

    @Test
    fun tempUnlockDuration_clampsToOneThroughFiveMinutes() {
        assertEquals(1, FocusGuardConfig.clampTempUnlockMinutes(0))
        assertEquals(1, FocusGuardConfig.clampTempUnlockMinutes(-3))
        assertEquals(3, FocusGuardConfig.clampTempUnlockMinutes(3))
        assertEquals(5, FocusGuardConfig.clampTempUnlockMinutes(5))
        assertEquals(5, FocusGuardConfig.clampTempUnlockMinutes(30))

        val lowState = FocusGuardPolicyResolver.resolveEffectiveState(
            config = FocusGuardConfig(enabled = true, tempUnlockDurationMinutes = 0, activeGroupIds = setOf(1L)),
            groups = listOf(socialGroup),
            timerRunning = true,
            timerMode = TimerMode.FOCUS
        )
        assertEquals(1, lowState.tempUnlockDurationMinutes)
        assertEquals(60_000L, lowState.tempUnlockDurationMs)

        val highState = FocusGuardPolicyResolver.resolveEffectiveState(
            config = FocusGuardConfig(enabled = true, tempUnlockDurationMinutes = 99, activeGroupIds = setOf(1L)),
            groups = listOf(socialGroup),
            timerRunning = true,
            timerMode = TimerMode.FOCUS
        )
        assertEquals(5, highState.tempUnlockDurationMinutes)
        assertEquals(300_000L, highState.tempUnlockDurationMs)
    }

    @Test
    fun tempUnlockElapsedAndExpiry_computesAndFormatsAndSortsActivePasses() {
        val state = FocusGuardPolicyResolver.resolveEffectiveState(
            config = FocusGuardConfig(
                enabled = true,
                allowTempUnlock = true,
                tempUnlockDurationMinutes = 3,
                activeGroupIds = setOf(1L)
            ),
            groups = listOf(socialGroup),
            timerRunning = true,
            timerMode = TimerMode.FOCUS,
            tempUnlockedUntilElapsedMs = mapOf(
                "com.example.social" to 200_000L, // expires later (granted at 20_000)
                "com.example.chat" to 160_000L    // expires sooner (no explicit grant -> fallback 3m)
            ),
            tempUnlockGrantedAtElapsedMs = mapOf(
                "com.example.social" to 20_000L
            ),
            nowElapsedMs = 104_000L
        )

        // Elapsed for social: 104s - 20s = 84s = 1:24 out of 3:00
        val socialElapsed = state.tempUnlockElapsedMs("com.example.social", 104_000L)
        val socialTotal = state.tempUnlockTotalMs("com.example.social", 104_000L)
        assertEquals(84_000L, socialElapsed)
        assertEquals(180_000L, socialTotal)
        assertEquals("1:24 / 3:00", FocusGuardPolicyResolver.formatElapsedAndTotal(socialElapsed!!, socialTotal!!))
        assertEquals("0:05 / 1:00", FocusGuardPolicyResolver.formatElapsedAndTotal(5_000L, 60_000L))

        // Active packages sorted by earliest expiry
        assertEquals(listOf("com.example.chat", "com.example.social"), state.activeTempUnlockedPackages(104_000L))
        // After chat expires
        assertEquals(listOf("com.example.social"), state.activeTempUnlockedPackages(160_000L))
        assertEquals(null, state.tempUnlockElapsedMs("com.example.chat", 160_000L))
    }

    @Test
    fun revokingTempUnlock_reblocksOnlyRevokedPackage() {
        val state = FocusGuardPolicyResolver.resolveEffectiveState(
            config = FocusGuardConfig(
                enabled = true,
                allowTempUnlock = true,
                tempUnlockDurationMinutes = 3,
                activeGroupIds = setOf(1L)
            ),
            groups = listOf(socialGroup),
            timerRunning = true,
            timerMode = TimerMode.FOCUS,
            tempUnlockedUntilElapsedMs = mapOf(
                "com.example.social" to 200_000L,
                "com.example.chat" to 200_000L
            ),
            tempUnlockGrantedAtElapsedMs = mapOf(
                "com.example.social" to 20_000L,
                "com.example.chat" to 20_000L
            ),
            nowElapsedMs = 50_000L
        )

        val afterRevoke = state.copy(
            tempUnlockedUntilElapsedMs = state.tempUnlockedUntilElapsedMs - "com.example.social",
            tempUnlockGrantedAtElapsedMs = state.tempUnlockGrantedAtElapsedMs - "com.example.social"
        )
        assertTrue(afterRevoke.shouldBlockPackage("com.example.social", emptySet(), 50_000L))
        assertFalse(afterRevoke.shouldBlockPackage("com.example.chat", emptySet(), 50_000L))
        assertEquals(listOf("com.example.chat"), afterRevoke.activeTempUnlockedPackages(50_000L))
    }

    @Test
    fun isArmed_checksWhetherAnyNonProtectedInstalledAppWouldBeBlocked() {
        val installed = setOf("com.example.social", "com.example.chat", "com.android.settings")
        val protected = setOf("com.android.settings")

        // Blocklist with no groups selected -> NOT armed
        assertFalse(
            FocusGuardPolicyResolver.isArmed(
                config = FocusGuardConfig(enabled = true, mode = FocusGuardMode.BLOCKLIST),
                groups = listOf(socialGroup),
                topicId = 1L,
                installedPackages = installed,
                safetyExcludedPackages = protected
            )
        )

        // Blocklist with both toggles off -> NOT armed
        assertFalse(
            FocusGuardPolicyResolver.isArmed(
                config = FocusGuardConfig(
                    enabled = true,
                    mode = FocusGuardMode.BLOCKLIST,
                    blockApps = false,
                    suppressNotifications = false,
                    activeGroupIds = setOf(1L)
                ),
                groups = listOf(socialGroup),
                topicId = 1L,
                installedPackages = installed,
                safetyExcludedPackages = protected
            )
        )

        // Blocklist with only uninstalled app in group -> NOT armed
        val uninstalledGroup = FocusAppGroupWithPackages(
            group = FocusAppGroup(id = 9L, name = "Old"),
            packages = listOf(FocusAppGroupPackage(9L, "com.removed.app"))
        )
        assertFalse(
            FocusGuardPolicyResolver.isArmed(
                config = FocusGuardConfig(enabled = true, activeGroupIds = setOf(9L)),
                groups = listOf(uninstalledGroup),
                topicId = 1L,
                installedPackages = installed,
                safetyExcludedPackages = protected
            )
        )

        // Blocklist with an installed non-protected app -> ARMED
        assertTrue(
            FocusGuardPolicyResolver.isArmed(
                config = FocusGuardConfig(enabled = true, activeGroupIds = setOf(1L)),
                groups = listOf(socialGroup),
                topicId = 1L,
                installedPackages = installed,
                safetyExcludedPackages = protected
            )
        )

        // Allowlist where ALL non-protected installed apps are allowed -> NOT armed
        assertFalse(
            FocusGuardPolicyResolver.isArmed(
                config = FocusGuardConfig(
                    enabled = true,
                    mode = FocusGuardMode.ALLOWLIST,
                    activeAllowlistGroupIds = setOf(1L)
                ),
                groups = listOf(socialGroup),
                topicId = 1L,
                installedPackages = installed,
                safetyExcludedPackages = protected
            )
        )

        // Allowlist where at least one non-protected installed app is NOT allowed -> ARMED
        assertTrue(
            FocusGuardPolicyResolver.isArmed(
                config = FocusGuardConfig(
                    enabled = true,
                    mode = FocusGuardMode.ALLOWLIST,
                    activeAllowlistGroupIds = setOf(1L)
                ),
                groups = listOf(socialGroup),
                topicId = 1L,
                installedPackages = installed + "com.example.video",
                safetyExcludedPackages = protected
            )
        )
    }
}
