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
import android.graphics.Rect
import android.os.Bundle
import android.os.UserHandle
import android.text.TextUtils
import android.view.MotionEvent
import android.view.TouchDelegate
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceViewHolder
import com.android.permissioncontroller.R
import com.android.permissioncontroller.permission.utils.LimitedContactAccessHelper
import com.android.permissioncontroller.permission.utils.LimitedContactAccessHelper.ContactGrantItem
import com.android.settingslib.widget.ActionButtonsPreference
import com.android.settingslib.widget.IntroPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import com.android.settingslib.widget.TwoTargetPreference
import com.android.settingslib.widget.ZeroStatePreference

/**
 * Settings screen for managing an app's Limited Contact Access grants.
 */
class LimitedContactAccessFragment : SettingsBasePreferenceFragment() {

    private lateinit var targetPackageName: String

    private lateinit var contactsCategory: PreferenceCategory
    private lateinit var groupsCategory: PreferenceCategory
    private lateinit var dataCategory: PreferenceCategory
    private lateinit var zeroStatePreference: ZeroStatePreference

    private lateinit var pickerLauncher: ActivityResultLauncher<Intent>

    override fun onCreate(savedInstanceState: Bundle?) {
        val args = requireArguments()
        targetPackageName = args.getString(Intent.EXTRA_PACKAGE_NAME) ?: ""

        super.onCreate(savedInstanceState)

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

        createAppHeaderPreference(context)?.let { screen.addPreference(it) }

        val actionsPref =
            ActionButtonsPreference(context).apply {
                key = "limited_contact_actions"
                setButton1Text(R.string.limited_contact_add_contact)
                setButton1Icon(R.drawable.ic_limited_add_contact)
                setButton1OnClickListener {
                    launchPicker(LimitedContactAccessHelper.GRANT_TYPE_CONTACT)
                }
                setButton2Text(R.string.limited_contact_add_group)
                setButton2Icon(R.drawable.ic_limited_add_group)
                setButton2OnClickListener {
                    launchPicker(LimitedContactAccessHelper.GRANT_TYPE_GROUP)
                }
                setButton3Text(R.string.limited_contact_add_data)
                setButton3Icon(R.drawable.ic_limited_add_data)
                setButton3OnClickListener {
                    launchPicker(LimitedContactAccessHelper.GRANT_TYPE_DATA)
                }
            }
        screen.addPreference(actionsPref)

        contactsCategory =
            PermissionPreferenceCategory(context).apply {
                key = "category_contacts"
                setTitle(R.string.limited_contact_category_contacts)
            }
        groupsCategory =
            PermissionPreferenceCategory(context).apply {
                key = "category_groups"
                setTitle(R.string.limited_contact_category_groups)
            }
        dataCategory =
            PermissionPreferenceCategory(context).apply {
                key = "category_data"
                setTitle(R.string.limited_contact_category_data)
            }

        zeroStatePreference =
            ZeroStatePreference(context).apply {
                key = "limited_contact_zero_state"
                setIcon(R.drawable.ic_limited_add_contact)
                setTitle(R.string.limited_contact_zero_state_title)
                setSummary(R.string.limited_contact_zero_state_summary)
            }

        screen.addPreference(contactsCategory)
        screen.addPreference(groupsCategory)
        screen.addPreference(dataCategory)
        screen.addPreference(zeroStatePreference)

        preferenceScreen = screen
        refreshGrants()
    }

    override fun onResume() {
        super.onResume()
        refreshGrants()
    }

