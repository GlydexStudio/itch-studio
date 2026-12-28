package com.glydexstudio.itchstudio.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.glydexstudio.itchstudio.R
import com.glydexstudio.itchstudio.data.WorkspaceStore
import com.glydexstudio.itchstudio.databinding.ActivityNoteEditBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Editor for one note. Text is written to SQLite when the screen pauses, when Save is tapped,
 * and when the editor closes. If a write fails, the text stays on screen and you decide what
 * happens next.
 */
class NoteEditActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_NOTE_ID = "note_id"
        private const val NO_ID = -1L

        fun createIntent(context: Context, noteId: Long?): Intent =
            Intent(context, NoteEditActivity::class.java)
                .putExtra(EXTRA_NOTE_ID, noteId ?: NO_ID)
    }

    private lateinit var binding: ActivityNoteEditBinding
    private lateinit var store: WorkspaceStore
    private var noteId: Long? = null
    private var loaded = false
    private var lastSavedTitle = ""
    private var lastSavedBody = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityNoteEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        store = WorkspaceStore.get(this)

        val rawId = intent.getLongExtra(EXTRA_NOTE_ID, NO_ID)
        noteId = if (rawId == NO_ID) null else rawId
        val existingId = noteId
        if (existingId == null) {
            supportActionBar?.title = "New note"
            loaded = true
        } else {
            loadNote(existingId)
        }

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

    private fun loadNote(id: Long) {
        lifecycleScope.launch {
            try {
                val note = withContext(Dispatchers.IO) { store.getNote(id) }
                if (note == null) {
                    toast("This note no longer exists.")
                    finish()
                    return@launch
                }
                lastSavedTitle = note.title
                lastSavedBody = note.body
                binding.titleEdit.setText(note.title)
                binding.bodyEdit.setText(note.body)
                supportActionBar?.title = note.title.ifBlank { "Untitled" }
                loaded = true
            } catch (e: Exception) {
                toast("Could not open this note: ${e.message ?: "database error"}")
                finish()
            }
        }
    }

    /** Writes changed text to the database. Returns false if the write failed; the text stays on screen. */
    private fun persist(): Boolean {
        if (!loaded) return true
        val title = binding.titleEdit.text?.toString().orEmpty()
        val body = binding.bodyEdit.text?.toString().orEmpty()
        if (title == lastSavedTitle && body == lastSavedBody) return true
        if (noteId == null && title.isBlank() && body.isBlank()) return true
        return try {
            noteId = store.saveNote(noteId, title, body)
            lastSavedTitle = title
            lastSavedBody = body
            supportActionBar?.title = title.ifBlank { "Untitled" }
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
                .setTitle("Note not saved")
                .setMessage("The database rejected this note. Keep editing, or discard the changes?")
                .setPositiveButton("Keep editing", null)
                .setNegativeButton("Discard") { _, _ -> finish() }
                .show()
        }
    }

    private fun confirmDelete() {
        val id = noteId ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle("Delete this note?")
            .setMessage("It is removed from this phone and cannot be recovered.")
            .setPositiveButton("Delete") { _, _ ->
                val title = binding.titleEdit.text?.toString().orEmpty()
                lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) { store.deleteNote(id, title) }
                        loaded = false
                        toast("Note deleted")
                        finish()
                    } catch (e: Exception) {
                        toast("Could not delete: ${e.message ?: "database error"}")
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.note_edit_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_delete)?.isVisible = noteId != null
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> {
            attemptClose()
            true
        }
        R.id.action_save -> {
            if (persist()) {
                toast(if (noteId == null) "Nothing to save yet" else "Saved")
            }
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
