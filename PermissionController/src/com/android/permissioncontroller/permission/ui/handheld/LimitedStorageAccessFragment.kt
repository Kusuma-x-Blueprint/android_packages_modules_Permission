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

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.UserHandle
import android.provider.MediaStore
import android.text.TextUtils
import android.view.MotionEvent
import android.view.TouchDelegate
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceViewHolder
import com.android.permissioncontroller.R
import com.android.permissioncontroller.permission.utils.LimitedStorageAccessHelper
import com.android.permissioncontroller.permission.utils.LimitedStorageAccessHelper.StorageGrantItem
import com.android.settingslib.widget.ActionButtonsPreference
import com.android.settingslib.widget.IntroPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import com.android.settingslib.widget.TwoTargetPreference
import com.android.settingslib.widget.ZeroStatePreference

/**
 * Settings screen for managing an app's Limited Storage Access items:
 * 3 ActionButtons (Add folder, Add file, Add image) and categorized lists
 * (Folders, Files, Images), each item with a delete button.
 */
class LimitedStorageAccessFragment : SettingsBasePreferenceFragment() {

    private lateinit var targetPackageName: String
    private lateinit var targetUser: UserHandle

    private lateinit var foldersCategory: PreferenceCategory
    private lateinit var filesCategory: PreferenceCategory
    private lateinit var imagesCategory: PreferenceCategory
    private lateinit var zeroStatePreference: ZeroStatePreference

    private lateinit var addFolderLauncher: ActivityResultLauncher<Intent>
    private lateinit var addFileLauncher: ActivityResultLauncher<Intent>
    private lateinit var addImageLauncher: ActivityResultLauncher<Intent>

