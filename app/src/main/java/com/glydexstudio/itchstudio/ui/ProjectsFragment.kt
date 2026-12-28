package com.glydexstudio.itchstudio.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.glydexstudio.itchstudio.data.CredentialStore
import com.glydexstudio.itchstudio.data.ProjectSync
import com.glydexstudio.itchstudio.data.WorkspaceStore
import com.glydexstudio.itchstudio.databinding.FragmentProjectsBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProjectsFragment : Fragment() {

    private var _binding: FragmentProjectsBinding? = null
    private val binding get() = _binding!!

    private val adapter = ProjectsAdapter { project ->
        startActivity(ProjectDetailActivity.createIntent(requireContext(), project.id))
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentProjectsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.projectsList.layoutManager = LinearLayoutManager(requireContext())
        binding.projectsList.adapter = adapter
        binding.syncButton.setOnClickListener { startSync() }
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) reload()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    /** Shows the cached list. It works offline and shows the last successful sync. */
    private fun reload() {
        if (_binding == null) return
        val store = WorkspaceStore.get(requireContext())
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val (projects, lastSync) = withContext(Dispatchers.IO) {
                    store.listProjects() to store.lastProjectSync()
                }
                val b = _binding ?: return@launch
                adapter.submitList(projects)
                val empty = projects.isEmpty()
                b.emptyState.visibility = if (empty) View.VISIBLE else View.GONE
                b.projectsList.visibility = if (empty) View.GONE else View.VISIBLE
                b.syncStatus.text = if (lastSync == null) {
                    "Not synced yet."
                } else {
                    "Synced ${relativeTime(lastSync)} · showing ${projects.size} projects"
                }
            } catch (e: Exception) {
                val b = _binding ?: return@launch
                b.projectsList.visibility = View.GONE
                b.emptyState.visibility = View.VISIBLE
                b.emptyState.text = "Could not read saved projects: ${e.message ?: "database error"}"
            }
        }
    }

    private fun startSync() {
        val b = _binding ?: return
        val context = requireContext()
        if (!CredentialStore.hasKey(context)) {
            b.syncStatus.text = "Add an API key in Settings first."
            return
        }
        b.syncButton.isEnabled = false
        b.syncProgress.visibility = View.VISIBLE
        b.syncStatus.text = "Syncing with itch.io…"
        viewLifecycleOwner.lifecycleScope.launch {
            val message = withContext(Dispatchers.IO) { ProjectSync.runForMessage(context) }
            _binding?.let { ui ->
                ui.syncStatus.text = message
                ui.syncButton.isEnabled = true
                ui.syncProgress.visibility = View.GONE
            }
            reload()
        }
    }
}
