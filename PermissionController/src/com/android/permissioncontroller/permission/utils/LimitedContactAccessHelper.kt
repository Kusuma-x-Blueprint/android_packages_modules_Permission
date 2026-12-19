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
import android.os.Bundle
import android.os.UserHandle
import android.provider.ContactsContract
import android.provider.Settings
import android.util.Log

/**
 * Helper for managing per-app Limited Contact Access state, grants, and picker queries
 * across PermissionController and ContactsProvider.
 */
object LimitedContactAccessHelper {
    private const val TAG = "LimitedContactAccess"

    const val ACTION_MANAGE_LIMITED_CONTACT_ACCESS =
        "android.settings.ACTION_MANAGE_LIMITED_CONTACT_ACCESS"
    const val EXTRA_GRANT_TYPE = "grant_type"

    const val SETTING_LIMITED_CONTACT_PACKAGES = "limited_contact_access_packages"

    const val GRANT_TYPE_CONTACT = 0
    const val GRANT_TYPE_GROUP = 1
    const val GRANT_TYPE_DATA = 2

    private const val CALL_GET_GRANTS = "limited_contact_get_grants"
    private const val CALL_ADD_GRANTS = "limited_contact_add_grants"
    private const val CALL_REMOVE_GRANT = "limited_contact_remove_grant"
    private const val CALL_LIST_CONTACTS = "limited_contact_list_contacts"
    private const val CALL_LIST_GROUPS = "limited_contact_list_groups"
    private const val CALL_LIST_DATA = "limited_contact_list_data"
    private const val CALL_GET_PHOTO = "limited_contact_get_photo"

    private const val EXTRA_PACKAGE_NAME = "package_name"
    private const val EXTRA_TARGET_ID = "target_id"
    private const val EXTRA_CONTACT_ID = "contact_id"
    private const val EXTRA_PHOTO_BYTES = "photo_bytes"
    private const val EXTRA_TARGET_IDS = "target_ids"
    private const val EXTRA_CONTACT_IDS = "contact_ids"
    private const val EXTRA_TYPES = "types"
    private const val EXTRA_LABELS = "labels"
    private const val EXTRA_SUBLABELS = "sublabels"
    private const val EXTRA_DATA_KINDS = "data_kinds"
    private const val EXTRA_SUCCESS = "success"

    data class ContactGrantItem(
        val grantType: Int,
        val targetId: Long,
        val contactId: Long,
        val label: String,
        val sublabel: String = "",
        val dataKind: String = "",
    )

    private val CONTACT_PERMISSIONS =
        setOf(
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.GET_ACCOUNTS,
        )

    @JvmStatic
    fun isContactsPermissionGroup(groupName: String?): Boolean {
        return Manifest.permission_group.CONTACTS == groupName
    }

    @JvmStatic
    fun isContactsPermission(permissionName: String?): Boolean {
        return permissionName != null && permissionName in CONTACT_PERMISSIONS
    }

    @JvmStatic
    fun isEnabled(context: Context, packageName: String?): Boolean {
        if (packageName.isNullOrEmpty()) return false
        val raw =
            try {
                Settings.Secure.getString(
                    context.contentResolver,
                    SETTING_LIMITED_CONTACT_PACKAGES,
                )
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read limited contact packages", e)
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
                    SETTING_LIMITED_CONTACT_PACKAGES,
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
                    SETTING_LIMITED_CONTACT_PACKAGES,
                    packages.joinToString(":"),
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update limited contact access for $packageName", e)
        }
    }

    @JvmStatic
    fun getGrants(context: Context, packageName: String): List<ContactGrantItem> {
        val extras = Bundle().apply { putString(EXTRA_PACKAGE_NAME, packageName) }
        val result =
            try {
                context.contentResolver.call(
                    ContactsContract.AUTHORITY,
                    CALL_GET_GRANTS,
                    null,
                    extras,
                )
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load contact grants for $packageName", e)
                null
            } ?: return emptyList()

        val types = result.getIntArray(EXTRA_TYPES) ?: return emptyList()
        val targetIds = result.getLongArray(EXTRA_TARGET_IDS) ?: return emptyList()
        val contactIds = result.getLongArray(EXTRA_CONTACT_IDS) ?: LongArray(0)
        val labels = result.getStringArrayList(EXTRA_LABELS) ?: return emptyList()
        val sublabels = result.getStringArrayList(EXTRA_SUBLABELS) ?: ArrayList()

        val count = minOf(types.size, targetIds.size, labels.size)
        val items = ArrayList<ContactGrantItem>(count)
        for (i in 0 until count) {
            items.add(
                ContactGrantItem(
                    grantType = types[i],
                    targetId = targetIds[i],
                    contactId = if (i < contactIds.size) contactIds[i] else -1L,
                    label = labels[i],
                    sublabel = if (i < sublabels.size) sublabels[i] else "",
                )
            )
        }
        return items
    }

