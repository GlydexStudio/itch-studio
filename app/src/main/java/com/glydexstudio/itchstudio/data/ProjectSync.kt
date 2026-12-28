package com.glydexstudio.itchstudio.data

import android.content.Context
import com.glydexstudio.itchstudio.net.ItchApi
import com.glydexstudio.itchstudio.net.ItchApiException

object ProjectSync {

    /**
     * Blocking. Call from Dispatchers.IO. Fetches the account's projects and replaces the local
     * cache. If the fetch fails, the previous cache is left untouched. Returns the project count.
     */
    fun syncNow(context: Context): Int {
        val key = CredentialStore.load(context)
            ?: throw ItchApiException("No API key is saved. Add one in Settings first.")
        val projects = ItchApi(key).games()
        val store = WorkspaceStore.get(context)
        store.replaceProjects(projects, System.currentTimeMillis())
        store.log("Synced ${projects.size} projects from itch.io")
        return projects.size
    }

    /** Runs a sync and returns one sentence for the screen. Never throws. Call from Dispatchers.IO. */
    fun runForMessage(context: Context): String = try {
        "Synced ${syncNow(context)} projects from itch.io."
    } catch (e: ItchApiException) {
        e.message ?: "Sync failed."
    } catch (e: Exception) {
        "Sync failed: ${e.message ?: e.javaClass.simpleName}"
    }
}
