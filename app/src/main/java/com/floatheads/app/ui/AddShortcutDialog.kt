package com.floatheads.app.ui

import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import com.floatheads.app.data.BubbleItem
import com.floatheads.app.data.BubbleType
import com.floatheads.app.data.PresetShortcuts
import com.floatheads.app.databinding.DialogAddShortcutBinding
import com.floatheads.app.util.UiUtils
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object AddShortcutDialog {

    fun show(
        context: Context,
        existing: BubbleItem? = null,
        onSave: (BubbleItem) -> Unit
    ) {
        val binding = DialogAddShortcutBinding.inflate(LayoutInflater.from(context))
        var selectedColor = existing?.colorHex ?: PresetShortcuts.accentPalette.first()

        if (existing != null) {
            binding.inputName.setText(existing.title)
            binding.inputUrl.setText(existing.url)
            binding.inputBadge.setText(existing.badgeText)
        }

        val swatches = mutableListOf<Pair<String, View>>()
        fun updateSelection() {
            swatches.forEach { (hex, view) ->
                val isSelected = hex.equals(selectedColor, ignoreCase = true)
                view.background = UiUtils.createCircleDrawable(
                    colorInt = UiUtils.parseColorSafe(hex),
                    strokeColor = if (isSelected) Color.WHITE else Color.TRANSPARENT,
                    strokeWidthPx = UiUtils.dpToPx(context, if (isSelected) 3 else 0)
                )
                view.scaleX = if (isSelected) 1.1f else 0.92f
                view.scaleY = if (isSelected) 1.1f else 0.92f
            }
        }

        PresetShortcuts.accentPalette.forEach { hex ->
            val dot = View(context).apply {
                setOnClickListener {
                    selectedColor = hex
                    updateSelection()
                }
            }
            val size = UiUtils.dpToPx(context, 36)
            binding.colorRow.addView(
                dot,
                LinearLayout.LayoutParams(size, size).apply {
                    rightMargin = UiUtils.dpToPx(context, 10)
                }
            )
            swatches.add(hex to dot)
        }
        updateSelection()

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(if (existing == null) "New Floating Shortcut" else "Edit Shortcut")
            .setView(binding.root)
            .setNegativeButton("Cancel", null)
            .setPositiveButton(if (existing == null) "Add" else "Save", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = binding.inputName.text?.toString()?.trim().orEmpty()
                val rawUrl = binding.inputUrl.text?.toString()?.trim().orEmpty()
                val badge = binding.inputBadge.text?.toString()?.trim().orEmpty()

                if (name.isEmpty()) {
                    Toast.makeText(context, "Enter a shortcut name", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (!UiUtils.isValidHttpUrl(rawUrl)) {
                    Toast.makeText(context, "Enter a valid website URL", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }

                val saved = (existing ?: BubbleItem(
                    title = name,
                    type = BubbleType.WEB
                )).copy(
                    title = name,
                    type = BubbleType.WEB,
                    url = UiUtils.normalizeUrl(rawUrl),
                    badgeText = badge,
                    colorHex = selectedColor,
                    enabled = true
                )
                onSave(saved)
                dialog.dismiss()
            }
        }

        dialog.show()
    }
}
