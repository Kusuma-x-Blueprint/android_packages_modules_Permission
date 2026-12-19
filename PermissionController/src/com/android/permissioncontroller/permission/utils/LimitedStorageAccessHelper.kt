/*
 * Copyright (C) 2026 Pelita
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.permissioncontroller.permission.utils

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.UserHandle
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log

/**
 * Helper for managing per-app Limited Storage Access state and storage grants
 * across PermissionController, MediaProvider, and Settings.
 */
object LimitedStorageAccessHelper {
    private const val TAG = "LimitedStorageAccess"

    const val ACTION_MANAGE_LIMITED_STORAGE_ACCESS =
        "android.settings.ACTION_MANAGE_LIMITED_STORAGE_ACCESS"
    const val EXTRA_LIMITED_STORAGE_ACCESS_MODE =
        "android.intent.extra.LIMITED_STORAGE_ACCESS_MODE"

    const val SETTING_LIMITED_STORAGE_PACKAGES = "limited_storage_access_packages"

    const val GRANT_TYPE_FOLDER = 0
    const val GRANT_TYPE_FILE = 1
    const val GRANT_TYPE_IMAGE = 2

    private const val CALL_GET_GRANTS = "limited_storage_get_grants"
    private const val CALL_ADD_GRANT = "limited_storage_add_grant"
    private const val CALL_REMOVE_GRANT = "limited_storage_remove_grant"

    private const val EXTRA_PACKAGE_NAME = "package_name"
    private const val EXTRA_USER_ID = "user_id"
    private const val EXTRA_GRANT_TYPE = "grant_type"
    private const val EXTRA_URI = "uri"
    private const val EXTRA_PATH = "path"
    private const val EXTRA_PATHS = "paths"
    private const val EXTRA_DISPLAY_NAMES = "display_names"
    private const val EXTRA_TYPES = "types"
    private const val EXTRA_SUCCESS = "success"

    data class StorageGrantItem(
        val grantType: Int,
        val path: String,
        val displayName: String,
    )

    private val STORAGE_PERMISSION_GROUPS =
        setOf(
            Manifest.permission_group.STORAGE,
            Manifest.permission_group.READ_MEDIA_VISUAL,
            Manifest.permission_group.READ_MEDIA_AURAL,
        )

    private val STORAGE_PERMISSIONS =
        setOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.ACCESS_MEDIA_LOCATION,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            Manifest.permission.MANAGE_EXTERNAL_STORAGE,
        )

    @JvmStatic
    fun isStoragePermissionGroup(groupName: String?): Boolean {
        return groupName != null && groupName in STORAGE_PERMISSION_GROUPS
    }

    @JvmStatic
    fun isStoragePermission(permissionName: String?): Boolean {
        return permissionName != null && permissionName in STORAGE_PERMISSIONS
    }

    @JvmStatic
    fun isEnabled(context: Context, packageName: String?): Boolean {
        if (packageName.isNullOrEmpty()) return false
        val raw =
            try {
                Settings.Secure.getString(
                    context.contentResolver,
                    SETTING_LIMITED_STORAGE_PACKAGES,
                )
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read limited storage packages", e)
                null
            } ?: return false
        return raw.split(':').any { it == packageName }
    }

    @JvmStatic
    fun setEnabled(context: Context, packageName: String?, enabled: Boolean) {
        if (packageName.isNullOrEmpty()) return
        try {
            val raw =
                Settings.Secure.getString(
                    context.contentResolver,
                    SETTING_LIMITED_STORAGE_PACKAGES,
                ) ?: ""
            val packages = raw.split(':').filter { it.isNotEmpty() }.toMutableSet()
            val changed =
                if (enabled) {
                    packages.add(packageName)
                } else {
                    packages.remove(packageName)
                }
            if (changed) {
                Settings.Secure.putString(
                    context.contentResolver,
                    SETTING_LIMITED_STORAGE_PACKAGES,
                    packages.joinToString(":"),
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update limited storage access for $packageName", e)
        }
    }

    @JvmStatic
    fun getGrants(context: Context, packageName: String, userId: Int): List<StorageGrantItem> {
        val extras =
            Bundle().apply {
                putString(EXTRA_PACKAGE_NAME, packageName)
                putInt(EXTRA_USER_ID, userId)
            }
        val result =
            try {
                context.contentResolver.call(MediaStore.AUTHORITY, CALL_GET_GRANTS, null, extras)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load storage grants for $packageName", e)
                null
            } ?: return emptyList()

        val paths = result.getStringArrayList(EXTRA_PATHS) ?: return emptyList()
        val displayNames = result.getStringArrayList(EXTRA_DISPLAY_NAMES) ?: return emptyList()
        val types = result.getIntArray(EXTRA_TYPES) ?: return emptyList()

        val count = minOf(paths.size, displayNames.size, types.size)
        val items = ArrayList<StorageGrantItem>(count)
        for (i in 0 until count) {
            items.add(StorageGrantItem(types[i], paths[i], displayNames[i]))
        }
        return items
    }

    @JvmStatic
    fun addGrant(
        context: Context,
        packageName: String,
        userId: Int,
        uri: Uri,
        grantType: Int,
    ): Boolean {
        val extras =
            Bundle().apply {
                putString(EXTRA_PACKAGE_NAME, packageName)
                putInt(EXTRA_USER_ID, userId)
                putParcelable(EXTRA_URI, uri)
                putInt(EXTRA_GRANT_TYPE, grantType)
            }
        return try {
            val result =
                context.contentResolver.call(MediaStore.AUTHORITY, CALL_ADD_GRANT, null, extras)
            result?.getBoolean(EXTRA_SUCCESS, false) == true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to add storage grant for $packageName", e)
            false
        }
    }

    @JvmStatic
    fun removeGrant(context: Context, packageName: String, userId: Int, path: String): Boolean {
        val extras =
            Bundle().apply {
                putString(EXTRA_PACKAGE_NAME, packageName)
                putInt(EXTRA_USER_ID, userId)
                putString(EXTRA_PATH, path)
            }
        return try {
            val result =
                context.contentResolver.call(MediaStore.AUTHORITY, CALL_REMOVE_GRANT, null, extras)
            result?.getBoolean(EXTRA_SUCCESS, false) == true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to remove storage grant for $packageName", e)
            false
        }
    }

    @JvmStatic
    fun createManageIntent(context: Context, packageName: String, user: UserHandle): Intent {
        return Intent(ACTION_MANAGE_LIMITED_STORAGE_ACCESS).apply {
            setPackage(context.packageName)
            putExtra(Intent.EXTRA_PACKAGE_NAME, packageName)
            putExtra(Intent.EXTRA_USER, user)
        }
    }
}
