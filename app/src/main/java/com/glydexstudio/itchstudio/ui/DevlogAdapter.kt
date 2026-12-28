package com.glydexstudio.itchstudio.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.glydexstudio.itchstudio.R
import com.glydexstudio.itchstudio.data.DevlogDraft
import com.glydexstudio.itchstudio.databinding.ItemDevlogBinding

private object DevlogDiff : DiffUtil.ItemCallback<DevlogDraft>() {
    override fun areItemsTheSame(oldItem: DevlogDraft, newItem: DevlogDraft): Boolean = oldItem.id == newItem.id
    override fun areContentsTheSame(oldItem: DevlogDraft, newItem: DevlogDraft): Boolean = oldItem == newItem
}

class DevlogAdapter(private val onClick: (DevlogDraft) -> Unit) :
    ListAdapter<DevlogDraft, DevlogAdapter.Holder>(DevlogDiff) {

    class Holder(val binding: ItemDevlogBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemDevlogBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val draft = getItem(position)
        val b = holder.binding
        b.devlogTitle.text = draft.title.ifBlank { "Untitled" }
        b.devlogProject.text = draft.projectTitle?.let { "For $it" } ?: "Not linked to a project"
        b.devlogStatus.text = if (draft.isPosted) "Posted on itch.io (marked by you)" else "Draft"
        b.devlogStatus.setTextColor(
            ContextCompat.getColor(
                b.root.context,
                if (draft.isPosted) R.color.violet else R.color.text_secondary
            )
        )
        b.devlogUpdated.text = "Updated ${relativeTime(draft.updatedAt)}"
        b.root.setOnClickListener { onClick(draft) }
    }
}
