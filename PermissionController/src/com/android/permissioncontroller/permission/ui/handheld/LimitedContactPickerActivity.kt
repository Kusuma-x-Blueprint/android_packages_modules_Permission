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

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.os.Bundle
import android.util.LruCache
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.android.permissioncontroller.R
import com.android.permissioncontroller.permission.utils.LimitedContactAccessHelper
import com.android.permissioncontroller.permission.utils.LimitedContactAccessHelper.ContactGrantItem
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.color.MaterialColors
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Custom picker for Limited Contact Access.
 */
class LimitedContactPickerActivity : AppCompatActivity() {

    private enum class SortMode {
        NAME_ASC,
        NAME_DESC,
        PHONE_FIRST,
        EMAIL_FIRST,
    }

    private lateinit var targetPackageName: String
    private var grantType: Int = LimitedContactAccessHelper.GRANT_TYPE_CONTACT

    private lateinit var toolbar: MaterialToolbar
    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var selectButton: ExtendedFloatingActionButton

    private val items = mutableListOf<ContactGrantItem>()
    private val selectedIds = LinkedHashSet<Long>()
    private var selectionMode = false
    private var sortMode = SortMode.NAME_ASC

    private var dragSelecting = false
    private var dragAnchorPosition = RecyclerView.NO_POSITION
    private var dragLastPosition = RecyclerView.NO_POSITION

    private lateinit var adapter: PickerAdapter
    private val photoExecutor = Executors.newFixedThreadPool(2)
    private val photoCache = LruCache<Long, Bitmap>(128)
    private val missingPhotos = HashSet<Long>()
    private val initialAvatarCache = LruCache<String, Bitmap>(128)

    override fun onDestroy() {
        super.onDestroy()
        photoExecutor.shutdownNow()
    }

