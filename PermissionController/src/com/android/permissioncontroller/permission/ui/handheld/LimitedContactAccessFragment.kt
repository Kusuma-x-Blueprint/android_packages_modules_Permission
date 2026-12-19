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

package com.android.permissioncontroller.permission.ui.handheld

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.UserHandle
import android.widget.Button
import android.widget.ImageButton
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceViewHolder
import com.android.permissioncontroller.R
import com.android.permissioncontroller.permission.utils.LimitedContactAccessHelper
import com.android.permissioncontroller.permission.utils.LimitedContactAccessHelper.ContactGrantItem
import com.android.settingslib.widget.LayoutPreference

/**
 * Settings screen for managing an app's Limited Contact Access grants.
 */
class LimitedContactAccessFragment : PreferenceFragmentCompat() {

    private lateinit var targetPackageName: String
    private lateinit var targetUser: UserHandle

    private lateinit var contactsCategory: PreferenceCategory
    private lateinit var groupsCategory: PreferenceCategory
    private lateinit var dataCategory: PreferenceCategory

    private lateinit var pickerLauncher: ActivityResultLauncher<Intent>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val args = requireArguments()
        targetPackageName = args.getString(Intent.EXTRA_PACKAGE_NAME) ?: ""
        @Suppress("DEPRECATION")
        targetUser = args.getParcelable(Intent.EXTRA_USER) ?: android.os.Process.myUserHandle()

        pickerLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    refreshGrants()
                }
            }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val context = requireContext()
        val screen = preferenceManager.createPreferenceScreen(context)

        val actionsPref =
            LayoutPreference(context, R.layout.limited_contact_action_buttons).apply {
                key = "limited_contact_actions"
                isSelectable = false
            }
        actionsPref.findViewById<Button>(R.id.btn_add_contact)?.setOnClickListener {
            launchPicker(LimitedContactAccessHelper.GRANT_TYPE_CONTACT)
        }
        actionsPref.findViewById<Button>(R.id.btn_add_group)?.setOnClickListener {
            launchPicker(LimitedContactAccessHelper.GRANT_TYPE_GROUP)
        }
        actionsPref.findViewById<Button>(R.id.btn_add_data)?.setOnClickListener {
            launchPicker(LimitedContactAccessHelper.GRANT_TYPE_DATA)
        }
        screen.addPreference(actionsPref)

        contactsCategory =
            PreferenceCategory(context).apply {
                key = "category_contacts"
                setTitle(R.string.limited_contact_category_contacts)
            }
        groupsCategory =
            PreferenceCategory(context).apply {
                key = "category_groups"
                setTitle(R.string.limited_contact_category_groups)
            }
        dataCategory =
            PreferenceCategory(context).apply {
                key = "category_data"
                setTitle(R.string.limited_contact_category_data)
            }

        screen.addPreference(contactsCategory)
        screen.addPreference(groupsCategory)
        screen.addPreference(dataCategory)

        preferenceScreen = screen
        refreshGrants()
    }

    override fun onResume() {
        super.onResume()
        refreshGrants()
    }

    private fun launchPicker(grantType: Int) {
        val intent =
            Intent(requireContext(), LimitedContactPickerActivity::class.java).apply {
                putExtra(Intent.EXTRA_PACKAGE_NAME, targetPackageName)
                putExtra(LimitedContactAccessHelper.EXTRA_GRANT_TYPE, grantType)
            }
        pickerLauncher.launch(intent)
    }

    private fun refreshGrants() {
        val context = context ?: return
        if (targetPackageName.isEmpty()) return

        val grants = LimitedContactAccessHelper.getGrants(context, targetPackageName)
        val contacts =
            grants.filter { it.grantType == LimitedContactAccessHelper.GRANT_TYPE_CONTACT }
        val groups = grants.filter { it.grantType == LimitedContactAccessHelper.GRANT_TYPE_GROUP }
        val data = grants.filter { it.grantType == LimitedContactAccessHelper.GRANT_TYPE_DATA }

        populateCategory(contactsCategory, contacts, R.string.limited_contact_empty_contacts)
        populateCategory(groupsCategory, groups, R.string.limited_contact_empty_groups)
        populateCategory(dataCategory, data, R.string.limited_contact_empty_data)
    }

    private fun populateCategory(
        category: PreferenceCategory,
        items: List<ContactGrantItem>,
        emptyResId: Int,
    ) {
        category.removeAll()
        val context = requireContext()
        if (items.isEmpty()) {
            val emptyPref =
                Preference(context).apply {
                    setSummary(emptyResId)
                    isSelectable = false
                    isEnabled = false
                }
            category.addPreference(emptyPref)
            return
        }

        for (item in items) {
            val pref =
                ContactGrantPreference(context, item) { toDelete ->
                    LimitedContactAccessHelper.removeGrant(
                        context,
                        targetPackageName,
                        toDelete.grantType,
                        toDelete.targetId,
                    )
                    refreshGrants()
                }
            category.addPreference(pref)
        }
    }

    private class ContactGrantPreference(
        context: Context,
        private val item: ContactGrantItem,
        private val onDelete: (ContactGrantItem) -> Unit,
    ) : Preference(context) {

        init {
            val primaryText =
                item.label.ifBlank {
                    item.sublabel.ifBlank { context.getString(R.string.limited_contact_no_name) }
                }
            title = primaryText
            if (item.sublabel.isNotEmpty() && item.sublabel != primaryText) {
                summary = item.sublabel
            }
            isSelectable = false
            widgetLayoutResource = R.layout.limited_storage_delete_widget
        }

        override fun onBindViewHolder(holder: PreferenceViewHolder) {
            super.onBindViewHolder(holder)
            val deleteBtn = holder.findViewById(R.id.btn_delete_grant) as? ImageButton
            deleteBtn?.setOnClickListener { onDelete(item) }
        }
    }

    companion object {
        fun newInstance(packageName: String, user: UserHandle): LimitedContactAccessFragment {
            return LimitedContactAccessFragment().apply {
                arguments =
                    Bundle().apply {
                        putString(Intent.EXTRA_PACKAGE_NAME, packageName)
                        putParcelable(Intent.EXTRA_USER, user)
                    }
            }
        }
    }
}
