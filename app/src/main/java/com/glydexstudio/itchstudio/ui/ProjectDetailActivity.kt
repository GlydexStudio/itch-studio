package com.glydexstudio.itchstudio.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.glydexstudio.itchstudio.data.CredentialStore
import com.glydexstudio.itchstudio.data.Project
import com.glydexstudio.itchstudio.data.ProjectSync
import com.glydexstudio.itchstudio.data.WorkspaceStore
import com.glydexstudio.itchstudio.databinding.ActivityProjectDetailBinding
import com.glydexstudio.itchstudio.image.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * One project from the local cache. Refresh pulls the whole project list from itch.io.
 * The theme editor and page actions open the real itch.io page inside the app.
 */
class ProjectDetailActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PROJECT_ID = "project_id"

        fun createIntent(context: Context, projectId: Long): Intent =
            Intent(context, ProjectDetailActivity::class.java).putExtra(EXTRA_PROJECT_ID, projectId)
    }

    private lateinit var binding: ActivityProjectDetailBinding
    private lateinit var store: WorkspaceStore
    private var projectId = -1L
    private var projectUrl: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityProjectDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        store = WorkspaceStore.get(this)

        projectId = intent.getLongExtra(EXTRA_PROJECT_ID, -1L)
        if (projectId < 0) {
            toast("No project was selected.")
            finish()
            return
        }

        binding.openButton.setOnClickListener { openOnItch() }
        binding.editorButton.setOnClickListener { openThemeEditor() }
        binding.devlogButton.setOnClickListener {
            startActivity(DevlogEditActivity.createIntent(this, null, projectId))
        }
        binding.refreshButton.setOnClickListener { refreshFromItch() }
        loadFromCache()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun loadFromCache() {
        lifecycleScope.launch {
            try {
                val project = withContext(Dispatchers.IO) { store.getProject(projectId) }
                if (project == null) {
                    binding.detailStatus.text =
                        "This project is not in the saved list. Sync from the Projects tab."
                    binding.openButton.isEnabled = false
                    binding.editorButton.isEnabled = false
                    return@launch
                }
                showProject(project)
            } catch (e: Exception) {
                binding.detailStatus.text = "Could not read saved data: ${e.message ?: "database error"}"
            }
        }
    }

    private fun showProject(p: Project) {
        supportActionBar?.title = p.title
        binding.projectTitle.text = p.title
        binding.projectStatus.text = if (p.published) "Published on itch.io" else "Not published on itch.io"
        binding.projectShortText.text = p.shortText ?: "No short description on itch.io."
        ImageLoader.into(binding.cover, p.coverUrl, 720)

        binding.statsText.text = listOf(
            "Views: ${formatCount(p.viewsCount)}",
            "Downloads: ${formatCount(p.downloadsCount)}",
            "Purchases: ${formatCount(p.purchasesCount)}",
            "Earnings: ${p.earnings ?: "not reported"}"
        ).joinToString("\n")

        binding.detailsText.text = listOf(
            "Type: ${p.classification ?: p.projectType ?: "not reported"}",
            "Platforms: ${p.platforms ?: "not reported"}",
            "Created: ${p.createdAt?.let { formatDate(it) } ?: "not reported"}",
            "Published: ${p.publishedAt?.let { formatDate(it) } ?: "not reported"}"
        ).joinToString("\n")

        projectUrl = p.url.takeIf { it.isNotBlank() }
        binding.openButton.isEnabled = projectUrl != null
        binding.editorButton.isEnabled = projectUrl != null
        binding.detailStatus.text = "Showing saved data. Refresh to update from itch.io."
    }

    private fun openThemeEditor() {
        val url = projectUrl ?: return
        startActivity(
            ItchPageActivity.createIntent(
                this,
                url,
                "Theme editor",
                "Use Open Edit Theme above the page. It opens itch.io's own editor when this account " +
                    "is allowed to edit the project. Save inside itch.io; this app does not save for you."
            )
        )
    }

    private fun refreshFromItch() {
        val context = this
        if (!CredentialStore.hasKey(context)) {
            binding.detailStatus.text = "Add an API key in Settings to refresh."
            return
        }
        binding.refreshButton.isEnabled = false
        binding.detailStatus.text = "Refreshing from itch.io…"
        lifecycleScope.launch {
            val message = withContext(Dispatchers.IO) { ProjectSync.runForMessage(context) }
            binding.refreshButton.isEnabled = true
            loadFromCache()
            binding.detailStatus.text = message
        }
    }

    private fun openOnItch() {
        val url = projectUrl ?: return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            toast("No app on this phone can open that link.")
        }
    }

    private fun formatDate(millis: Long): String =
        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
