package com.glydexstudio.itchstudio.ui

import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.glydexstudio.itchstudio.data.Note
import com.glydexstudio.itchstudio.databinding.ItemNoteBinding

private object NoteDiff : DiffUtil.ItemCallback<Note>() {
    override fun areItemsTheSame(oldItem: Note, newItem: Note): Boolean = oldItem.id == newItem.id
    override fun areContentsTheSame(oldItem: Note, newItem: Note): Boolean = oldItem == newItem
}

class NotesAdapter(private val onClick: (Note) -> Unit) :
    ListAdapter<Note, NotesAdapter.Holder>(NoteDiff) {

    class Holder(val binding: ItemNoteBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemNoteBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val note = getItem(position)
        holder.binding.noteTitle.text = note.title.ifBlank { "Untitled" }
        holder.binding.notePreview.text =
            note.body.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: "No text yet"
        holder.binding.noteDate.text = DateUtils.getRelativeTimeSpanString(
            note.updatedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS
        )
        holder.itemView.setOnClickListener { onClick(note) }
    }
}
