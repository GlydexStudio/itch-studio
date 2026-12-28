package com.glydexstudio.itchstudio.ui

import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.glydexstudio.itchstudio.data.BuildItem
import com.glydexstudio.itchstudio.databinding.ItemBuildBinding

/** Human name for a platform key. The key doubles as the default Butler channel name. */
fun platformLabel(key: String): String = when (key) {
    "windows" -> "Windows"
    "linux" -> "Linux"
    "osx" -> "macOS"
    "android" -> "Android"
    "html5" -> "Web"
    else -> "Other"
}

private object BuildDiff : DiffUtil.ItemCallback<BuildItem>() {
    override fun areItemsTheSame(oldItem: BuildItem, newItem: BuildItem): Boolean = oldItem.id == newItem.id
    override fun areContentsTheSame(oldItem: BuildItem, newItem: BuildItem): Boolean = oldItem == newItem
}

/** Builds are sorted by project, then platform, by the query, so each project's builds sit together. */
class BuildAdapter(private val onClick: (BuildItem) -> Unit) :
    ListAdapter<BuildItem, BuildAdapter.Holder>(BuildDiff) {

    class Holder(val binding: ItemBuildBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemBuildBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val build = getItem(position)
        val b = holder.binding
        b.buildProject.text = build.projectTitle ?: "No project linked"
        b.buildName.text = build.displayName
        b.buildPlatform.text = platformLabel(build.platform)
        b.buildMeta.text =
            "Version ${build.versionLabel}, ${Formatter.formatShortFileSize(b.root.context, build.sizeBytes)}"
        b.root.setOnClickListener { onClick(build) }
    }
}