    private fun createAppHeaderPreference(context: Context): IntroPreference? {
        if (targetPackageName.isEmpty()) return null
        return try {
            val pm = context.packageManager
            val packageInfo = pm.getPackageInfo(targetPackageName, 0)
            val appInfo = packageInfo.applicationInfo ?: return null
            IntroPreference(context).apply {
                key = "limited_contact_app_header"
                icon = pm.getApplicationIcon(appInfo)
                title = pm.getApplicationLabel(appInfo)
                if (!packageInfo.versionName.isNullOrEmpty()) {
                    summary = packageInfo.versionName
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun launchPicker(grantType: Int) {
        val intent =
            Intent(LimitedContactAccessHelper.ACTION_PICK_LIMITED_CONTACTS).apply {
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

        populateCategory(contactsCategory, contacts)
        populateCategory(groupsCategory, groups)
        populateCategory(dataCategory, data)
        zeroStatePreference.isVisible = grants.isEmpty()
    }

    private fun populateCategory(
        category: PreferenceCategory,
        items: List<ContactGrantItem>,
    ) {
        category.removeAll()
        if (items.isEmpty()) {
            category.isVisible = false
            return
        }
        category.isVisible = true
        val context = requireContext()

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
    ) : TwoTargetPreference(context) {

        private var expanded = false

        init {
            val primaryText = item.label.ifBlank { item.sublabel }
            title = primaryText
            isSingleLineTitle = true
            if (item.sublabel.isNotEmpty() && item.sublabel != primaryText) {
                summary = item.sublabel
            }
            setIcon(
                when (item.grantType) {
                    LimitedContactAccessHelper.GRANT_TYPE_GROUP -> R.drawable.ic_limited_item_group
                    LimitedContactAccessHelper.GRANT_TYPE_DATA -> R.drawable.ic_limited_item_data
                    else -> R.drawable.ic_limited_item_contact
                }
            )
            setIconSize(ICON_SIZE_SMALL)
            setOnPreferenceClickListener {
                expanded = !expanded
                notifyChanged()
                true
            }
        }

        override fun getSecondTargetResId(): Int = R.layout.limited_storage_delete_widget

        override fun shouldHideSecondTarget(): Boolean = false

        override fun onBindViewHolder(holder: PreferenceViewHolder) {
            super.onBindViewHolder(holder)
            val titleView = holder.findViewById(android.R.id.title) as? TextView
            titleView?.maxLines = 1
            titleView?.ellipsize = TextUtils.TruncateAt.END
            val summaryView = holder.findViewById(android.R.id.summary) as? TextView
            if (expanded) {
                summaryView?.maxLines = Int.MAX_VALUE
                summaryView?.ellipsize = null
            } else {
                summaryView?.maxLines = 1
                summaryView?.ellipsize = TextUtils.TruncateAt.END
            }

            val divider =
                holder.findViewById(
                    com.android.settingslib.widget.preference.twotarget.R.id.two_target_divider
                )
            divider?.visibility = View.GONE

            val deleteBtn = holder.findViewById(R.id.btn_delete_grant) as? ImageButton
            deleteBtn?.apply {
                background = null
                setOnClickListener { onDelete(item) }
                setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            val btnLoc = IntArray(2)
                            val rowLoc = IntArray(2)
                            v.getLocationInWindow(btnLoc)
                            holder.itemView.getLocationInWindow(rowLoc)
                            holder.itemView.drawableHotspotChanged(
                                btnLoc[0] - rowLoc[0] + event.x,
                                btnLoc[1] - rowLoc[1] + event.y,
                            )
                            holder.itemView.isPressed = true
                        }
                        MotionEvent.ACTION_UP,
                        MotionEvent.ACTION_CANCEL -> {
                            holder.itemView.isPressed = false
                        }
                    }
                    false
                }
            }

            val row = holder.itemView as? ViewGroup
            if (row != null && deleteBtn != null) {
                row.post {
                    val rect = Rect()
                    deleteBtn.getDrawingRect(rect)
                    row.offsetDescendantRectToMyCoords(deleteBtn, rect)
                    rect.top = 0
                    rect.bottom = row.height
                    if (row.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                        rect.left = 0
                    } else {
                        rect.right = row.width
                    }
                    row.touchDelegate = TouchDelegate(rect, deleteBtn)
                }
            }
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
