package com.glydexstudio.itchstudio.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.glydexstudio.itchstudio.R
import com.glydexstudio.itchstudio.butler.Butler
import com.glydexstudio.itchstudio.butler.UploadRunner
import com.glydexstudio.itchstudio.data.BuildFiles
import com.glydexstudio.itchstudio.data.Project
import com.glydexstudio.itchstudio.data.WorkspaceStore
import com.glydexstudio.itchstudio.databinding.ActivityBuildManagerBinding
import com.glydexstudio.itchstudio.databinding.DialogBuildDetailsBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Local builds, grouped by project and platform. Add a file, a zip, or a folder; it is copied
 * into app storage and kept until you remove it. Open a build to upload it to itch.io.
 */
class BuildManagerActivity : AppCompatActivity() {

    companion object {
        fun createIntent(context: Context): Intent = Intent(context, BuildManagerActivity::class.java)
    }

    private lateinit var binding: ActivityBuildManagerBinding
    private lateinit var store: WorkspaceStore
    private val adapter = BuildAdapter { build ->
        startActivity(BuildDetailActivity.createIntent(this, build.id))
    }

    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) openDetails(uri, isFolder = false)
    }

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) openDetails(uri, isFolder = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBuildManagerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        store = WorkspaceStore.get(this)

        binding.buildsList.layoutManager = LinearLayoutManager(this)
        binding.buildsList.adapter = adapter
        binding.addBuildFab.setOnClickListener { chooseSource() }

        val app = applicationContext
        lifecycleScope.launch(Dispatchers.IO) {
            if (!UploadRunner.isRunning()) WorkspaceStore.get(app).markStaleUploads()
        }
    }

    override fun onResume() {
        super.onResume()
        showButlerNotice()
        loadBuilds()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun showButlerNotice() {
        binding.butlerNotice.text = if (Butler.binary(this) != null) {
            "Butler is included in this build. Open a build to upload it."
        } else {
            "This build does not include Butler. You can store builds, but uploads are unavailable."
        }
    }

    private fun loadBuilds() {
        lifecycleScope.launch {
            try {
                val builds = withContext(Dispatchers.IO) { store.listBuilds() }
                adapter.submitList(builds)
                val empty = builds.isEmpty()
                binding.emptyState.visibility = if (empty) View.VISIBLE else View.GONE
                binding.buildsList.visibility = if (empty) View.GONE else View.VISIBLE
            } catch (e: Exception) {
                binding.buildsList.visibility = View.GONE
                binding.emptyState.visibility = View.VISIBLE
                binding.emptyState.text = "Could not read builds: ${e.message ?: "database error"}"
            }
        }
    }

    private fun chooseSource() {
        MaterialAlertDialogBuilder(this)
            .setTitle("What do you want to add?")
            .setItems(arrayOf("A file or zip", "A folder")) { _, which ->
                if (which == 0) filePicker.launch(arrayOf("*/*")) else folderPicker.launch(null)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openDetails(source: Uri, isFolder: Boolean) {
        lifecycleScope.launch {
            val projects = try {
                withContext(Dispatchers.IO) { store.listProjects() }
            } catch (e: Exception) {
                emptyList<Project>()
            }
            showDetailsDialog(source, isFolder, projects)
        }
    }

    /** Asks which project and platform the build is for, then copies it. Keeps the dialog open on invalid input. */
    private fun showDetailsDialog(source: Uri, isFolder: Boolean, projects: List<Project>) {
        val b = DialogBuildDetailsBinding.inflate(layoutInflater)
        val noProject = "No project"
        b.projectPicker.setSimpleItems((listOf(noProject) + projects.map { it.title }).toTypedArray())
        b.projectPicker.setText(noProject, false)
        var projectId: Long? = null
        b.projectPicker.setOnItemClickListener { _, _, position, _ ->
            projectId = if (position == 0) null else projects[position - 1].id
        }
        b.chipWindows.isChecked = true
        b.versionInput.setText("1.0.0")

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(if (isFolder) "Save this folder as a build" else "Save this file as a build")
            .setMessage("The file is copied into the app. The original stays where it is.")
            .setView(b.root)
            .setPositiveButton("Save build", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val platform = platformOf(b)
                val version = b.versionInput.text?.toString()?.trim().orEmpty()
                when {
                    platform == null -> toast("Choose a platform.")
                    version.isEmpty() -> toast("Enter a version label, for example 1.0.0.")
                    else -> {
                        dialog.dismiss()
                        copyBuild(source, isFolder, projectId, platform, version)
                    }
                }
            }
        }
        dialog.show()
    }

    private fun platformOf(b: DialogBuildDetailsBinding): String? = when (b.platformGroup.checkedChipId) {
        b.chipWindows.id -> "windows"
        b.chipLinux.id -> "linux"
        b.chipMacos.id -> "osx"
        b.chipAndroid.id -> "android"
        b.chipWeb.id -> "html5"
        b.chipOther.id -> "other"
        else -> null
    }

    private fun copyBuild(source: Uri, isFolder: Boolean, projectId: Long?, platform: String, version: String) {
        val app = applicationContext
        binding.copyProgress.visibility = View.VISIBLE
        binding.addBuildFab.isEnabled = false
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    BuildFiles.importBuild(app, source, isFolder, projectId, platform, version)
                }
                toast("Build saved on this phone.")
            } catch (e: Exception) {
                toast("Build not saved: ${e.message ?: "copy failed"}")
            } finally {
                binding.copyProgress.visibility = View.GONE
                binding.addBuildFab.isEnabled = true
            }
            loadBuilds()
        }
    }

    /** Checks whether Android runs the bundled Butler, and shows what it printed. */
    private fun checkButler() {
        val app = applicationContext
        lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) {
                try {
                    "Butler runs on this phone.\n\n" + Butler.version(app)
                } catch (e: Exception) {
                    "Butler could not run here.\n\n${e.message ?: e.javaClass.simpleName}"
                }
            }
            MaterialAlertDialogBuilder(this@BuildManagerActivity)
                .setTitle("Butler check")
                .setMessage(report)
                .setPositiveButton("Close", null)
                .show()
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.build_manager_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_check_butler -> {
            checkButler()
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
