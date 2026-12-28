package com.glydexstudio.itchstudio.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.glydexstudio.itchstudio.MainActivity
import com.glydexstudio.itchstudio.R
import com.glydexstudio.itchstudio.data.ActivityEntry
import com.glydexstudio.itchstudio.data.CredentialStore
import com.glydexstudio.itchstudio.data.ProjectSync
import com.glydexstudio.itchstudio.data.ProjectTotals
import com.glydexstudio.itchstudio.data.WorkspaceStore
import com.glydexstudio.itchstudio.databinding.FragmentDashboardBinding
import com.glydexstudio.itchstudio.net.ItchConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DashboardFragment : Fragment() {

    private var _binding: FragmentDashboardBinding? = null
    private val binding get() = _binding!!

    private data class Snapshot(
        val noteCount: Int,
        val lastNoteEdit: Long?,
        val activity: List<ActivityEntry>,
        val totals: ProjectTotals,
        val lastSync: Long?,
        val keyStatus: String
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentDashboardBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.checkButton.setOnClickListener { runConnectionCheck() }
        binding.syncButton.setOnClickListener { startSync() }
        binding.newNoteButton.setOnClickListener {
            startActivity(NoteEditActivity.createIntent(requireContext(), null))
        }
        binding.projectsButton.setOnClickListener {
            (activity as? MainActivity)?.selectTab(R.id.nav_projects)
        }
        binding.devlogsButton.setOnClickListener {
            startActivity(DevlogListActivity.createIntent(requireContext()))
        }
        binding.buildsButton.setOnClickListener {
            startActivity(BuildManagerActivity.createIntent(requireContext()))
        }
        binding.accountButton.setOnClickListener {
            (activity as? MainActivity)?.selectTab(R.id.nav_account)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) refresh()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun refresh() {
        if (_binding == null) return
        updateConnectionStatus()
        updateSessionStatus()

        val context = requireContext()
        val store = WorkspaceStore.get(context)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    Snapshot(
                        noteCount = store.countNotes(),
                        lastNoteEdit = store.latestUpdate(),
                        activity = store.recentActivity(6),
                        totals = store.projectTotals(),
                        lastSync = store.lastProjectSync(),
                        keyStatus = CredentialStore.describe(context)
                    )
                }
                val b = _binding ?: return@launch
                render(b, snapshot)
            } catch (e: Exception) {
                _binding?.workspaceCount?.text =
                    "Could not read the workspace: ${e.message ?: "database error"}"
            }
        }
    }

    private fun render(b: FragmentDashboardBinding, s: Snapshot) {
        b.keyStatus.text = s.keyStatus

        val t = s.totals
        b.projectSummary.text = if (s.lastSync == null) {
            "Not synced yet. Tap Sync projects."
        } else {
            "${t.total} projects · ${t.published} published · ${t.total - t.published} unpublished"
        }
        b.projectTotals.text =
            "Views ${formatCount(t.views)} · Downloads ${formatCount(t.downloads)} · Purchases ${formatCount(t.purchases)}"
        b.lastSync.text = s.lastSync?.let { "Last synced ${relativeTime(it)}" } ?: ""

        b.workspaceCount.text = when (s.noteCount) {
            0 -> "No notes yet"
            1 -> "1 note on this phone"
            else -> "${s.noteCount} notes on this phone"
        }
        b.workspaceLast.text = if (s.lastNoteEdit == null) {
            "Create a note to start your workspace"
        } else {
            "Last edited ${relativeTime(s.lastNoteEdit)}"
        }
        b.activityList.text = if (s.activity.isEmpty()) {
            "Nothing yet. Actions you take appear here."
        } else {
            s.activity.joinToString("\n") { "${relativeTime(it.createdAt)}: ${it.message}" }
        }
    }

    private fun updateConnectionStatus() {
        val b = _binding ?: return
        val online = ItchConnection.hasInternet(requireContext())
        b.connectionStatus.text = if (online) "Online" else "Offline. Notes and cached projects still work."
    }

    private fun updateSessionStatus() {
        val b = _binding ?: return
        val cookie = CookieManager.getInstance().getCookie(ItchConnection.SITE)
        b.sessionStatus.text = if (cookie.isNullOrBlank()) {
            "Not signed in. Open Account to sign in."
        } else {
            "Session saved in this app. It has not been checked against itch.io."
        }
    }

    /** Sends one real request to the itch.io website and reports exactly what came back. */
    private fun runConnectionCheck() {
        val b = _binding ?: return
        val context = requireContext()
        if (!ItchConnection.hasInternet(context)) {
            b.checkResult.text = "No internet connection. Nothing was sent."
            return
        }
        b.checkButton.isEnabled = false
        b.checkProgress.visibility = View.VISIBLE
        b.checkResult.text = "Checking itch.io…"
        val store = WorkspaceStore.get(context)

        viewLifecycleOwner.lifecycleScope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    val code = ItchConnection.probe()
                    val ok = code in 200..399
                    store.log(if (ok) "itch.io website reachable (HTTP $code)" else "itch.io website answered HTTP $code")
                    if (ok) {
                        "itch.io answered with HTTP $code."
                    } else {
                        "itch.io answered with HTTP $code. The site may be down or refusing requests."
                    }
                } catch (e: Exception) {
                    "Could not reach itch.io (${e.javaClass.simpleName}). Nothing was confirmed."
                }
            }
            _binding?.let { ui ->
                ui.checkResult.text = message
                ui.checkButton.isEnabled = true
                ui.checkProgress.visibility = View.GONE
            }
            refresh()
        }
    }

    /** Pulls the project list from the itch.io API using the saved key. */
    private fun startSync() {
        val b = _binding ?: return
        val context = requireContext()
        if (!CredentialStore.hasKey(context)) {
            b.syncResult.text = "Add an API key in Settings before syncing."
            return
        }
        b.syncButton.isEnabled = false
        b.syncProgress.visibility = View.VISIBLE
        b.syncResult.text = "Syncing with itch.io…"

        viewLifecycleOwner.lifecycleScope.launch {
            val message = withContext(Dispatchers.IO) { ProjectSync.runForMessage(context) }
            _binding?.let { ui ->
                ui.syncResult.text = message
                ui.syncButton.isEnabled = true
                ui.syncProgress.visibility = View.GONE
            }
            refresh()
        }
    }
}
