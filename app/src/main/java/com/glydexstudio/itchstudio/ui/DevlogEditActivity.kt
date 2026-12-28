package com.glydexstudio.itchstudio.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.glydexstudio.itchstudio.R
import com.glydexstudio.itchstudio.data.WorkspaceStore
import com.glydexstudio.itchstudio.databinding.ActivityDevlogEditBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Writes one devlog draft. Drafts save locally. itch.io has no API for writing devlogs, so
 * publishing means copying the title and text into itch.io's own editor. The app cannot see
 * whether you posted, so "Mark as posted" is your confirmation.
 */
class DevlogEditActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_DRAFT_ID = "draft_id"
        private const val EXTRA_PROJECT_ID = "project_id"
        private const val NONE = -1L
        private const val DASHBOARD_URL = "https://itch.io/dashboard"

        fun createIntent(context: Context, draftId: Long?, projectId: Long?): Intent =
            Intent(context, DevlogEditActivity::class.java)
                .putExtra(EXTRA_DRAFT_ID, draftId ?: NONE)
                .putExtra(EXTRA_PROJECT_ID, projectId ?: NONE)
    }

    private lateinit var binding: ActivityDevlogEditBinding
    private lateinit var store: WorkspaceStore
    private var draftId: Long? = null
    private var projectId: Long? = null
    private var projectTitle: String? = null
    private var posted = false
    private var loaded = false
    private var lastSavedTitle = ""
    private var lastSavedBody = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDevlogEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        store = WorkspaceStore.get(this)

        val rawDraft = intent.getLongExtra(EXTRA_DRAFT_ID, NONE)
        draftId = if (rawDraft == NONE) null else rawDraft
        val rawProject = intent.getLongExtra(EXTRA_PROJECT_ID, NONE)
        projectId = if (rawProject == NONE) null else rawProject

        binding.copyTitleButton.setOnClickListener { copy("title", binding.titleEdit) }
        binding.copyTextButton.setOnClickListener { copy("text", binding.bodyEdit) }
        binding.openItchButton.setOnClickListener { openItchDashboard() }
        binding.markPostedButton.setOnClickListener { confirmMarkPosted() }

        val existing = draftId
        if (existing == null) {
            supportActionBar?.title = "New devlog draft"
            loaded = true
            resolveProjectTitle()
        } else {
            loadDraft(existing)
        }
        updateButtons()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                attemptClose()
            }
        })
    }

    override fun onPause() {
        super.onPause()
        persist()
    }

    private fun loadDraft(id: Long) {
        lifecycleScope.launch {
            try {
                val draft = withContext(Dispatchers.IO) { store.getDevlog(id) }
                if (draft == null) {
                    toast("This draft no longer exists.")
                    finish()
                    return@launch
                }
                projectId = draft.projectId
                projectTitle = draft.projectTitle
                posted = draft.isPosted
                lastSavedTitle = draft.title
                lastSavedBody = draft.body
                binding.titleEdit.setText(draft.title)
                binding.bodyEdit.setText(draft.body)
                supportActionBar?.title = draft.title.ifBlank { "Untitled" }
                showProjectLabel()
                loaded = true
                updateButtons()
            } catch (e: Exception) {
                toast("Could not open this draft: ${e.message ?: "database error"}")
                finish()
            }
        }
    }

    private fun resolveProjectTitle() {
        val pid = projectId ?: run {
            showProjectLabel()
            return
        }
        lifecycleScope.launch {
            projectTitle = try {
                withContext(Dispatchers.IO) { store.getProject(pid)?.title }
            } catch (e: Exception) {
                null
            }
            showProjectLabel()
        }
    }

    private fun showProjectLabel() {
        binding.projectLabel.text = projectTitle?.let { "For project: $it" }
            ?: "Not linked to a project"
    }

    private fun updateButtons() {
        val saved = draftId != null
        binding.markPostedButton.isEnabled = saved && !posted
        binding.markPostedButton.text = if (posted) "Marked as posted" else "Mark as posted on itch.io"
        binding.postedNotice.visibility = if (posted) View.VISIBLE else View.GONE
    }

    /** Saves changed text to the database. Returns false if the write failed; the text stays on screen. */
    private fun persist(): Boolean {
        if (!loaded) return true
        val title = binding.titleEdit.text?.toString().orEmpty()
        val body = binding.bodyEdit.text?.toString().orEmpty()
        if (title == lastSavedTitle && body == lastSavedBody) return true
        if (draftId == null && title.isBlank() && body.isBlank()) return true
        return try {
            draftId = store.saveDevlog(draftId, projectId, title, body)
            lastSavedTitle = title
            lastSavedBody = body
            supportActionBar?.title = title.ifBlank { "Untitled" }
            updateButtons()
            true
        } catch (e: Exception) {
            toast("Could not save: ${e.message ?: "database error"}")
            false
        }
    }

    private fun attemptClose() {
        if (persist()) {
            finish()
        } else {
            MaterialAlertDialogBuilder(this)
                .setTitle("Draft not saved")
                .setMessage("The database rejected this draft. Keep editing, or discard the changes?")
                .setPositiveButton("Keep editing", null)
                .setNegativeButton("Discard") { _, _ -> finish() }
                .show()
        }
    }

    private fun copy(what: String, field: android.widget.EditText) {
        if (!persist()) return
        val text = field.text?.toString().orEmpty()
        if (text.isBlank()) {
            toast("Nothing to copy yet. Write the $what first.")
            return
        }
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("itch.io devlog $what", text))
        toast("Copied the $what. Paste it into itch.io's editor.")
    }

    private fun openItchDashboard() {
        startActivity(
            ItchPageActivity.createIntent(
                this,
                DASHBOARD_URL,
                "itch.io dashboard",
                "Open Devlogs, choose Write a new post, then paste the copied title and text.",
                themeEditorEnabled = false
            )
        )
    }

    private fun confirmMarkPosted() {
        val id = draftId ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle("Mark as posted?")
            .setMessage("Confirm only after you published this post on itch.io. The app cannot check that for you.")
            .setPositiveButton("Mark as posted") { _, _ ->
                if (!persist()) return@setPositiveButton
                lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) { store.setDevlogPosted(id, true) }
                        posted = true
                        updateButtons()
                        toast("Marked as posted.")
                    } catch (e: Exception) {
                        toast("Could not update: ${e.message ?: "database error"}")
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showPreview() {
        val title = binding.titleEdit.text?.toString().orEmpty().ifBlank { "Untitled" }
        val body = binding.bodyEdit.text?.toString().orEmpty().ifBlank { "Nothing written yet." }
        MaterialAlertDialogBuilder(this)
            .setTitle("Preview")
            .setMessage(
                "$title\n\n$body\n\n" +
                    "This is plain text. itch.io applies its own formatting when you paste, " +
                    "and images are added on itch.io, not here."
            )
            .setPositiveButton("Close", null)
            .show()
    }

    private fun confirmDelete() {
        val id = draftId ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle("Delete this draft?")
            .setMessage("It is removed from this phone and cannot be recovered.")
            .setPositiveButton("Delete") { _, _ ->
                val title = binding.titleEdit.text?.toString().orEmpty()
                loaded = false // stop autosave from recreating the draft while it is being deleted
                lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) { store.deleteDevlog(id, title) }
                        toast("Draft deleted")
                        finish()
                    } catch (e: Exception) {
                        loaded = true
                        toast("Could not delete: ${e.message ?: "database error"}")
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.devlog_edit_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_delete)?.isVisible = draftId != null
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> {
            attemptClose()
            true
        }
        R.id.action_save -> {
            if (persist()) toast(if (draftId == null) "Nothing to save yet" else "Saved")
            true
        }
        R.id.action_preview -> {
            showPreview()
            true
        }
        R.id.action_delete -> {
            confirmDelete()
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
