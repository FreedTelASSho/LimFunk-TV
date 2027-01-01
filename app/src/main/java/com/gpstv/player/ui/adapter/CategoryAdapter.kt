package com.gpstv.player.ui.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.gpstv.player.data.model.Category
import com.gpstv.player.databinding.ItemCategoryBinding

class CategoryAdapter(
    private val onCategorySelected: (Category) -> Unit
) : RecyclerView.Adapter<CategoryAdapter.ViewHolder>() {

    private var items: List<Category> = emptyList()
    private var selectedCategoryId: String = Category.ID_ALL

    fun submitList(newItems: List<Category>, selectedId: String) {
        items = newItems
        selectedCategoryId = selectedId
        notifyDataSetChanged()
    }

    fun setSelected(categoryId: String) {
        if (selectedCategoryId == categoryId) return
        val oldIndex = items.indexOfFirst { it.id == selectedCategoryId }
        val newIndex = items.indexOfFirst { it.id == categoryId }
        selectedCategoryId = categoryId
        if (oldIndex >= 0) notifyItemChanged(oldIndex)
        if (newIndex >= 0) notifyItemChanged(newIndex)
    }

    fun getSelectedIndex(): Int = items.indexOfFirst { it.id == selectedCategoryId }.coerceAtLeast(0)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemCategoryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position], items[position].id == selectedCategoryId)
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(
        private val binding: ItemCategoryBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: Category, isSelected: Boolean) {
            binding.tvCategoryTitle.text = item.title
            binding.tvCategoryCount.text = item.count.toString()
            binding.root.isSelected = isSelected
            binding.root.setOnClickListener {
                setSelected(item.id)
                onCategorySelected(item)
            }
        }
    }
}
