package com.glydexstudio.itchstudio.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.glydexstudio.itchstudio.R
import com.glydexstudio.itchstudio.data.Project
import com.glydexstudio.itchstudio.databinding.ItemProjectBinding
import com.glydexstudio.itchstudio.image.ImageLoader

private object ProjectDiff : DiffUtil.ItemCallback<Project>() {
    override fun areItemsTheSame(oldItem: Project, newItem: Project): Boolean = oldItem.id == newItem.id
    override fun areContentsTheSame(oldItem: Project, newItem: Project): Boolean = oldItem == newItem
}

class ProjectsAdapter(private val onClick: (Project) -> Unit) :
    ListAdapter<Project, ProjectsAdapter.Holder>(ProjectDiff) {

    class Holder(val binding: ItemProjectBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemProjectBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val project = getItem(position)
        val b = holder.binding
        val context = b.root.context

        b.projectTitle.text = project.title
        b.projectMeta.text = label(project)
        b.projectStatus.text = if (project.published) "Published" else "Unpublished"
        b.projectStatus.setTextColor(
            ContextCompat.getColor(
                context,
                if (project.published) R.color.violet else R.color.text_secondary
            )
        )
        b.projectStats.text =
            "Views ${formatCount(project.viewsCount)} · Downloads ${formatCount(project.downloadsCount)}"
        ImageLoader.into(b.cover, project.coverUrl, 320)
        b.root.setOnClickListener { onClick(project) }
    }

    private fun label(project: Project): String {
        val raw = project.classification ?: project.projectType ?: return "Project"
        return raw.replaceFirstChar { it.uppercase() }
    }
}