    @JvmStatic
    fun addGrants(
        context: Context,
        packageName: String,
        grantType: Int,
        items: List<ContactGrantItem>,
    ): Boolean {
        if (items.isEmpty()) return true
        val targetIds = LongArray(items.size) { items[it].targetId }
        val contactIds = LongArray(items.size) { items[it].contactId }
        val labels = ArrayList<String>(items.size).apply { items.forEach { add(it.label) } }
        val sublabels = ArrayList<String>(items.size).apply { items.forEach { add(it.sublabel) } }

        val extras =
            Bundle().apply {
                putString(EXTRA_PACKAGE_NAME, packageName)
                putInt(EXTRA_GRANT_TYPE, grantType)
                putLongArray(EXTRA_TARGET_IDS, targetIds)
                putLongArray(EXTRA_CONTACT_IDS, contactIds)
                putStringArrayList(EXTRA_LABELS, labels)
                putStringArrayList(EXTRA_SUBLABELS, sublabels)
            }
        return try {
            val result =
                context.contentResolver.call(
                    ContactsContract.AUTHORITY,
                    CALL_ADD_GRANTS,
                    null,
                    extras,
                )
            result?.getBoolean(EXTRA_SUCCESS, false) == true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to add contact grants for $packageName", e)
            false
        }
    }

    @JvmStatic
    fun removeGrant(
        context: Context,
        packageName: String,
        grantType: Int,
        targetId: Long,
    ): Boolean {
        val extras =
            Bundle().apply {
                putString(EXTRA_PACKAGE_NAME, packageName)
                putInt(EXTRA_GRANT_TYPE, grantType)
                putLong(EXTRA_TARGET_ID, targetId)
            }
        return try {
            val result =
                context.contentResolver.call(
                    ContactsContract.AUTHORITY,
                    CALL_REMOVE_GRANT,
                    null,
                    extras,
                )
            result?.getBoolean(EXTRA_SUCCESS, false) == true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to remove contact grant for $packageName", e)
            false
        }
    }

    @JvmStatic
    fun listPickerItems(context: Context, grantType: Int): List<ContactGrantItem> {
        val method =
            when (grantType) {
                GRANT_TYPE_CONTACT -> CALL_LIST_CONTACTS
                GRANT_TYPE_GROUP -> CALL_LIST_GROUPS
                GRANT_TYPE_DATA -> CALL_LIST_DATA
                else -> return emptyList()
            }
        val result =
            try {
                context.contentResolver.call(ContactsContract.AUTHORITY, method, null, null)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to list picker items for type $grantType", e)
                null
            } ?: return emptyList()

        val targetIds = result.getLongArray(EXTRA_TARGET_IDS) ?: return emptyList()
        val contactIds = result.getLongArray(EXTRA_CONTACT_IDS) ?: LongArray(0)
        val labels = result.getStringArrayList(EXTRA_LABELS) ?: return emptyList()
        val sublabels = result.getStringArrayList(EXTRA_SUBLABELS) ?: ArrayList()
        val kinds = result.getStringArrayList(EXTRA_DATA_KINDS) ?: ArrayList()

        val count = minOf(targetIds.size, labels.size)
        val items = ArrayList<ContactGrantItem>(count)
        for (i in 0 until count) {
            items.add(
                ContactGrantItem(
                    grantType = grantType,
                    targetId = targetIds[i],
                    contactId = if (i < contactIds.size) contactIds[i] else -1L,
                    label = labels[i],
                    sublabel = if (i < sublabels.size) sublabels[i] else "",
                    dataKind = if (i < kinds.size) kinds[i] else "",
                )
            )
        }
        return items
    }

    @JvmStatic
    fun getContactPhotoBytes(context: Context, contactId: Long): ByteArray? {
        if (contactId < 0) return null
        val extras = Bundle().apply { putLong(EXTRA_CONTACT_ID, contactId) }
        return try {
            val result =
                context.contentResolver.call(
                    ContactsContract.AUTHORITY,
                    CALL_GET_PHOTO,
                    null,
                    extras,
                )
            result?.getByteArray(EXTRA_PHOTO_BYTES)
        } catch (e: Exception) {
            null
        }
    }

    @JvmStatic
    fun createManageIntent(context: Context, packageName: String, user: UserHandle): Intent {
        return Intent(ACTION_MANAGE_LIMITED_CONTACT_ACCESS).apply {
            setPackage(context.packageName)
            putExtra(Intent.EXTRA_PACKAGE_NAME, packageName)
            putExtra(Intent.EXTRA_USER, user)
        }
    }
}
