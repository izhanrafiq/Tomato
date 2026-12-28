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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.shapes
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_EXPANDED_LOWER_BOUND
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.nsh07.pomodoro.data.Topic
import org.nsh07.pomodoro.focusGuard.FocusGuardConfig
import org.nsh07.pomodoro.focusGuard.FocusGuardMode
import org.nsh07.pomodoro.focusGuard.FocusGuardPermissions
import org.nsh07.pomodoro.focusGuard.FocusGuardViewModel
import org.nsh07.pomodoro.ui.mergePaddingValues
import org.nsh07.pomodoro.ui.performToggle
import org.nsh07.pomodoro.ui.theme.CustomColors.detailPaneTopBarColors
import org.nsh07.pomodoro.ui.theme.CustomColors.listItemColors
import org.nsh07.pomodoro.ui.theme.CustomColors.switchColors
import org.nsh07.pomodoro.ui.theme.CustomColors.topBarColors
import org.nsh07.pomodoro.ui.theme.LocalAppFonts
import org.nsh07.pomodoro.ui.theme.TomatoShapeDefaults.PANE_MAX_WIDTH
import org.nsh07.pomodoro.ui.theme.TomatoShapeDefaults.segmentedListItemShapes
import org.nsh07.pomodoro.ui.topBarWindowInsets
import tomato.shared.generated.resources.Res
import tomato.shared.generated.resources.arrow_back
import tomato.shared.generated.resources.arrow_forward_big
import tomato.shared.generated.resources.back
import tomato.shared.generated.resources.bolt
import tomato.shared.generated.resources.cancel
import tomato.shared.generated.resources.check
import tomato.shared.generated.resources.clear
import tomato.shared.generated.resources.focus_guard
import tomato.shared.generated.resources.focus_guard_active_groups_allowlist
import tomato.shared.generated.resources.focus_guard_active_groups_blocklist
import tomato.shared.generated.resources.focus_guard_active_groups_desc
import tomato.shared.generated.resources.focus_guard_allow_temp_unlock
import tomato.shared.generated.resources.focus_guard_allow_temp_unlock_desc
import tomato.shared.generated.resources.focus_guard_app_groups
import tomato.shared.generated.resources.focus_guard_app_groups_desc
import tomato.shared.generated.resources.focus_guard_battery_desc
import tomato.shared.generated.resources.focus_guard_battery_title
import tomato.shared.generated.resources.focus_guard_best_effort_note
import tomato.shared.generated.resources.focus_guard_block_apps
import tomato.shared.generated.resources.focus_guard_block_apps_desc
import tomato.shared.generated.resources.focus_guard_clear_stats
import tomato.shared.generated.resources.focus_guard_deflected_count
import tomato.shared.generated.resources.focus_guard_deflected_count_one
import tomato.shared.generated.resources.focus_guard_dismiss_existing
import tomato.shared.generated.resources.focus_guard_dismiss_existing_desc
import tomato.shared.generated.resources.focus_guard_dismissed_digest_summary
import tomato.shared.generated.resources.focus_guard_dismissed_digest_title
import tomato.shared.generated.resources.focus_guard_dnd_note
import tomato.shared.generated.resources.focus_guard_enable
import tomato.shared.generated.resources.focus_guard_enable_desc
import tomato.shared.generated.resources.focus_guard_group_app_count
import tomato.shared.generated.resources.focus_guard_group_app_count_one
import tomato.shared.generated.resources.focus_guard_manage_groups
import tomato.shared.generated.resources.focus_guard_mode
import tomato.shared.generated.resources.focus_guard_mode_allowlist
import tomato.shared.generated.resources.focus_guard_mode_allowlist_desc
import tomato.shared.generated.resources.focus_guard_mode_blocklist
import tomato.shared.generated.resources.focus_guard_mode_blocklist_desc
import tomato.shared.generated.resources.focus_guard_no_groups
import tomato.shared.generated.resources.focus_guard_notification_listener_desc
import tomato.shared.generated.resources.focus_guard_notification_listener_title
import tomato.shared.generated.resources.focus_guard_overlay_desc
import tomato.shared.generated.resources.focus_guard_overlay_title
import tomato.shared.generated.resources.focus_guard_permission_battery_rationale
import tomato.shared.generated.resources.focus_guard_permission_dialog_open
import tomato.shared.generated.resources.focus_guard_permission_enabled
import tomato.shared.generated.resources.focus_guard_permission_needed
import tomato.shared.generated.resources.focus_guard_permission_notification_rationale
import tomato.shared.generated.resources.focus_guard_permission_overlay_rationale
import tomato.shared.generated.resources.focus_guard_permission_usage_access_rationale
import tomato.shared.generated.resources.focus_guard_permissions
import tomato.shared.generated.resources.focus_guard_post_delivery_note
import tomato.shared.generated.resources.focus_guard_privacy_note
import tomato.shared.generated.resources.focus_guard_restricted_notice
import tomato.shared.generated.resources.focus_guard_save
import tomato.shared.generated.resources.focus_guard_session_activity
import tomato.shared.generated.resources.focus_guard_suppress_notifications
import tomato.shared.generated.resources.focus_guard_suppress_notifications_desc
import tomato.shared.generated.resources.focus_guard_temp_unlock_duration
import tomato.shared.generated.resources.focus_guard_temp_unlock_duration_desc
import tomato.shared.generated.resources.focus_guard_temp_unlock_minute_chip
import tomato.shared.generated.resources.focus_guard_topic_custom_groups
import tomato.shared.generated.resources.focus_guard_topic_custom_groups_one
import tomato.shared.generated.resources.focus_guard_topic_presets
import tomato.shared.generated.resources.focus_guard_topic_presets_desc
import tomato.shared.generated.resources.focus_guard_topic_use_global
import tomato.shared.generated.resources.focus_guard_topic_using_global
import tomato.shared.generated.resources.focus_guard_usage_access_desc
import tomato.shared.generated.resources.focus_guard_usage_access_title
import tomato.shared.generated.resources.folder
import tomato.shared.generated.resources.info
import tomato.shared.generated.resources.settings
import tomato.shared.generated.resources.shield

