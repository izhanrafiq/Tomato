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

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.nsh07.pomodoro.data.FocusAppGroupRepository
import org.nsh07.pomodoro.data.FocusAppGroupWithPackages
import org.nsh07.pomodoro.data.StateRepository
import org.nsh07.pomodoro.data.Topic
import org.nsh07.pomodoro.data.TopicRepository
import org.nsh07.pomodoro.ui.timerScreen.viewModel.TimerMode

class FocusGuardViewModel(
    private val context: Context,
    private val groupRepository: FocusAppGroupRepository,
    private val topicRepository: TopicRepository,
    private val installedAppProvider: InstalledAppProvider,
    private val focusGuardController: FocusGuardController,
    private val stateRepository: StateRepository
) : ViewModel() {

    val config: StateFlow<FocusGuardConfig> = focusGuardController.config
    val effectiveState: StateFlow<FocusGuardEffectiveState> = focusGuardController.effectiveState
    val sessionStats: StateFlow<FocusGuardSessionStats> = focusGuardController.sessionStats

    val currentTopicId: StateFlow<Long> = stateRepository.currentTopicId

    val topics: StateFlow<List<Topic>> = topicRepository
        .getAllTopics()
        .map { list -> list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }) }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val groups: StateFlow<List<FocusAppGroupWithPackages>> = config
        .map { it.mode.name }
        .distinctUntilChanged()
        .flatMapLatest { listType -> groupRepository.observeGroupsWithPackagesByType(listType) }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    val installedPackageSet: StateFlow<Set<String>> = _installedApps
        .map { list -> list.mapTo(mutableSetOf()) { it.packageName } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val installedAppLabels: StateFlow<Map<String, String>> = _installedApps
        .map { list -> list.associate { it.packageName to it.label } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _appsLoading = MutableStateFlow(false)
    val appsLoading: StateFlow<Boolean> = _appsLoading.asStateFlow()

    private val _permissionStatus = MutableStateFlow(FocusGuardPermissions.checkStatus(context))
    val permissionStatus: StateFlow<FocusGuardPermissionStatus> = _permissionStatus.asStateFlow()

    private val _groupNameError = MutableStateFlow<GroupNameError?>(null)
    val groupNameError: StateFlow<GroupNameError?> = _groupNameError.asStateFlow()

    val currentTimerRunning: StateFlow<Boolean> = stateRepository.timerState
        .map { it.timerRunning && it.timerMode == TimerMode.FOCUS }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            stateRepository.timerState.value.let { it.timerRunning && it.timerMode == TimerMode.FOCUS }
        )

    init {
        refreshPermissions()
        refreshInstalledApps()
    }

    fun refreshPermissions() {
        _permissionStatus.value = FocusGuardPermissions.checkStatus(context)
    }

    fun refreshInstalledApps() {
        if (_appsLoading.value) return
        viewModelScope.launch {
            _appsLoading.value = true
            try {
                _installedApps.value = installedAppProvider.getLaunchableApps()
            } finally {
                _appsLoading.value = false
            }
        }
    }

    suspend fun loadAppIcon(packageName: String) = installedAppProvider.loadAppIcon(packageName)

    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            focusGuardController.updateConfig { it.copy(enabled = enabled) }
        }
    }

    fun setBlockApps(enabled: Boolean) {
        viewModelScope.launch {
            focusGuardController.updateConfig { it.copy(blockApps = enabled) }
        }
    }

    fun setSuppressNotifications(enabled: Boolean) {
        viewModelScope.launch {
            focusGuardController.updateConfig { it.copy(suppressNotifications = enabled) }
        }
    }

    fun setDismissExistingNotifications(enabled: Boolean) {
        viewModelScope.launch {
            focusGuardController.updateConfig { it.copy(dismissExistingNotifications = enabled) }
        }
    }

    fun setMode(mode: FocusGuardMode) {
        viewModelScope.launch {
            focusGuardController.updateConfig { it.copy(mode = mode) }
        }
    }

    fun setAllowTempUnlock(enabled: Boolean) {
        viewModelScope.launch {
            focusGuardController.updateConfig { it.copy(allowTempUnlock = enabled) }
        }
    }

    fun setTempUnlockDurationMinutes(minutes: Int) {
        val clamped = FocusGuardConfig.clampTempUnlockMinutes(minutes)
        viewModelScope.launch {
            focusGuardController.updateConfig { it.copy(tempUnlockDurationMinutes = clamped) }
        }
    }

    fun revokeTempUnlock(packageName: String) {
        focusGuardController.revokeTempUnlock(packageName)
    }

    fun clearAllTempUnlocks() {
        focusGuardController.clearAllTempUnlocks()
    }

    fun setTopicGroupOverride(
        topicId: Long,
        groupIds: Set<Long>?,
        mode: FocusGuardMode = config.value.mode
    ) {
        viewModelScope.launch {
            focusGuardController.setTopicGroupOverride(topicId, groupIds, mode)
        }
    }

    fun clearSessionStats() {
        focusGuardController.clearSessionStats()
    }

    fun resolveAppLabel(packageName: String): String =
        installedAppProvider.getAppLabelOrNull(packageName) ?: packageName

    fun getProtectedPackages(): Set<String> = focusGuardController.getProtectedPackages()

    fun removeAllUninstalledPackages() {
        val installed = installedPackageSet.value
        if (installed.isEmpty()) return
        viewModelScope.launch {
            val modeGroups = groupRepository.getGroupsWithPackagesByType(config.value.mode.name)
            var changed = false
            for (groupWithPkgs in modeGroups) {
                val kept = groupWithPkgs.packageNames.filterTo(mutableSetOf()) { it in installed }
                if (kept.size != groupWithPkgs.packages.size) {
                    groupRepository.replacePackagesForGroup(groupWithPkgs.group.id, kept)
                    changed = true
                }
            }
            if (changed) {
                val timerState = stateRepository.timerState.value
                focusGuardController.syncTimerState(
                    timerRunning = timerState.timerRunning,
                    timerMode = timerState.timerMode
                )
            }
        }
    }

    fun toggleGroupActive(groupId: Long) {
        viewModelScope.launch {
            focusGuardController.updateConfig { current ->
                when (current.mode) {
                    FocusGuardMode.BLOCKLIST -> {
                        val updated = if (groupId in current.activeGroupIds) {
                            current.activeGroupIds - groupId
                        } else {
                            current.activeGroupIds + groupId
                        }
                        current.copy(activeGroupIds = updated)
                    }

                    FocusGuardMode.ALLOWLIST -> {
                        val updated = if (groupId in current.activeAllowlistGroupIds) {
                            current.activeAllowlistGroupIds - groupId
                        } else {
                            current.activeAllowlistGroupIds + groupId
                        }
                        current.copy(activeAllowlistGroupIds = updated)
                    }
                }
            }
        }
    }

    fun clearGroupNameError() {
        _groupNameError.value = null
    }

    fun createGroup(name: String, onCreated: (Long) -> Unit = {}) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _groupNameError.value = GroupNameError.EMPTY
            return
        }
        viewModelScope.launch {
            val id = groupRepository.createGroup(trimmed, listType = config.value.mode.name)
            if (id == -1L) {
                _groupNameError.value = GroupNameError.DUPLICATE
            } else {
                _groupNameError.value = null
                onCreated(id)
            }
        }
    }

    fun renameGroup(groupId: Long, newName: String, onRenamed: () -> Unit = {}) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            _groupNameError.value = GroupNameError.EMPTY
            return
        }
        viewModelScope.launch {
            val success = groupRepository.renameGroup(groupId, trimmed)
            if (!success) {
                _groupNameError.value = GroupNameError.DUPLICATE
            } else {
                _groupNameError.value = null
                onRenamed()
            }
        }
    }

    fun deleteGroup(groupId: Long) {
        viewModelScope.launch {
            groupRepository.deleteGroup(groupId)
            focusGuardController.onGroupDeleted(groupId)
        }
    }

    fun replaceGroupPackages(groupId: Long, packageNames: Set<String>) {
        val protected = focusGuardController.getProtectedPackages()
        val sanitized = packageNames - protected
        viewModelScope.launch {
            groupRepository.replacePackagesForGroup(groupId, sanitized)
            val timerState = stateRepository.timerState.value
            focusGuardController.syncTimerState(
                timerRunning = timerState.timerRunning,
                timerMode = timerState.timerMode
            )
        }
    }

    fun isPackageInstalled(packageName: String, knownInstalled: Set<String>): Boolean {
        if (knownInstalled.isEmpty()) return installedAppProvider.isPackageInstalled(packageName)
        return packageName in knownInstalled || installedAppProvider.isPackageInstalled(packageName)
    }

    enum class GroupNameError {
        EMPTY, DUPLICATE
    }
}
