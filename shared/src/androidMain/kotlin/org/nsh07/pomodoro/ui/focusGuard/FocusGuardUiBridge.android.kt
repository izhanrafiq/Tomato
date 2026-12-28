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

package org.nsh07.pomodoro.ui.focusGuard

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.shapes
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.nsh07.pomodoro.focusGuard.FocusGuardMode
import org.nsh07.pomodoro.focusGuard.FocusGuardPolicyResolver
import org.nsh07.pomodoro.focusGuard.FocusGuardViewModel
import org.nsh07.pomodoro.ui.performToggle
import org.nsh07.pomodoro.ui.theme.CustomColors.listItemColors
import org.nsh07.pomodoro.ui.theme.CustomColors.switchColors
import org.nsh07.pomodoro.ui.theme.TomatoShapeDefaults.segmentedListItemShapes
import tomato.shared.generated.resources.Res
import tomato.shared.generated.resources.arrow_forward_big
import tomato.shared.generated.resources.check
import tomato.shared.generated.resources.clear
import tomato.shared.generated.resources.focus_guard
import tomato.shared.generated.resources.focus_guard_active_passes_title
import tomato.shared.generated.resources.focus_guard_badge_active
import tomato.shared.generated.resources.focus_guard_badge_active_deflected
import tomato.shared.generated.resources.focus_guard_badge_armed
import tomato.shared.generated.resources.focus_guard_badge_permission_needed
import tomato.shared.generated.resources.focus_guard_block_apps
import tomato.shared.generated.resources.focus_guard_block_apps_desc
import tomato.shared.generated.resources.focus_guard_clear_all_passes
import tomato.shared.generated.resources.focus_guard_close
import tomato.shared.generated.resources.focus_guard_configure
import tomato.shared.generated.resources.focus_guard_desc
import tomato.shared.generated.resources.focus_guard_mode_allowlist
import tomato.shared.generated.resources.focus_guard_mode_blocklist
import tomato.shared.generated.resources.focus_guard_reblock
import tomato.shared.generated.resources.focus_guard_session_summary_active
import tomato.shared.generated.resources.focus_guard_session_summary_active_one
import tomato.shared.generated.resources.focus_guard_session_summary_inactive
import tomato.shared.generated.resources.focus_guard_show_more_passes
import tomato.shared.generated.resources.focus_guard_suppress_notifications
import tomato.shared.generated.resources.focus_guard_suppress_notifications_desc
import tomato.shared.generated.resources.focus_guard_temp_unlock_status
import tomato.shared.generated.resources.shield

actual val isFocusGuardSupported: Boolean = true