private enum class PermissionRationaleDialog {
    USAGE_ACCESS, OVERLAY, NOTIFICATION_LISTENER, BATTERY
}

@Composable
fun FocusGuardSettingsScreen(
    viewModel: FocusGuardViewModel,
    contentPadding: PaddingValues,
    onManageGroups: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val config by viewModel.config.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val topics by viewModel.topics.collectAsStateWithLifecycle()
    val installedAppLabels by viewModel.installedAppLabels.collectAsStateWithLifecycle()
    val sessionStats by viewModel.sessionStats.collectAsStateWithLifecycle()
    val permissionStatus by viewModel.permissionStatus.collectAsStateWithLifecycle()

    var activeRationale by remember { mutableStateOf<PermissionRationaleDialog?>(null) }
    var editingTopicPreset by remember { mutableStateOf<Topic?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val widthExpanded = currentWindowAdaptiveInfoV2()
        .windowSizeClass
        .isWidthAtLeastBreakpoint(WIDTH_DP_EXPANDED_LOWER_BOUND)
    val barColors = if (widthExpanded) detailPaneTopBarColors else topBarColors

    activeRationale?.let { dialogType ->
        val title = when (dialogType) {
            PermissionRationaleDialog.USAGE_ACCESS ->
                stringResource(Res.string.focus_guard_usage_access_title)

            PermissionRationaleDialog.OVERLAY ->
                stringResource(Res.string.focus_guard_overlay_title)

            PermissionRationaleDialog.NOTIFICATION_LISTENER ->
                stringResource(Res.string.focus_guard_notification_listener_title)

            PermissionRationaleDialog.BATTERY ->
                stringResource(Res.string.focus_guard_battery_title)
        }
        val body = when (dialogType) {
            PermissionRationaleDialog.USAGE_ACCESS ->
                stringResource(Res.string.focus_guard_permission_usage_access_rationale)

            PermissionRationaleDialog.OVERLAY ->
                stringResource(Res.string.focus_guard_permission_overlay_rationale)

            PermissionRationaleDialog.NOTIFICATION_LISTENER ->
                stringResource(Res.string.focus_guard_permission_notification_rationale)

            PermissionRationaleDialog.BATTERY ->
                stringResource(Res.string.focus_guard_permission_battery_rationale)
        }
        AlertDialog(
            onDismissRequest = { activeRationale = null },
            title = { Text(title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(body, style = typography.bodyMedium)
                    if (dialogType == PermissionRationaleDialog.NOTIFICATION_LISTENER) {
                        Text(
                            stringResource(Res.string.focus_guard_restricted_notice),
                            style = typography.bodySmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { activeRationale = null }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        activeRationale = null
                        when (dialogType) {
                            PermissionRationaleDialog.USAGE_ACCESS ->
                                FocusGuardPermissions.openUsageAccessSettings(context)

                            PermissionRationaleDialog.OVERLAY ->
                                FocusGuardPermissions.openOverlaySettings(context)

                            PermissionRationaleDialog.NOTIFICATION_LISTENER ->
                                FocusGuardPermissions.openNotificationListenerSettings(context)

                            PermissionRationaleDialog.BATTERY ->
                                FocusGuardPermissions.openBatteryOptimizationSettings(context)
                        }
                    }
                ) {
                    Text(stringResource(Res.string.focus_guard_permission_dialog_open))
                }
            }
        )
    }

    editingTopicPreset?.let { topic ->
        val mode = config.mode
        val modeOverrides = config.topicOverridesFor(mode)
        val modeGlobal = config.activeGroupIdsFor(mode)
        val existingIds = remember(groups) { groups.mapTo(mutableSetOf()) { it.group.id } }
        val initialOverride = modeOverrides[topic.id]?.filterTo(mutableSetOf()) {
            it in existingIds
        }
        var selected by remember(topic.id, mode, initialOverride) {
            mutableStateOf<Set<Long>>(
                initialOverride ?: modeGlobal.filterTo(mutableSetOf()) {
                    it in existingIds
                }
            )
        }

        AlertDialog(
            onDismissRequest = { editingTopicPreset = null },
            title = {
                Text(
                    "${topic.name} · ${
                        if (mode == FocusGuardMode.ALLOWLIST) {
                            stringResource(Res.string.focus_guard_mode_allowlist)
                        } else {
                            stringResource(Res.string.focus_guard_mode_blocklist)
                        }
                    }"
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    if (groups.isEmpty()) {
                        Text(
                            stringResource(Res.string.focus_guard_no_groups),
                            style = typography.bodyMedium,
                            color = colorScheme.onSurfaceVariant
                        )
                    } else {
                        groups.forEach { groupWithPkgs ->
                            val isChecked = groupWithPkgs.group.id in selected
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        selected = if (checked) selected + groupWithPkgs.group.id
                                        else selected - groupWithPkgs.group.id
                                    }
                                )
                                Text(groupWithPkgs.group.name, style = typography.bodyLarge)
                            }
                        }
                    }
                    if (topic.id in modeOverrides) {
                        TextButton(
                            onClick = {
                                viewModel.setTopicGroupOverride(topic.id, null, mode)
                                editingTopicPreset = null
                            }
                        ) {
                            Text(stringResource(Res.string.focus_guard_topic_use_global))
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { editingTopicPreset = null }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.setTopicGroupOverride(topic.id, selected, mode)
                        editingTopicPreset = null
                    }
                ) {
                    Text(stringResource(Res.string.focus_guard_save))
                }
            }
        )
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(barColors.containerColor)
    ) {
        Scaffold(
            topBar = {
                LargeFlexibleTopAppBar(
                    windowInsets = topBarWindowInsets(),
                    title = {
                        Text(
                            stringResource(Res.string.focus_guard),
                            fontFamily = LocalAppFonts.current.topBarTitle
                        )
                    },
                    subtitle = { Text(stringResource(Res.string.settings)) },
                    navigationIcon = {
                        if (!widthExpanded) {
                            FilledTonalIconButton(
                                onClick = onBack,
                                shapes = IconButtonDefaults.shapes(),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = listItemColors.containerColor
                                )
                            ) {
                                Icon(
                                    painterResource(Res.drawable.arrow_back),
                                    stringResource(Res.string.back)
                                )
                            }
                        }
                    },
                    colors = barColors,
                    scrollBehavior = scrollBehavior
                )
            },
            containerColor = barColors.containerColor,
            modifier = modifier
                .widthIn(max = PANE_MAX_WIDTH)
                .nestedScroll(scrollBehavior.nestedScrollConnection)
        ) { innerPadding ->
            val insets = mergePaddingValues(innerPadding, contentPadding)
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = insets,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
            ) {
                item { Spacer(Modifier.height(8.dp)) }

                // Master & enforcement toggles
                item {
                    FocusGuardToggleItem(
                        checked = config.enabled,
                        enabled = true,
                        icon = { Icon(painterResource(Res.drawable.shield), null) },
                        title = stringResource(Res.string.focus_guard_enable),
                        description = stringResource(Res.string.focus_guard_enable_desc),
                        index = 0,
                        count = 5,
                        onCheckedChange = {
                            haptic.performToggle(it)
                            viewModel.setEnabled(it)
                        }
                    )
                }
                item {
                    FocusGuardToggleItem(
                        checked = config.blockApps,
                        enabled = config.enabled,
                        icon = null,
                        title = stringResource(Res.string.focus_guard_block_apps),
                        description = stringResource(Res.string.focus_guard_block_apps_desc),
                        index = 1,
                        count = 5,
                        onCheckedChange = {
                            haptic.performToggle(it)
                            viewModel.setBlockApps(it)
                        }
                    )
                }
                item {
                    FocusGuardToggleItem(
                        checked = config.allowTempUnlock,
                        enabled = config.enabled && config.blockApps,
                        icon = null,
                        title = stringResource(Res.string.focus_guard_allow_temp_unlock),
                        description = stringResource(Res.string.focus_guard_allow_temp_unlock_desc),
                        index = 2,
                        count = 5,
                        onCheckedChange = {
                            haptic.performToggle(it)
                            viewModel.setAllowTempUnlock(it)
                        }
                    )
                }
                if (config.enabled && config.blockApps && config.allowTempUnlock) {
                    item {
                        Surface(
                            shape = shapes.large,
                            color = listItemColors.containerColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Text(
                                    stringResource(Res.string.focus_guard_temp_unlock_duration),
                                    style = typography.titleSmall
                                )
                                Text(
                                    stringResource(
                                        Res.string.focus_guard_temp_unlock_duration_desc,
                                        config.clampedTempUnlockMinutes
                                    ),
                                    style = typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant
                                )
                                val durationColors = ToggleButtonDefaults.colors(
                                    containerColor = colorScheme.surfaceContainerHigh,
                                    checkedContainerColor = colorScheme.secondaryContainer,
                                    checkedContentColor = colorScheme.onSecondaryContainer
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    (FocusGuardConfig.MIN_TEMP_UNLOCK_MINUTES..FocusGuardConfig.MAX_TEMP_UNLOCK_MINUTES)
                                        .forEach { minutes ->
                                            ToggleButton(
                                                checked = config.clampedTempUnlockMinutes == minutes,
                                                onCheckedChange = {
                                                    haptic.performToggle(true)
                                                    viewModel.setTempUnlockDurationMinutes(minutes)
                                                },
                                                shapes = when (minutes) {
                                                    FocusGuardConfig.MIN_TEMP_UNLOCK_MINUTES ->
                                                        ButtonGroupDefaults.connectedLeadingButtonShapes()

                                                    FocusGuardConfig.MAX_TEMP_UNLOCK_MINUTES ->
                                                        ButtonGroupDefaults.connectedTrailingButtonShapes()

                                                    else ->
                                                        ButtonGroupDefaults.connectedMiddleButtonShapes()
                                                },
                                                colors = durationColors,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text(
                                                    stringResource(
                                                        Res.string.focus_guard_temp_unlock_minute_chip,
                                                        minutes
                                                    )
                                                )
                                            }
                                        }
                                }
                            }
                        }
                    }
                }
                item {
                    FocusGuardToggleItem(
                        checked = config.suppressNotifications,
                        enabled = config.enabled,
                        icon = null,
                        title = stringResource(Res.string.focus_guard_suppress_notifications),
                        description = stringResource(Res.string.focus_guard_suppress_notifications_desc),
                        index = 3,
                        count = 5,
                        onCheckedChange = {
                            haptic.performToggle(it)
                            viewModel.setSuppressNotifications(it)
                        }
                    )
                }
                item {
                    FocusGuardToggleItem(
                        checked = config.dismissExistingNotifications,
                        enabled = config.enabled && config.suppressNotifications,
                        icon = null,
                        title = stringResource(Res.string.focus_guard_dismiss_existing),
                        description = stringResource(Res.string.focus_guard_dismiss_existing_desc),
                        index = 4,
                        count = 5,
                        onCheckedChange = {
                            haptic.performToggle(it)
                            viewModel.setDismissExistingNotifications(it)
                        }
                    )
                }

                // Enforcement mode (Blocklist vs Allowlist)
                item { Spacer(Modifier.height(14.dp)) }
                item {
                    Text(
                        stringResource(Res.string.focus_guard_mode),
                        style = typography.titleSmallEmphasized,
                        color = colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                }
                item {
                    val toggleColors = ToggleButtonDefaults.colors(
                        containerColor = listItemColors.containerColor,
                        checkedContainerColor = colorScheme.secondaryContainer,
                        checkedContentColor = colorScheme.onSecondaryContainer
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ToggleButton(
                                checked = config.mode == FocusGuardMode.BLOCKLIST,
                                onCheckedChange = {
                                    haptic.performToggle(true)
                                    viewModel.setMode(FocusGuardMode.BLOCKLIST)
                                },
                                enabled = config.enabled,
                                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                                colors = toggleColors,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(Res.string.focus_guard_mode_blocklist))
                            }
                            ToggleButton(
                                checked = config.mode == FocusGuardMode.ALLOWLIST,
                                onCheckedChange = {
                                    haptic.performToggle(true)
                                    viewModel.setMode(FocusGuardMode.ALLOWLIST)
                                },
                                enabled = config.enabled,
                                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                                colors = toggleColors,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(Res.string.focus_guard_mode_allowlist))
                            }
                        }
                        Text(
                            text = if (config.mode == FocusGuardMode.ALLOWLIST) {
                                stringResource(Res.string.focus_guard_mode_allowlist_desc)
                            } else {
                                stringResource(Res.string.focus_guard_mode_blocklist_desc)
                            },
                            style = typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }

                // Session activity & dismissed notification digest (counts only, no text)
                if (sessionStats.hasActivity) {
                    item { Spacer(Modifier.height(14.dp)) }
                    item {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp)
                        ) {
                            Text(
                                stringResource(Res.string.focus_guard_session_activity),
                                style = typography.titleSmallEmphasized,
                                color = colorScheme.primary
                            )
                            TextButton(onClick = viewModel::clearSessionStats) {
                                Text(stringResource(Res.string.focus_guard_clear_stats))
                            }
                        }
                    }
                    item {
                        Surface(
                            shape = shapes.large,
                            color = listItemColors.containerColor,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(16.dp)
                            ) {
                                if (sessionStats.deflectedAppsCount > 0) {
                                    Text(
                                        text = if (sessionStats.deflectedAppsCount == 1) {
                                            stringResource(Res.string.focus_guard_deflected_count_one)
                                        } else {
                                            stringResource(
                                                Res.string.focus_guard_deflected_count,
                                                sessionStats.deflectedAppsCount
                                            )
                                        },
                                        style = typography.titleMedium
                                    )
                                }
                                if (sessionStats.dismissedNotificationsByPackage.isNotEmpty()) {
                                    Text(
                                        stringResource(Res.string.focus_guard_dismissed_digest_title),
                                        style = typography.titleSmall
                                    )
                                    Text(
                                        stringResource(
                                            Res.string.focus_guard_dismissed_digest_summary,
                                            sessionStats.totalDismissedNotifications,
                                            sessionStats.dismissedNotificationsByPackage.size
                                        ),
                                        style = typography.bodySmall,
                                        color = colorScheme.onSurfaceVariant
                                    )
                                    val sorted = remember(sessionStats.dismissedNotificationsByPackage) {
                                        sessionStats.dismissedNotificationsByPackage.entries
                                            .sortedByDescending { it.value }
                                    }
                                    sorted.forEach { (pkg, count) ->
                                        val label = installedAppLabels[pkg] ?: pkg
                                        Row(
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(label, style = typography.bodyMedium)
                                            Text(
                                                count.toString(),
                                                style = typography.labelLarge,
                                                color = colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // App Groups link
                item { Spacer(Modifier.height(14.dp)) }
                item {
                    SegmentedListItem(
                        leadingContent = { Icon(painterResource(Res.drawable.folder), null) },
                        supportingContent = {
                            Text(stringResource(Res.string.focus_guard_app_groups_desc))
                        },
                        trailingContent = {
                            Icon(painterResource(Res.drawable.arrow_forward_big), null)
                        },
                        shapes = segmentedListItemShapes(0, 1),
                        colors = listItemColors,
                        onClick = onManageGroups
                    ) { Text(stringResource(Res.string.focus_guard_manage_groups)) }
                }

                // Active App Groups selector (scoped to current mode: Blocklist vs Allowlist)
                item { Spacer(Modifier.height(14.dp)) }
                item {
                    Text(
                        if (config.mode == FocusGuardMode.ALLOWLIST) {
                            stringResource(Res.string.focus_guard_active_groups_allowlist)
                        } else {
                            stringResource(Res.string.focus_guard_active_groups_blocklist)
                        },
                        style = typography.titleSmallEmphasized,
                        color = colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                }
                if (groups.isEmpty()) {
                    item {
                        Surface(
                            shape = shapes.large,
                            color = listItemColors.containerColor,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                stringResource(Res.string.focus_guard_no_groups),
                                style = typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    itemsIndexed(groups, key = { _, g -> "${config.mode}_${g.group.id}" }) { index, groupWithPkgs ->
                        val protectedPackages = remember { viewModel.getProtectedPackages() }
                        val activeForMode = config.activeGroupIdsFor(config.mode)
                        val isActive = groupWithPkgs.group.id in activeForMode
                        val count = remember(groupWithPkgs.packages, protectedPackages) {
                            groupWithPkgs.packages.count { it.packageName !in protectedPackages }
                        }
                        SegmentedListItem(
                            leadingContent = {
                                Checkbox(
                                    checked = isActive,
                                    onCheckedChange = null
                                )
                            },
                            supportingContent = {
                                Text(
                                    if (count == 1) stringResource(Res.string.focus_guard_group_app_count_one)
                                    else stringResource(Res.string.focus_guard_group_app_count, count)
                                )
                            },
                            shapes = segmentedListItemShapes(index, groups.size),
                            colors = listItemColors,
                            onClick = {
                                haptic.performToggle(!isActive)
                                viewModel.toggleGroupActive(groupWithPkgs.group.id)
                            }
                        ) { Text(groupWithPkgs.group.name) }
                    }
                }

                // Per-Topic presets (optional)
                if (topics.isNotEmpty() && groups.isNotEmpty()) {
                    item { Spacer(Modifier.height(14.dp)) }
                    item {
                        Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                            Text(
                                stringResource(Res.string.focus_guard_topic_presets),
                                style = typography.titleSmallEmphasized,
                                color = colorScheme.primary
                            )
                            Text(
                                stringResource(Res.string.focus_guard_topic_presets_desc),
                                style = typography.bodySmall,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    itemsIndexed(topics, key = { _, t -> "topic_${config.mode}_${t.id}" }) { index, topic ->
                        val overrideIds = config.topicOverridesFor(config.mode)[topic.id]
                        val existingIds = remember(groups) { groups.mapTo(mutableSetOf()) { it.group.id } }
                        val validOverrideCount = overrideIds?.count { it in existingIds }
                        SegmentedListItem(
                            supportingContent = {
                                Text(
                                    when (validOverrideCount) {
                                        null -> stringResource(Res.string.focus_guard_topic_using_global)
                                        1 -> stringResource(Res.string.focus_guard_topic_custom_groups_one)
                                        else -> stringResource(
                                            Res.string.focus_guard_topic_custom_groups,
                                            validOverrideCount
                                        )
                                    }
                                )
                            },
                            trailingContent = {
                                Icon(painterResource(Res.drawable.arrow_forward_big), null)
                            },
                            shapes = segmentedListItemShapes(index, topics.size),
                            colors = listItemColors,
                            onClick = { editingTopicPreset = topic }
                        ) { Text(topic.name) }
                    }
                }

                // Permissions & reliability
                item { Spacer(Modifier.height(14.dp)) }
                item {
                    Text(
                        stringResource(Res.string.focus_guard_permissions),
                        style = typography.titleSmallEmphasized,
                        color = colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                }
                item {
                    PermissionStatusItem(
                        title = stringResource(Res.string.focus_guard_usage_access_title),
                        description = stringResource(Res.string.focus_guard_usage_access_desc),
                        granted = permissionStatus.usageAccessEnabled,
                        icon = { Icon(painterResource(Res.drawable.shield), null) },
                        index = 0,
                        count = 4,
                        onClick = { activeRationale = PermissionRationaleDialog.USAGE_ACCESS }
                    )
                }
                item {
                    PermissionStatusItem(
                        title = stringResource(Res.string.focus_guard_overlay_title),
                        description = stringResource(Res.string.focus_guard_overlay_desc),
                        granted = permissionStatus.overlayEnabled,
                        icon = { Icon(painterResource(Res.drawable.shield), null) },
                        index = 1,
                        count = 4,
                        onClick = { activeRationale = PermissionRationaleDialog.OVERLAY }
                    )
                }
                item {
                    PermissionStatusItem(
                        title = stringResource(Res.string.focus_guard_notification_listener_title),
                        description = stringResource(Res.string.focus_guard_notification_listener_desc),
                        granted = permissionStatus.notificationListenerEnabled,
                        icon = { Icon(painterResource(Res.drawable.info), null) },
                        index = 2,
                        count = 4,
                        onClick = { activeRationale = PermissionRationaleDialog.NOTIFICATION_LISTENER }
                    )
                }
                item {
                    PermissionStatusItem(
                        title = stringResource(Res.string.focus_guard_battery_title),
                        description = stringResource(Res.string.focus_guard_battery_desc),
                        granted = permissionStatus.ignoringBatteryOptimizations,
                        icon = { Icon(painterResource(Res.drawable.bolt), null) },
                        index = 3,
                        count = 4,
                        onClick = { activeRationale = PermissionRationaleDialog.BATTERY }
                    )
                }

                // Transparency notes
                item { Spacer(Modifier.height(14.dp)) }
                item {
                    Surface(
                        shape = shapes.large,
                        color = colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    painterResource(Res.drawable.info),
                                    null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    stringResource(Res.string.focus_guard_privacy_note),
                                    style = typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                stringResource(Res.string.focus_guard_post_delivery_note),
                                style = typography.bodySmall,
                                color = colorScheme.onSurfaceVariant
                            )
                            Text(
                                stringResource(Res.string.focus_guard_best_effort_note),
                                style = typography.bodySmall,
                                color = colorScheme.onSurfaceVariant
                            )
                            Text(
                                stringResource(Res.string.focus_guard_dnd_note),
                                style = typography.bodySmall,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun FocusGuardToggleItem(
    checked: Boolean,
    enabled: Boolean,
    icon: (@Composable () -> Unit)?,
    title: String,
    description: String,
    index: Int,
    count: Int,
    onCheckedChange: (Boolean) -> Unit
) {
    SegmentedListItem(
        onClick = { if (enabled) onCheckedChange(!checked) },
        enabled = enabled,
        leadingContent = icon,
        supportingContent = { Text(description) },
        trailingContent = {
            Switch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = onCheckedChange,
                thumbContent = {
                    if (checked) {
                        Icon(
                            painterResource(Res.drawable.check),
                            null,
                            modifier = Modifier.size(SwitchDefaults.IconSize)
                        )
                    } else {
                        Icon(
                            painterResource(Res.drawable.clear),
                            null,
                            modifier = Modifier.size(SwitchDefaults.IconSize)
                        )
                    }
                },
                colors = switchColors
            )
        },
        shapes = segmentedListItemShapes(index, count),
        colors = listItemColors
    ) { Text(title) }
}

@Composable
private fun PermissionStatusItem(
    title: String,
    description: String,
    granted: Boolean,
    icon: @Composable () -> Unit,
    index: Int,
    count: Int,
    onClick: () -> Unit
) {
    SegmentedListItem(
        onClick = onClick,
        leadingContent = icon,
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(description)
                Text(
                    if (granted) stringResource(Res.string.focus_guard_permission_enabled)
                    else stringResource(Res.string.focus_guard_permission_needed),
                    style = typography.labelMedium,
                    color = if (granted) colorScheme.primary else colorScheme.error
                )
            }
        },
        trailingContent = {
            Icon(
                painterResource(if (granted) Res.drawable.check else Res.drawable.arrow_forward_big),
                null,
                tint = if (granted) colorScheme.primary else colorScheme.onSurfaceVariant
            )
        },
        shapes = segmentedListItemShapes(index, count),
        colors = listItemColors
    ) { Text(title) }
}
