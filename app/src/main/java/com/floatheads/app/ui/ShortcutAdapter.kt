package com.floatheads.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.recyclerview.widget.RecyclerView
import com.floatheads.app.data.BubbleItem
import com.floatheads.app.data.BubbleType
import com.floatheads.app.databinding.ItemShortcutBinding
import com.floatheads.app.util.UiUtils

class ShortcutAdapter(
    private val onLaunch: (BubbleItem) -> Unit,
    private val onToggleEnabled: (BubbleItem, Boolean) -> Unit,
    private val onEdit: (BubbleItem) -> Unit,
    private val onDelete: (BubbleItem) -> Unit
) : RecyclerView.Adapter<ShortcutAdapter.ViewHolder>() {

    private var items: List<BubbleItem> = emptyList()

    fun submitList(newItems: List<BubbleItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemShortcutBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(private val binding: ItemShortcutBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: BubbleItem) {
            val context = binding.root.context
            val accent = UiUtils.parseColorSafe(item.colorHex)
            binding.badgeCircle.background = UiUtils.createCircleDrawable(accent)
            binding.badgeCircle.text = item.displayBadge()
            binding.shortcutTitle.text = item.title
            binding.shortcutSubtitle.text = when (item.type) {
                BubbleType.WEB -> UiUtils.shortHost(item.url)
                BubbleType.NOTES -> "Built-in floating scratchpad"
                BubbleType.CALCULATOR -> "Built-in quick calculator"
            }

            binding.enableSwitch.setOnCheckedChangeListener(null)
            binding.enableSwitch.isChecked = item.enabled
            binding.enableSwitch.setOnCheckedChangeListener { _, isChecked ->
                onToggleEnabled(item, isChecked)
            }

            binding.root.setOnClickListener { onLaunch(item) }

            binding.moreButton.visibility = View.VISIBLE
            binding.moreButton.setOnClickListener { anchor ->
                val menu = PopupMenu(context, anchor)
                menu.menu.add(0, 1, 0, "Open in bubble")
                if (item.type == BubbleType.WEB) {
                    menu.menu.add(0, 2, 1, "Edit")
                }
                if (!item.isBuiltIn) {
                    menu.menu.add(0, 3, 2, "Delete")
                }
                menu.setOnMenuItemClickListener { chosen ->
                    when (chosen.itemId) {
                        1 -> onLaunch(item)
                        2 -> onEdit(item)
                        3 -> onDelete(item)
                    }
                    true
                }
                menu.show()
            }
        }
    }
}