    override fun onCreate(savedInstanceState: Bundle?) {
        val args = requireArguments()
        targetPackageName = args.getString(Intent.EXTRA_PACKAGE_NAME) ?: ""
        @Suppress("DEPRECATION")
        targetUser =
            args.getParcelable(Intent.EXTRA_USER) ?: android.os.Process.myUserHandle()

        super.onCreate(savedInstanceState)

        addFolderLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                handlePickerResult(
                    result.resultCode,
                    result.data,
                    LimitedStorageAccessHelper.GRANT_TYPE_FOLDER,
                )
            }
        addFileLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                handlePickerResult(
                    result.resultCode,
                    result.data,
                    LimitedStorageAccessHelper.GRANT_TYPE_FILE,
                )
            }
        addImageLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                handlePickerResult(
                    result.resultCode,
                    result.data,
                    LimitedStorageAccessHelper.GRANT_TYPE_IMAGE,
                )
            }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val context = requireContext()
        val screen = preferenceManager.createPreferenceScreen(context)

        createAppHeaderPreference(context)?.let { screen.addPreference(it) }

        val actionsPref =
            ActionButtonsPreference(context).apply {
                key = "limited_storage_actions"
                setButton1Text(R.string.limited_storage_add_folder)
                setButton1Icon(R.drawable.ic_limited_add_folder)
                setButton1OnClickListener { launchFolderPicker() }
                setButton2Text(R.string.limited_storage_add_file)
                setButton2Icon(R.drawable.ic_limited_add_file)
                setButton2OnClickListener { launchFilePicker("*/*", addFileLauncher) }
                setButton3Text(R.string.limited_storage_add_image)
                setButton3Icon(R.drawable.ic_limited_add_image)
                setButton3OnClickListener { launchImagePicker() }
            }
        screen.addPreference(actionsPref)

        foldersCategory =
            PermissionPreferenceCategory(context).apply {
                key = "category_folders"
                setTitle(R.string.limited_storage_category_folders)
            }
        filesCategory =
            PermissionPreferenceCategory(context).apply {
                key = "category_files"
                setTitle(R.string.limited_storage_category_files)
            }
        imagesCategory =
            PermissionPreferenceCategory(context).apply {
                key = "category_images"
                setTitle(R.string.limited_storage_category_images)
            }

        zeroStatePreference =
            ZeroStatePreference(context).apply {
                key = "limited_storage_zero_state"
                setIcon(R.drawable.ic_limited_add_folder)
                setTitle(R.string.limited_storage_zero_state_title)
                setSummary(R.string.limited_storage_zero_state_summary)
            }

        screen.addPreference(foldersCategory)
        screen.addPreference(filesCategory)
        screen.addPreference(imagesCategory)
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
                key = "limited_storage_app_header"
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

    private fun launchFolderPicker() {
        val intent =
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                putExtra(LimitedStorageAccessHelper.EXTRA_LIMITED_STORAGE_ACCESS_MODE, true)
                putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            }
        addFolderLauncher.launch(intent)
    }

    private fun launchFilePicker(mimeType: String, launcher: ActivityResultLauncher<Intent>) {
        val intent =
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = mimeType
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                putExtra(LimitedStorageAccessHelper.EXTRA_LIMITED_STORAGE_ACCESS_MODE, true)
                putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            }
        launcher.launch(intent)
    }

    @SuppressLint("NewApi")
    private fun launchImagePicker() {
        val intent =
            Intent(MediaStore.ACTION_PICK_IMAGES).apply {
                type = "image/*"
                putExtra(
                    MediaStore.EXTRA_PICK_IMAGES_MAX,
                    MediaStore.getPickImagesMaxLimit(),
                )
            }
        addImageLauncher.launch(intent)
    }

    private fun handlePickerResult(resultCode: Int, data: Intent?, grantType: Int) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            return
        }
        val uris = mutableListOf<Uri>()
        val clipData = data.clipData
        if (clipData != null && clipData.itemCount > 0) {
            for (i in 0 until clipData.itemCount) {
                clipData.getItemAt(i).uri?.let { uris.add(it) }
            }
        } else {
            data.data?.let { uris.add(it) }
        }
        if (uris.isEmpty()) {
            return
        }

        val context = requireContext()
        val userId = targetUser.identifier
        var anyFailed = false
        for (uri in uris) {
            val ok =
                LimitedStorageAccessHelper.addGrant(
                    context,
                    targetPackageName,
                    userId,
                    uri,
                    grantType,
                )
            if (!ok) {
                anyFailed = true
            }
        }
        if (anyFailed) {
            Toast.makeText(context, R.string.limited_storage_add_failed, Toast.LENGTH_SHORT).show()
        }
        refreshGrants()
    }

    private fun refreshGrants() {
        val context = context ?: return
        if (targetPackageName.isEmpty()) return

        val grants =
            LimitedStorageAccessHelper.getGrants(
                context,
                targetPackageName,
                targetUser.identifier,
            )

        val folders = grants.filter { it.grantType == LimitedStorageAccessHelper.GRANT_TYPE_FOLDER }
        val files = grants.filter { it.grantType == LimitedStorageAccessHelper.GRANT_TYPE_FILE }
        val images = grants.filter { it.grantType == LimitedStorageAccessHelper.GRANT_TYPE_IMAGE }

        populateCategory(foldersCategory, folders)
        populateCategory(filesCategory, files)
        populateCategory(imagesCategory, images)
        zeroStatePreference.isVisible = grants.isEmpty()
    }

    private fun populateCategory(
        category: PreferenceCategory,
        items: List<StorageGrantItem>,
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
                StorageGrantPreference(context, item) { toDelete ->
                    LimitedStorageAccessHelper.removeGrant(
                        context,
                        targetPackageName,
                        targetUser.identifier,
                        toDelete.path,
                    )
                    refreshGrants()
                }
            category.addPreference(pref)
        }
    }

    private class StorageGrantPreference(
        context: Context,
        private val item: StorageGrantItem,
        private val onDelete: (StorageGrantItem) -> Unit,
    ) : TwoTargetPreference(context) {

        private var expanded = false

        init {
            val cleanPath = item.displayName.trimEnd('/')
            val lastSlash = cleanPath.lastIndexOf('/')
            title = if (lastSlash >= 0) cleanPath.substring(lastSlash + 1) else cleanPath
            isSingleLineTitle = true
            summary = cleanPath
            setIcon(
                when (item.grantType) {
                    LimitedStorageAccessHelper.GRANT_TYPE_FOLDER -> R.drawable.ic_limited_item_folder
                    LimitedStorageAccessHelper.GRANT_TYPE_IMAGE -> R.drawable.ic_limited_item_image
                    else -> R.drawable.ic_limited_item_file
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
        fun newInstance(packageName: String, user: UserHandle): LimitedStorageAccessFragment {
            return LimitedStorageAccessFragment().apply {
                arguments =
                    Bundle().apply {
                        putString(Intent.EXTRA_PACKAGE_NAME, packageName)
                        putParcelable(Intent.EXTRA_USER, user)
                    }
            }
        }
    }
}
