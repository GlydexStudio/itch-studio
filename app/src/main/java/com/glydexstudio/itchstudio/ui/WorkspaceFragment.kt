package com.glydexstudio.itchstudio.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.glydexstudio.itchstudio.data.WorkspaceStore
import com.glydexstudio.itchstudio.databinding.FragmentWorkspaceBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WorkspaceFragment : Fragment() {

    private var _binding: FragmentWorkspaceBinding? = null
    private val binding get() = _binding!!

    private val adapter = NotesAdapter { note ->
        startActivity(NoteEditActivity.createIntent(requireContext(), note.id))
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentWorkspaceBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.notesList.layoutManager = LinearLayoutManager(requireContext())
        binding.notesList.adapter = adapter
        binding.newNoteFab.setOnClickListener {
            startActivity(NoteEditActivity.createIntent(requireContext(), null))
        }
    }

    override fun onResume() {
        super.onResume()
        loadNotes()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) loadNotes()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun loadNotes() {
        if (_binding == null) return
        val store = WorkspaceStore.get(requireContext())
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val notes = withContext(Dispatchers.IO) { store.listNotes() }
                val b = _binding ?: return@launch
                adapter.submitList(notes)
                val empty = notes.isEmpty()
                b.emptyState.visibility = if (empty) View.VISIBLE else View.GONE
                b.notesList.visibility = if (empty) View.GONE else View.VISIBLE
            } catch (e: Exception) {
                val b = _binding ?: return@launch
                b.notesList.visibility = View.GONE
                b.emptyState.visibility = View.VISIBLE
                b.emptyState.text = "Could not load notes: ${e.message ?: "database error"}"
            }
        }
    }
}
