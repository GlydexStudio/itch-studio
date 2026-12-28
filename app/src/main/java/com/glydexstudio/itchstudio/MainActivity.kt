package com.glydexstudio.itchstudio

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.Fragment
import com.glydexstudio.itchstudio.databinding.ActivityMainBinding
import com.glydexstudio.itchstudio.ui.AccountFragment
import com.glydexstudio.itchstudio.ui.DashboardFragment
import com.glydexstudio.itchstudio.ui.ProjectsFragment
import com.glydexstudio.itchstudio.ui.SettingsFragment
import com.glydexstudio.itchstudio.ui.WorkspaceFragment

class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG_DASHBOARD = "dashboard"
        private const val TAG_PROJECTS = "projects"
        private const val TAG_WORKSPACE = "workspace"
        private const val TAG_ACCOUNT = "account"
        private const val TAG_SETTINGS = "settings"
    }

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.bottomNav.setOnItemSelectedListener { item ->
            showTab(item.itemId)
            true
        }
        if (savedInstanceState == null) {
            binding.bottomNav.selectedItemId = R.id.nav_dashboard
        }
    }

    /** Switches tabs from code, for example from a Dashboard button. */
    fun selectTab(itemId: Int) {
        binding.bottomNav.selectedItemId = itemId
    }

    /** Tabs are hidden and shown rather than replaced, so the Account WebView keeps its state. */
    private fun showTab(itemId: Int) {
        val tag = when (itemId) {
            R.id.nav_dashboard -> TAG_DASHBOARD
            R.id.nav_projects -> TAG_PROJECTS
            R.id.nav_workspace -> TAG_WORKSPACE
            R.id.nav_account -> TAG_ACCOUNT
            R.id.nav_settings -> TAG_SETTINGS
            else -> return
        }
        val fm = supportFragmentManager
        val tx = fm.beginTransaction().setReorderingAllowed(true)
        for (fragment in fm.fragments) {
            if (fragment.tag != tag) tx.hide(fragment)
        }
        val existing = fm.findFragmentByTag(tag)
        if (existing == null) {
            tx.add(R.id.fragment_container, createTab(tag), tag)
        } else {
            tx.show(existing)
        }
        tx.commit()
    }

    private fun createTab(tag: String): Fragment = when (tag) {
        TAG_PROJECTS -> ProjectsFragment()
        TAG_WORKSPACE -> WorkspaceFragment()
        TAG_ACCOUNT -> AccountFragment()
        TAG_SETTINGS -> SettingsFragment()
        else -> DashboardFragment()
    }
}
