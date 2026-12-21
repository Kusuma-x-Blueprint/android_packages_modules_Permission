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

package com.android.permissioncontroller.permission.ui

import android.content.Intent
import android.os.Bundle
import android.os.UserHandle
import com.android.permissioncontroller.R
import com.android.permissioncontroller.permission.ui.handheld.LimitedStorageAccessFragment
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.widget.SettingsThemeHelper

/**
 * Activity hosting [LimitedStorageAccessFragment] for configuring an app's
 * Limited Storage Access folders, files, and images.
 */
class LimitedStorageAccessActivity : CollapsingToolbarBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        if (SettingsThemeHelper.isExpressiveTheme(this)) {
            setTheme(R.style.Theme_PermissionController_Settings_Expressive_FilterTouches)
        }
        super.onCreate(savedInstanceState)

        val packageName = intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME)
        if (packageName.isNullOrEmpty()) {
            finish()
            return
        }
        @Suppress("DEPRECATION")
        val user =
            intent.getParcelableExtra(Intent.EXTRA_USER) ?: android.os.Process.myUserHandle()

        setTitle(R.string.limited_storage_access_title)
        setResult(RESULT_OK)

        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    LimitedStorageAccessFragment.newInstance(packageName, user),
                )
                .commit()
        }
    }
}
