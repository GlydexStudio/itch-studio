package com.glydexstudio.itchstudio.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.Formatter
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.glydexstudio.itchstudio.butler.Butler
import com.glydexstudio.itchstudio.butler.UploadRequest
import com.glydexstudio.itchstudio.butler.UploadRunner
import com.glydexstudio.itchstudio.butler.UploadState
import com.glydexstudio.itchstudio.data.BuildFiles
import com.glydexstudio.itchstudio.data.BuildItem
import com.glydexstudio.itchstudio.data.CredentialStore
import com.glydexstudio.itchstudio.data.Project
import com.glydexstudio.itchstudio.data.ProjectTarget
import com.glydexstudio.itchstudio.data.UploadRecord
import com.glydexstudio.itchstudio.data.WorkspaceStore
import com.glydexstudio.itchstudio.databinding.ActivityBuildDetailBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One build: its details, the upload form, live progress, and its upload history.
 * Before an upload, Butler's own status report for the channel is shown, and the upload only
 * starts after you confirm it replaces the channel's current build.
 */
class BuildDetailActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_BUILD_ID = "build_id"
        private val CHANNEL_NAME = Regex("^[a-z0-9_-]{1,40}$")

        fun createIntent(context: Context, buildId: Long): Intent =
            Intent(context, BuildDetailActivity::class.java).putExtra(EXTRA_BUILD_ID, buildId)

        private fun historyText(history: List<UploadRecord>): String =
            if (history.isEmpty()) {
                "No uploads from this build yet."
            } else {
                history.joinToString("\n\n") { u ->
                    "${relativeTime(u.startedAt)}: ${statusLabel(u.status)}\n" +
                        "Channel ${u.channel}, version ${u.userVersion}\n" +
                        (u.message ?: "")
                }
            }

        private fun statusLabel(status: String): String = when (status) {
            "succeeded" -> "Succeeded"
            "failed" -> "Failed"
            "cancelled" -> "Stopped"
            "interrupted" -> "Interrupted"
            "running" -> "Running"
            else -> status
        }
    }

    private lateinit var binding: ActivityBuildDetailBinding
    private lateinit var store: WorkspaceStore
    private var buildId = -1L
    private var build: BuildItem? = null
    private var projects: List<Project> = emptyList()
    private var chosenProject: Project? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBuildDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        store = WorkspaceStore.get(this)

        buildId = intent.getLongExtra(EXTRA_BUILD_ID, -1L)
        if (buildId < 0) {
            toast("No build was selected.")
            finish()
            return
        }

        binding.uploadProject.setOnItemClickListener { _, _, position, _ ->
            chosenProject = projects.getOrNull(position)
        }
        binding.uploadButton.setOnClickListener { onUploadClicked() }
        binding.cancelButton.setOnClickListener { confirmCancel() }
        binding.removeButton.setOnClickListener { confirmRemove() }

        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                UploadRunner.state.collect { renderUpload(it) }
            }
        }
        loadBuild()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun loadBuild() {
        lifecycleScope.launch {
            try {
                val (found, projectList, history) = withContext(Dispatchers.IO) {
                    Triple(store.getBuild(buildId), store.listProjects(), store.listUploads(buildId))
                }
                val item = found
                if (item == null) {
                    toast("This build no longer exists.")
                    finish()
                    return@launch
                }
                build = item
                projects = projectList
                chosenProject = projectList.firstOrNull { it.id == item.projectId } ?: projectList.firstOrNull()
                render(item, history)
            } catch (e: Exception) {
                binding.uploadStatus.text = "Could not read this build: ${e.message ?: "database error"}"
            }
        }
    }

    private fun render(item: BuildItem, history: List<UploadRecord>) {
        supportActionBar?.title = item.displayName
        binding.buildSummary.text = listOf(
            "Platform: ${platformLabel(item.platform)}",
            "Version label: ${item.versionLabel}",
            "Size: ${Formatter.formatShortFileSize(this, item.sizeBytes)}",
            "Linked project: ${item.projectTitle ?: "none"}"
        ).joinToString("\n")

        binding.uploadProject.setSimpleItems(projects.map { it.title }.toTypedArray())
        chosenProject?.let { binding.uploadProject.setText(it.title, false) }
        binding.channelInput.setText(item.platform)
        binding.userVersionInput.setText(item.versionLabel)
        binding.historyText.text = historyText(history)
        showButlerNotice()
        renderUpload(UploadRunner.state.value)
    }

    private fun showButlerNotice() {
        val ready = Butler.binary(this) != null
        binding.butlerNotice.text = if (ready) {
            "Uploads use Butler from this build."
        } else {
            "This build does not include Butler, so uploads are unavailable."
        }
    }

    private fun refreshHistory() {
        lifecycleScope.launch {
            val history = try {
                withContext(Dispatchers.IO) { store.listUploads(buildId) }
            } catch (e: Exception) {
                emptyList<UploadRecord>()
            }
            binding.historyText.text = historyText(history)
        }
    }

    private fun renderUpload(state: UploadState) {
        val b = binding
        val ready = Butler.binary(this) != null
        when (state) {
            UploadState.Idle -> {
                b.uploadProgress.visibility = View.GONE
                b.cancelButton.visibility = View.GONE
                b.uploadStatus.text = ""
                b.uploadButton.isEnabled = ready
            }
            is UploadState.Running -> {
                b.uploadProgress.visibility = View.VISIBLE
                b.cancelButton.visibility = View.VISIBLE
                b.uploadProgress.isIndeterminate = state.percent == null
                state.percent?.let { b.uploadProgress.progress = it.toInt() }
                b.uploadStatus.text = state.line
                b.uploadButton.isEnabled = false
            }
            is UploadState.Finished -> {
                b.uploadProgress.visibility = View.GONE
                b.cancelButton.visibility = View.GONE
                val prefix = when {
                    state.succeeded -> "Upload finished. "
                    state.cancelled -> "Upload stopped. "
                    else -> "Upload failed. "
                }
                b.uploadStatus.text = prefix + state.message
                b.uploadButton.isEnabled = ready
                refreshHistory()
            }
        }
    }

    private fun onUploadClicked() {
        val item = build ?: return
        val project = chosenProject
        if (project == null) {
            toast("Choose a project first.")
            return
        }
        val target = ProjectTarget.of(project)
        if (target == null) {
            toast("This project's address is not an itch.io address, so Butler cannot target it.")
            return
        }
        val channel = binding.channelInput.text?.toString()?.trim().orEmpty()
        if (!CHANNEL_NAME.matches(channel)) {
            toast("Channel names use lowercase letters, numbers, hyphens, and underscores.")
            return
        }
        val version = binding.userVersionInput.text?.toString()?.trim().orEmpty()
        if (version.isEmpty()) {
            toast("Enter the version to show on itch.io.")
            return
        }
        if (!CredentialStore.hasKey(this)) {
            toast("Add an API key in Settings first.")
            return
        }
        if (Butler.binary(this) == null) {
            toast("This build does not include Butler.")
            return
        }
        if (UploadRunner.isRunning()) {
            toast("Another upload is still running.")
            return
        }
        confirmUpload(item, target, channel, version)
    }

    /** Reads the channel's current state from Butler first, so the confirmation shows what will be replaced. */
    private fun confirmUpload(item: BuildItem, target: String, channel: String, version: String) {
        val app = applicationContext
        toast("Checking the channel on itch.io…")
        lifecycleScope.launch {
            val channelReport = withContext(Dispatchers.IO) {
                try {
                    val key = CredentialStore.load(app) ?: throw IllegalStateException("No API key is saved.")
                    Butler.status(app, key, "$target:$channel")
                } catch (e: Exception) {
                    "Butler could not read this channel (${e.message ?: "unknown error"})."
                }
            }
            MaterialAlertDialogBuilder(this@BuildDetailActivity)
                .setTitle("Replace the build on $channel?")
                .setMessage(
                    "Target: $target:$channel\n" +
                        "Version: $version\n" +
                        "Build: ${item.displayName}\n\n" +
                        "Current channel, as Butler reports it:\n$channelReport\n\n" +
                        "Uploading replaces the channel's current build on itch.io."
                )
                .setPositiveButton("Upload") { _, _ ->
                    val started = UploadRunner.start(
                        app,
                        UploadRequest(item.id, item.displayName, item.pushPath, target, channel, version)
                    )
                    if (!started) toast("Another upload is still running.")
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun confirmCancel() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Stop this upload?")
            .setMessage("Stopping can leave the channel partly updated. Check it on itch.io afterwards.")
            .setPositiveButton("Stop upload") { _, _ -> UploadRunner.cancel() }
            .setNegativeButton("Keep uploading", null)
            .show()
    }

    private fun confirmRemove() {
        val item = build ?: return
        if (UploadRunner.isRunning()) {
            toast("Wait for the running upload to finish before removing a build.")
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Remove this build?")
            .setMessage("Its files are deleted from this phone. Upload history is kept. This cannot be undone.")
            .setPositiveButton("Remove") { _, _ ->
                val app = applicationContext
                lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) { BuildFiles.removeBuild(app, item) }
                        toast("Build removed.")
                        finish()
                    } catch (e: Exception) {
                        toast("Could not remove: ${e.message ?: "unknown error"}")
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
