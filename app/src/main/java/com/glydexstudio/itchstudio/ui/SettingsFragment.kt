package com.glydexstudio.itchstudio.ui

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.glydexstudio.itchstudio.BuildConfig
import com.glydexstudio.itchstudio.data.CredentialStore
import com.glydexstudio.itchstudio.data.WorkspaceStore
import com.glydexstudio.itchstudio.databinding.FragmentSettingsBinding
import com.glydexstudio.itchstudio.net.CredentialsInfo
import com.glydexstudio.itchstudio.net.ItchApi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) exportTo(uri)
    }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) importFrom(uri)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.versionText.text = "Version ${BuildConfig.VERSION_NAME}"
        binding.saveKeyButton.setOnClickListener { verifyAndSave() }
        binding.testKeyButton.setOnClickListener { testSavedKey() }
        binding.removeKeyButton.setOnClickListener { confirmRemoveKey() }
        binding.exportButton.setOnClickListener { exportLauncher.launch("itch-studio-notes.json") }
        binding.importButton.setOnClickListener {
            importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        }
        refreshKeyStatus()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun refreshKeyStatus() {
        val context = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            val status = withContext(Dispatchers.IO) { CredentialStore.describe(context) }
            _binding?.apiKeyStatus?.text = status
        }
    }

    private fun setKeyBusy(busy: Boolean) {
        val b = _binding ?: return
        b.saveKeyButton.isEnabled = !busy
        b.testKeyButton.isEnabled = !busy
        b.removeKeyButton.isEnabled = !busy
    }

    /**
     * Checks a pasted key with itch.io first. The key is saved only after itch.io accepts it,
     * so a typo never overwrites a working key.
     */
    private fun verifyAndSave() {
        val b = _binding ?: return
        val key = b.apiKeyInput.text?.toString()?.trim().orEmpty()
        if (key.isBlank()) {
            b.keyResult.text = "Paste a key first."
            return
        }
        val context = requireContext()
        setKeyBusy(true)
        b.keyResult.text = "Checking the key with itch.io…"

        viewLifecycleOwner.lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val api = ItchApi(key)
                    val info = api.credentialsInfo()
                    val who = api.profile()
                    CredentialStore.save(context, key)
                    WorkspaceStore.get(context).log("Saved a new itch.io API key")
                    "Key accepted for ${who.username}. Saved. ${accessText(info)}"
                } catch (e: Exception) {
                    "Key not saved. ${e.message ?: "Unknown error."}"
                }
            }
            _binding?.let { ui ->
                ui.keyResult.text = outcome
                ui.apiKeyInput.setText("")
            }
            setKeyBusy(false)
            refreshKeyStatus()
        }
    }

    private fun testSavedKey() {
        val context = requireContext()
        setKeyBusy(true)
        _binding?.keyResult?.text = "Testing the saved key…"
        viewLifecycleOwner.lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val key = CredentialStore.load(context)
                    if (key == null) {
                        "No key is saved."
                    } else {
                        val api = ItchApi(key)
                        val info = api.credentialsInfo()
                        val who = api.profile()
                        "Saved key works for ${who.username}. ${accessText(info)}"
                    }
                } catch (e: Exception) {
                    "Saved key failed: ${e.message ?: "unknown error"}"
                }
            }
            _binding?.keyResult?.text = outcome
            setKeyBusy(false)
            refreshKeyStatus()
        }
    }

    private fun accessText(info: CredentialsInfo): String {
        val scopes = info.scopes ?: return "No scope limit on this key."
        return "Access limited to: ${scopes.joinToString()}."
    }

    private fun confirmRemoveKey() {
        val context = requireContext()
        MaterialAlertDialogBuilder(context)
            .setTitle("Remove the API key?")
            .setMessage(
                "This removes the key from this phone only. Project sync stops until you add a key again. " +
                    "To revoke the key itself, delete it on itch.io's API keys page."
            )
            .setPositiveButton("Remove") { _, _ ->
                CredentialStore.clear(context)
                _binding?.keyResult?.text = "Key removed from this phone."
                refreshKeyStatus()
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                    WorkspaceStore.get(context.applicationContext).log("Removed the saved itch.io API key")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun exportTo(uri: Uri) {
        val context = requireContext()
        val resolver = context.contentResolver
        val store = WorkspaceStore.get(context.applicationContext)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    val json = store.exportJson()
                    val output = resolver.openOutputStream(uri)
                        ?: throw IOException("The chosen file could not be opened for writing.")
                    output.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    val total = store.countNotes()
                    store.log("Exported $total notes to a backup file")
                    total
                }
                toast("Exported $count notes.")
            } catch (e: Exception) {
                toast("Export failed: ${e.message ?: "unknown error"}")
            }
        }
    }

    private fun importFrom(uri: Uri) {
        val context = requireContext()
        val resolver = context.contentResolver
        val store = WorkspaceStore.get(context.applicationContext)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    val text = resolver.openInputStream(uri)?.use { stream ->
                        stream.readBytes().toString(Charsets.UTF_8)
                    } ?: throw IOException("The chosen file could not be opened.")
                    store.importJson(text)
                }
                toast("Imported $count notes. Existing notes were kept.")
            } catch (e: Exception) {
                toast("Import failed: ${e.message ?: "unknown error"}")
            }
        }
    }

    private fun toast(message: String) {
        context?.let { Toast.makeText(it, message, Toast.LENGTH_LONG).show() }
    }
}