@Composable
actual fun FocusGuardSettingsEntry(
    selected: Boolean,
    showTrailingArrow: Boolean,
    onClick: () -> Unit,
    modifier: Modifier
) {
    SegmentedListItem(
        leadingContent = {
            Icon(painterResource(Res.drawable.shield), null)
        },
        supportingContent = {
            Text(
                stringResource(Res.string.focus_guard_desc),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = if (showTrailingArrow) {
            { Icon(painterResource(Res.drawable.arrow_forward_big), null) }
        } else null,
        selected = selected,
        shapes = segmentedListItemShapes(0, 1),
        colors = listItemColors,
        onClick = onClick,
        modifier = modifier
    ) { Text(stringResource(Res.string.focus_guard)) }
}

private sealed interface FocusGuardRoute {
    data object Settings : FocusGuardRoute
    data object Groups : FocusGuardRoute
    data class AppPicker(val groupId: Long) : FocusGuardRoute
}

@Composable
actual fun FocusGuardScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    modifier: Modifier
) {
    val viewModel: FocusGuardViewModel = koinViewModel()
    var route by remember { mutableStateOf<FocusGuardRoute>(FocusGuardRoute.Settings) }

    BackHandler(enabled = route !is FocusGuardRoute.Settings) {
        route = when (route) {
            is FocusGuardRoute.AppPicker -> FocusGuardRoute.Groups
            is FocusGuardRoute.Groups -> FocusGuardRoute.Settings
            is FocusGuardRoute.Settings -> FocusGuardRoute.Settings
        }
    }

    AnimatedContent(targetState = route) { current ->
        when (current) {
            FocusGuardRoute.Settings -> FocusGuardSettingsScreen(
                viewModel = viewModel,
                contentPadding = contentPadding,
                onManageGroups = { route = FocusGuardRoute.Groups },
                onBack = onBack,
                modifier = modifier
            )

            FocusGuardRoute.Groups -> FocusGuardGroupsScreen(
                viewModel = viewModel,
                contentPadding = contentPadding,
                onSelectGroup = { groupId -> route = FocusGuardRoute.AppPicker(groupId) },
                onBack = { route = FocusGuardRoute.Settings },
                modifier = modifier
            )

            is FocusGuardRoute.AppPicker -> FocusGuardAppPickerScreen(
                groupId = current.groupId,
                viewModel = viewModel,
                contentPadding = contentPadding,
                onBack = { route = FocusGuardRoute.Groups },
                modifier = modifier
            )
        }
    }
}

@Composable
actual fun FocusGuardSessionSection(
    onOpenFocusGuardSettings: () -> Unit,
    modifier: Modifier
) {
    val viewModel: FocusGuardViewModel = koinViewModel()
    val haptic = LocalHapticFeedback.current
    val config by viewModel.config.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val currentTopicId by viewModel.currentTopicId.collectAsStateWithLifecycle()

    val validActiveCount = remember(config, groups, currentTopicId) {
        val existingIds = groups.mapTo(mutableSetOf()) { it.group.id }
        config.effectiveGroupIdsFor(currentTopicId).count { it in existingIds }
    }

    val modeLabel = if (config.mode == FocusGuardMode.ALLOWLIST) {
        stringResource(Res.string.focus_guard_mode_allowlist)
    } else {
        stringResource(Res.string.focus_guard_mode_blocklist)
    }

    val summary = when {
        !config.enabled || validActiveCount == 0 ->
            stringResource(Res.string.focus_guard_session_summary_inactive)

        validActiveCount == 1 ->
            "${stringResource(Res.string.focus_guard_session_summary_active_one)} · $modeLabel"

        else ->
            "${stringResource(Res.string.focus_guard_session_summary_active, validActiveCount)} · $modeLabel"
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = modifier) {
        SegmentedListItem(
            onClick = onOpenFocusGuardSettings,
            leadingContent = { Icon(painterResource(Res.drawable.shield), null) },
            supportingContent = { Text(summary) },
            trailingContent = {
                Text(stringResource(Res.string.focus_guard_configure))
            },
            shapes = segmentedListItemShapes(0, if (config.enabled) 3 else 1),
            colors = listItemColors
        ) { Text(stringResource(Res.string.focus_guard)) }

        if (config.enabled) {
            SegmentedListItem(
                onClick = {
                    haptic.performToggle(!config.blockApps)
                    viewModel.setBlockApps(!config.blockApps)
                },
                supportingContent = {
                    Text(stringResource(Res.string.focus_guard_block_apps_desc))
                },
                trailingContent = {
                    Switch(
                        checked = config.blockApps,
                        onCheckedChange = {
                            haptic.performToggle(it)
                            viewModel.setBlockApps(it)
                        },
                        thumbContent = {
                            Icon(
                                painterResource(if (config.blockApps) Res.drawable.check else Res.drawable.clear),
                                null,
                                modifier = Modifier.size(SwitchDefaults.IconSize)
                            )
                        },
                        colors = switchColors
                    )
                },
                shapes = segmentedListItemShapes(1, 3),
                colors = listItemColors
            ) { Text(stringResource(Res.string.focus_guard_block_apps)) }

            SegmentedListItem(
                onClick = {
                    haptic.performToggle(!config.suppressNotifications)
                    viewModel.setSuppressNotifications(!config.suppressNotifications)
                },
                supportingContent = {
                    Text(stringResource(Res.string.focus_guard_suppress_notifications_desc))
                },
                trailingContent = {
                    Switch(
                        checked = config.suppressNotifications,
                        onCheckedChange = {
                            haptic.performToggle(it)
                            viewModel.setSuppressNotifications(it)
                        },
                        thumbContent = {
                            Icon(
                                painterResource(if (config.suppressNotifications) Res.drawable.check else Res.drawable.clear),
                                null,
                                modifier = Modifier.size(SwitchDefaults.IconSize)
                            )
                        },
                        colors = switchColors
                    )
                },
                shapes = segmentedListItemShapes(2, 3),
                colors = listItemColors
            ) { Text(stringResource(Res.string.focus_guard_suppress_notifications)) }
        }
    }
}

@Composable
actual fun FocusGuardTimerBadge(
    onOpenFocusGuardSettings: () -> Unit,
    modifier: Modifier
) {
    val viewModel: FocusGuardViewModel = koinViewModel()
    val lifecycleOwner = LocalLifecycleOwner.current
    val config by viewModel.config.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val currentTopicId by viewModel.currentTopicId.collectAsStateWithLifecycle()
    val installedPackageSet by viewModel.installedPackageSet.collectAsStateWithLifecycle()
    val effectiveState by viewModel.effectiveState.collectAsStateWithLifecycle()
    val sessionStats by viewModel.sessionStats.collectAsStateWithLifecycle()
    val permissionStatus by viewModel.permissionStatus.collectAsStateWithLifecycle()
    val installedAppLabels by viewModel.installedAppLabels.collectAsStateWithLifecycle()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (!config.enabled) return

    val protectedPackages = remember(config.enabled, installedPackageSet) {
        viewModel.getProtectedPackages()
    }
    val isArmed = remember(config, groups, currentTopicId, installedPackageSet, protectedPackages) {
        FocusGuardPolicyResolver.isArmed(
            config = config,
            groups = groups,
            topicId = currentTopicId,
            installedPackages = installedPackageSet,
            safetyExcludedPackages = protectedPackages
        )
    }

    // Do not show "Armed" if nothing would actually be blocked/silenced in the current mode
    if (!effectiveState.isFocusSessionEnforced && !isArmed) return

    var nowElapsedMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val hasConfiguredUnlocks = effectiveState.isFocusSessionEnforced &&
        effectiveState.tempUnlockedUntilElapsedMs.isNotEmpty()

    LaunchedEffect(hasConfiguredUnlocks) {
        if (!hasConfiguredUnlocks) return@LaunchedEffect
        while (true) {
            nowElapsedMs = SystemClock.elapsedRealtime()
            delay(1_000L)
        }
    }

    val activeUnlocks = if (effectiveState.isFocusSessionEnforced) {
        effectiveState.activeTempUnlockedPackages(nowElapsedMs)
    } else {
        emptyList()
    }

    var showAllPassesDialog by remember { mutableStateOf(false) }
    LaunchedEffect(activeUnlocks.isEmpty()) {
        if (activeUnlocks.isEmpty()) showAllPassesDialog = false
    }

    if (showAllPassesDialog && activeUnlocks.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showAllPassesDialog = false },
            title = { Text(stringResource(Res.string.focus_guard_active_passes_title)) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    activeUnlocks.forEach { pkg ->
                        val appLabel = installedAppLabels[pkg] ?: pkg
                        val elapsedMs = effectiveState.tempUnlockElapsedMs(pkg, nowElapsedMs) ?: 0L
                        val totalMs = effectiveState.tempUnlockTotalMs(pkg, nowElapsedMs)
                            ?: effectiveState.tempUnlockDurationMs
                        val timeText = FocusGuardPolicyResolver.formatElapsedAndTotal(elapsedMs, totalMs)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(
                                    Res.string.focus_guard_temp_unlock_status,
                                    appLabel,
                                    timeText
                                ),
                                style = typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            TextButton(onClick = { viewModel.revokeTempUnlock(pkg) }) {
                                Text(stringResource(Res.string.focus_guard_reblock))
                            }
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showAllPassesDialog = false }) {
                    Text(stringResource(Res.string.focus_guard_close))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllTempUnlocks()
                        showAllPassesDialog = false
                    }
                ) {
                    Text(stringResource(Res.string.focus_guard_clear_all_passes))
                }
            }
        )
    }

    val missingPermission =
        (config.blockApps && (!permissionStatus.usageAccessEnabled || !permissionStatus.overlayEnabled)) ||
            (config.suppressNotifications && !permissionStatus.notificationListenerEnabled)

    val label = when {
        missingPermission ->
            stringResource(Res.string.focus_guard_badge_permission_needed)

        effectiveState.isFocusSessionEnforced && sessionStats.deflectedAppsCount > 0 ->
            stringResource(
                Res.string.focus_guard_badge_active_deflected,
                sessionStats.deflectedAppsCount
            )

        effectiveState.isFocusSessionEnforced ->
            stringResource(Res.string.focus_guard_badge_active)

        else ->
            stringResource(Res.string.focus_guard_badge_armed)
    }

    val containerColor = when {
        missingPermission -> colorScheme.errorContainer
        effectiveState.isFocusSessionEnforced -> colorScheme.primaryContainer
        else -> colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        missingPermission -> colorScheme.onErrorContainer
        effectiveState.isFocusSessionEnforced -> colorScheme.onPrimaryContainer
        else -> colorScheme.onSurfaceVariant
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
    ) {
        AssistChip(
            onClick = onOpenFocusGuardSettings,
            leadingIcon = {
                Icon(
                    painterResource(Res.drawable.shield),
                    contentDescription = null,
                    modifier = Modifier.size(AssistChipDefaults.IconSize)
                )
            },
            label = {
                Text(
                    text = label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            colors = AssistChipDefaults.assistChipColors(
                containerColor = containerColor,
                labelColor = contentColor,
                leadingIconContentColor = contentColor
            ),
            border = null
        )

        if (activeUnlocks.isNotEmpty()) {
            val firstPkg = activeUnlocks.first()
            val extraCount = activeUnlocks.size - 1
            val appLabel = installedAppLabels[firstPkg] ?: firstPkg
            val elapsedMs = effectiveState.tempUnlockElapsedMs(firstPkg, nowElapsedMs) ?: 0L
            val totalMs = effectiveState.tempUnlockTotalMs(firstPkg, nowElapsedMs)
                ?: effectiveState.tempUnlockDurationMs
            val timeText = FocusGuardPolicyResolver.formatElapsedAndTotal(elapsedMs, totalMs)

            Surface(
                shape = shapes.large,
                color = colorScheme.secondaryContainer,
                contentColor = colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
                ) {
                    Text(
                        text = stringResource(
                            Res.string.focus_guard_temp_unlock_status,
                            appLabel,
                            timeText
                        ),
                        style = typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    TextButton(onClick = { viewModel.revokeTempUnlock(firstPkg) }) {
                        Text(stringResource(Res.string.focus_guard_reblock))
                    }
                    if (extraCount > 0) {
                        TextButton(onClick = { showAllPassesDialog = true }) {
                            Text(stringResource(Res.string.focus_guard_show_more_passes, extraCount))
                        }
                    }
                }
            }
        }
    }
}
