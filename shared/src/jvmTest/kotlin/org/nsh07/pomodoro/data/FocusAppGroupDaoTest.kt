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

package org.nsh07.pomodoro.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FocusAppGroupDaoTest : DatabaseTest() {

    private val dao by lazy { database.focusAppGroupDao() }
    private val repository by lazy { AppFocusAppGroupRepository(dao, Dispatchers.Unconfined) }

    @Test
    fun createRenameAndDeleteGroup_worksCaseInsensitivelyWithinSameListType() = runBlocking {
        val blockId = repository.createGroup("Social Media", FocusAppGroup.LIST_TYPE_BLOCKLIST)
        assertTrue(blockId > 0L)

        // Duplicate name differing only in case within same listType is rejected
        assertEquals(-1L, repository.createGroup("social media", FocusAppGroup.LIST_TYPE_BLOCKLIST))

        // Same name IS allowed in the opposite listType (Allowlist vs Blocklist)
        val allowId = repository.createGroup("Social Media", FocusAppGroup.LIST_TYPE_ALLOWLIST)
        assertTrue(allowId > 0L)

        // Blank name rejected
        assertEquals(-1L, repository.createGroup("   ", FocusAppGroup.LIST_TYPE_BLOCKLIST))

        assertTrue(repository.renameGroup(blockId, "Distractions"))
        val blockGroups = repository.observeGroupsWithPackagesByType(FocusAppGroup.LIST_TYPE_BLOCKLIST).first()
        val allowGroups = repository.observeGroupsWithPackagesByType(FocusAppGroup.LIST_TYPE_ALLOWLIST).first()
        assertEquals(listOf("Distractions"), blockGroups.map { it.group.name })
        assertEquals(listOf("Social Media"), allowGroups.map { it.group.name })

        val otherBlockId = repository.createGroup("Games", FocusAppGroup.LIST_TYPE_BLOCKLIST)
        assertFalse(repository.renameGroup(otherBlockId, "distractions"))

        repository.deleteGroup(blockId)
        val remainingBlock = repository.getGroupsWithPackagesByType(FocusAppGroup.LIST_TYPE_BLOCKLIST)
        assertEquals(listOf("Games"), remainingBlock.map { it.group.name })
        // Allowlist group untouched
        assertEquals(
            listOf("Social Media"),
            repository.getGroupsWithPackagesByType(FocusAppGroup.LIST_TYPE_ALLOWLIST).map { it.group.name }
        )
    }

    @Test
    fun packageAssignments_supportMultipleGroupsAndCascadeDelete() = runBlocking {
        val socialId = repository.createGroup("Social")
        val videoId = repository.createGroup("Video")

        repository.replacePackagesForGroup(socialId, setOf("com.app.a", "com.app.shared"))
        repository.replacePackagesForGroup(videoId, setOf("com.app.b", "com.app.shared"))

        assertEquals(
            setOf("com.app.a", "com.app.b", "com.app.shared"),
            repository.getPackageNamesForGroups(setOf(socialId, videoId))
        )

        repository.removePackageFromGroup(socialId, "com.app.a")
        assertEquals(
            setOf("com.app.shared"),
            repository.getPackageNamesForGroups(setOf(socialId))
        )

        // Deleting a group cascades its package mappings without affecting other groups
        repository.deleteGroup(socialId)
        assertEquals(emptySet(), repository.getPackageNamesForGroups(setOf(socialId)))
        assertEquals(
            setOf("com.app.b", "com.app.shared"),
            repository.getPackageNamesForGroups(setOf(videoId))
        )
    }
}
