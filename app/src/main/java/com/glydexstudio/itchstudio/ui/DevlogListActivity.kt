package com.glydexstudio.itchstudio.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.glydexstudio.itchstudio.data.WorkspaceStore
import com.glydexstudio.itchstudio.databinding.ActivityDevlogListBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Devlog drafts kept on this phone. Copy a draft into itch.io's devlog editor when it is ready. */
class DevlogListActivity : AppCompatActivity() {

    companion object {
        fun createIntent(context: Context): Intent = Intent(context, DevlogListActivity::class.java)
    }

    private lateinit var binding: ActivityDevlogListBinding
    private lateinit var store: WorkspaceStore
    private val adapter = DevlogAdapter { draft ->
        startActivity(DevlogEditActivity.createIntent(this, draft.id, null))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDevlogListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        store = WorkspaceStore.get(this)

        binding.draftsList.layoutManager = LinearLayoutManager(this)
        binding.draftsList.adapter = adapter
        binding.newDraftFab.setOnClickListener {
            startActivity(DevlogEditActivity.createIntent(this, null, null))
        }
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun load() {
        lifecycleScope.launch {
            try {
                val drafts = withContext(Dispatchers.IO) { store.listDevlogs() }
                adapter.submitList(drafts)
                val empty = drafts.isEmpty()
                binding.emptyState.visibility = if (empty) View.VISIBLE else View.GONE
                binding.draftsList.visibility = if (empty) View.GONE else View.VISIBLE
            } catch (e: Exception) {
                binding.draftsList.visibility = View.GONE
                binding.emptyState.visibility = View.VISIBLE
                binding.emptyState.text = "Could not read drafts: ${e.message ?: "database error"}"
            }
        }
    }
}