    private var selectableItemBgResId: Int = 0
    private var selectedRowColor: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.limited_contact_picker_activity)

        val attrs = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        selectableItemBgResId = attrs.getResourceId(0, 0)
        attrs.recycle()
        selectedRowColor =
            MaterialColors.getColor(
                this,
                com.google.android.material.R.attr.colorSecondaryContainer,
                0x246750A4,
            )

        targetPackageName = intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME) ?: ""
        grantType =
            intent.getIntExtra(
                LimitedContactAccessHelper.EXTRA_GRANT_TYPE,
                LimitedContactAccessHelper.GRANT_TYPE_CONTACT,
            )
        if (targetPackageName.isEmpty()) {
            finish()
            return
        }

        toolbar = findViewById(R.id.picker_toolbar)
        recyclerView = findViewById(R.id.picker_recycler_view)
        emptyView = findViewById(R.id.picker_empty_view)
        selectButton = findViewById(R.id.picker_select_button)

        setSupportActionBar(toolbar)
        toolbar.setNavigationOnClickListener {
            if (selectionMode) {
                exitSelectionMode()
            } else {
                finish()
            }
        }

        adapter = PickerAdapter()
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter
        recyclerView.addOnItemTouchListener(DragSelectTouchListener())

        selectButton.setOnClickListener { confirmMultiSelection() }

        loadItems()
        updateToolbar()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.limited_contact_picker_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_select_all)?.isVisible = selectionMode && items.isNotEmpty()
        menu.findItem(R.id.action_deselect_all)?.isVisible = selectionMode && selectedIds.isNotEmpty()
        menu.findItem(R.id.action_sort_by)?.isVisible = items.isNotEmpty()
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_select_all -> {
                items.forEach { selectedIds.add(it.targetId) }
                adapter.notifyDataSetChanged()
                updateToolbar()
                true
            }
            R.id.action_deselect_all -> {
                selectedIds.clear()
                adapter.notifyDataSetChanged()
                updateToolbar()
                true
            }
            R.id.action_sort_by -> {
                showSortBottomSheet()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun loadItems() {
        items.clear()
        items.addAll(LimitedContactAccessHelper.listPickerItems(this, grantType))
        applySort()
        emptyView.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        recyclerView.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        adapter.notifyDataSetChanged()
        invalidateOptionsMenu()
    }

    private fun applySort() {
        when (sortMode) {
            SortMode.NAME_ASC -> items.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
            SortMode.NAME_DESC ->
                items.sortWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.label })
            SortMode.PHONE_FIRST ->
                items.sortWith(
                    compareBy<ContactGrantItem> { if (it.dataKind == "phone") 0 else 1 }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
                )
            SortMode.EMAIL_FIRST ->
                items.sortWith(
                    compareBy<ContactGrantItem> { if (it.dataKind == "email") 0 else 1 }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
                )
        }
    }

    private fun showSortBottomSheet() {
        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.limited_contact_sort_sheet, null)
        val radioGroup = view.findViewById<RadioGroup>(R.id.sort_radio_group)
        val phoneFirst = view.findViewById<RadioButton>(R.id.sort_phone_first)
        val emailFirst = view.findViewById<RadioButton>(R.id.sort_email_first)

        if (grantType == LimitedContactAccessHelper.GRANT_TYPE_DATA) {
            phoneFirst.visibility = View.VISIBLE
            emailFirst.visibility = View.VISIBLE
        }

        val checkedId =
            when (sortMode) {
                SortMode.NAME_ASC -> R.id.sort_name_asc
                SortMode.NAME_DESC -> R.id.sort_name_desc
                SortMode.PHONE_FIRST -> R.id.sort_phone_first
                SortMode.EMAIL_FIRST -> R.id.sort_email_first
            }
        radioGroup.check(checkedId)

        radioGroup.setOnCheckedChangeListener { _, id ->
            sortMode =
                when (id) {
                    R.id.sort_name_desc -> SortMode.NAME_DESC
                    R.id.sort_phone_first -> SortMode.PHONE_FIRST
                    R.id.sort_email_first -> SortMode.EMAIL_FIRST
                    else -> SortMode.NAME_ASC
                }
            applySort()
            adapter.notifyDataSetChanged()
            dialog.dismiss()
        }

        dialog.setContentView(view)
        dialog.show()
    }

    private fun enterSelectionMode(position: Int) {
        if (position !in items.indices) return
        selectionMode = true
        dragSelecting = true
        dragAnchorPosition = position
        dragLastPosition = position
        selectedIds.add(items[position].targetId)
        adapter.notifyDataSetChanged()
        updateToolbar()
    }

    private fun exitSelectionMode() {
        selectionMode = false
        dragSelecting = false
        dragAnchorPosition = RecyclerView.NO_POSITION
        dragLastPosition = RecyclerView.NO_POSITION
        selectedIds.clear()
        adapter.notifyDataSetChanged()
        updateToolbar()
    }

    private fun toggleSelection(position: Int) {
        if (position !in items.indices) return
        val id = items[position].targetId
        if (!selectedIds.add(id)) {
            selectedIds.remove(id)
        }
        adapter.notifyItemChanged(position)
        updateToolbar()
    }

    private fun selectRange(startPos: Int, endPos: Int) {
        val from = minOf(startPos, endPos).coerceAtLeast(0)
        val to = maxOf(startPos, endPos).coerceAtMost(items.lastIndex)
        for (pos in from..to) {
            selectedIds.add(items[pos].targetId)
        }
        adapter.notifyItemRangeChanged(from, to - from + 1)
        updateToolbar()
    }

    private fun updateToolbar() {
        if (selectionMode) {
            supportActionBar?.setDisplayHomeAsUpEnabled(true)
            toolbar.setNavigationIcon(android.R.drawable.ic_menu_close_clear_cancel)
            toolbar.title = getString(R.string.limited_contact_picker_selected_count, selectedIds.size)
            selectButton.visibility = if (selectedIds.isNotEmpty()) View.VISIBLE else View.GONE
        } else {
            toolbar.navigationIcon = null
            supportActionBar?.setDisplayHomeAsUpEnabled(true)
            toolbar.title =
                getString(
                    when (grantType) {
                        LimitedContactAccessHelper.GRANT_TYPE_GROUP ->
                            R.string.limited_contact_picker_title_groups
                        LimitedContactAccessHelper.GRANT_TYPE_DATA ->
                            R.string.limited_contact_picker_title_data
                        else -> R.string.limited_contact_picker_title_contacts
                    }
                )
            selectButton.visibility = View.GONE
        }
        invalidateOptionsMenu()
    }

    private fun confirmSingleSelection(item: ContactGrantItem) {
        LimitedContactAccessHelper.addGrants(this, targetPackageName, grantType, listOf(item))
        setResult(RESULT_OK)
        finish()
    }

    private fun confirmMultiSelection() {
        val chosen = items.filter { it.targetId in selectedIds }
        if (chosen.isNotEmpty()) {
            LimitedContactAccessHelper.addGrants(this, targetPackageName, grantType, chosen)
            setResult(RESULT_OK)
        }
        finish()
    }

    private inner class DragSelectTouchListener : RecyclerView.OnItemTouchListener {
        override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
            if (!dragSelecting) return false
            handleDragEvent(rv, e)
            return e.actionMasked == MotionEvent.ACTION_MOVE
        }

        override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
            handleDragEvent(rv, e)
        }

        override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {}

        private fun handleDragEvent(rv: RecyclerView, e: MotionEvent) {
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val child = rv.findChildViewUnder(e.x, e.y) ?: return
                    val pos = rv.getChildAdapterPosition(child)
                    if (pos != RecyclerView.NO_POSITION && pos != dragLastPosition) {
                        dragLastPosition = pos
                        selectRange(dragAnchorPosition, pos)
                    }
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    dragSelecting = false
                    dragAnchorPosition = RecyclerView.NO_POSITION
                    dragLastPosition = RecyclerView.NO_POSITION
                }
            }
        }
    }

    private inner class PickerAdapter : RecyclerView.Adapter<PickerAdapter.ViewHolder>() {

        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val avatar: ImageView = view.findViewById(R.id.picker_item_avatar)
            val checkbox: CheckBox = view.findViewById(R.id.picker_item_checkbox)
            val title: TextView = view.findViewById(R.id.picker_item_title)
            val subtitle: TextView = view.findViewById(R.id.picker_item_subtitle)
            var boundContactId: Long = -1L
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view =
                LayoutInflater.from(parent.context)
                    .inflate(R.layout.limited_contact_picker_item, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            val primaryText =
                item.label.ifBlank {
                    item.sublabel.ifBlank { getString(R.string.limited_contact_no_name) }
                }
            holder.title.text = primaryText
            if (item.sublabel.isNotEmpty() && item.sublabel != primaryText) {
                holder.subtitle.text = item.sublabel
                holder.subtitle.visibility = View.VISIBLE
            } else {
                holder.subtitle.visibility = View.GONE
            }

            val isSelected = item.targetId in selectedIds
            if (selectionMode) {
                holder.avatar.visibility = View.GONE
                holder.checkbox.visibility = View.VISIBLE
                holder.checkbox.isChecked = isSelected
            } else {
                holder.checkbox.visibility = View.GONE
                holder.avatar.visibility = View.VISIBLE
                bindAvatar(holder, item)
            }

            if (selectionMode && isSelected) {
                holder.itemView.setBackgroundColor(selectedRowColor)
            } else {
                holder.itemView.setBackgroundResource(selectableItemBgResId)
            }

            holder.itemView.setOnClickListener {
                val adapterPos = holder.bindingAdapterPosition
                if (adapterPos == RecyclerView.NO_POSITION) return@setOnClickListener
                if (selectionMode) {
                    toggleSelection(adapterPos)
                } else {
                    confirmSingleSelection(items[adapterPos])
                }
            }

            holder.itemView.setOnLongClickListener {
                val adapterPos = holder.bindingAdapterPosition
                if (adapterPos == RecyclerView.NO_POSITION) return@setOnLongClickListener false
                if (!selectionMode) {
                    enterSelectionMode(adapterPos)
                } else {
                    dragSelecting = true
                    dragAnchorPosition = adapterPos
                    dragLastPosition = adapterPos
                    toggleSelection(adapterPos)
                }
                true
            }
        }

        private fun bindAvatar(holder: ViewHolder, item: ContactGrantItem) {
            val contactId = item.contactId
            holder.boundContactId = contactId

            val cachedPhoto = if (contactId >= 0) photoCache.get(contactId) else null
            if (cachedPhoto != null) {
                holder.avatar.setImageBitmap(cachedPhoto)
                return
            }

            holder.avatar.setImageBitmap(getOrCreateInitialAvatar(item.label))

            if (contactId < 0 || contactId in missingPhotos) {
                return
            }

            photoExecutor.execute {
                val bytes =
                    LimitedContactAccessHelper.getContactPhotoBytes(
                        this@LimitedContactPickerActivity,
                        contactId,
                    )
                val decoded =
                    if (bytes != null) {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let {
                            toCircularBitmap(it)
                        }
                    } else {
                        null
                    }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (decoded != null) {
                        photoCache.put(contactId, decoded)
                        if (holder.boundContactId == contactId && !selectionMode) {
                            holder.avatar.setImageBitmap(decoded)
                        }
                    } else {
                        missingPhotos.add(contactId)
                    }
                }
            }
        }

        override fun getItemCount(): Int = items.size
    }

    private fun getOrCreateInitialAvatar(label: String): Bitmap {
        val trimmed = label.trim()
        val initial = trimmed.firstOrNull { it.isLetter() }?.uppercaseChar()?.toString()
        val isNightMode =
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        val palette = if (isNightMode) AVATAR_COLORS_DARK else AVATAR_COLORS_LIGHT
        val colorPair = palette[abs(trimmed.hashCode()) % palette.size]
        val bgColor = colorPair.first
        val fgColor = colorPair.second
        val cacheKey = "${initial ?: "PERSON"}:$bgColor:$fgColor"
        initialAvatarCache.get(cacheKey)?.let { return it }

        val sizePx = (40 * resources.displayMetrics.density).toInt().coerceAtLeast(40)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = bgColor }
        if (initial != null) {
            canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f, bgPaint)
            val fgPaint =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = fgColor
                    textSize = sizePx * 0.48f
                    textAlign = Paint.Align.CENTER
                }
            val bounds = Rect()
            fgPaint.getTextBounds(initial, 0, initial.length, bounds)
            canvas.drawText(initial, sizePx / 2f, sizePx / 2f - bounds.exactCenterY(), fgPaint)
        } else {
            canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f - 1f, bgPaint)
            val icon =
                AppCompatResources.getDrawable(this, R.drawable.ic_limited_contact_account_circle)
                    ?.mutate()
            if (icon != null) {
                icon.setTint(fgColor)
                icon.setBounds(0, 0, sizePx, sizePx)
                icon.draw(canvas)
            }
        }

        initialAvatarCache.put(cacheKey, bitmap)
        return bitmap
    }

    private fun toCircularBitmap(source: Bitmap): Bitmap {
        val size = minOf(source.width, source.height)
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val radius = size / 2f
        canvas.drawCircle(radius, radius, radius, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val left = (source.width - size) / 2
        val top = (source.height - size) / 2
        canvas.drawBitmap(source, Rect(left, top, left + size, top + size), Rect(0, 0, size, size), paint)
        return output
    }

    companion object {
        private val AVATAR_COLORS_LIGHT =
            arrayOf(
                0xFFF8A5D8.toInt() to 0xFF690049.toInt(),
                0xFFF6A599.toInt() to 0xFF601410.toInt(),
                0xFFD7B4F8.toInt() to 0xFF3F1B6B.toInt(),
                0xFF81D88A.toInt() to 0xFF0B4619.toInt(),
                0xFFF9BD0A.toInt() to 0xFF543900.toInt(),
                0xFF78D0EC.toInt() to 0xFF003B4F.toInt(),
            )

        private val AVATAR_COLORS_DARK =
            arrayOf(
                0xFF8C0055.toInt() to 0xFFFFD8EC.toInt(),
                0xFF8C1D18.toInt() to 0xFFFFDAD6.toInt(),
                0xFF5329A8.toInt() to 0xFFEADDFF.toInt(),
                0xFF0D5B26.toInt() to 0xFFB7F3BF.toInt(),
                0xFF784900.toInt() to 0xFFFFDEA6.toInt(),
                0xFF005265.toInt() to 0xFFB8EAFF.toInt(),
            )
    }
}
