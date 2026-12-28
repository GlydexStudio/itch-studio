package com.glydexstudio.itchstudio.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Copies files and folders the user picks into app-private storage. Butler reads from the file
 * system, and the picked URIs are not paths, so every build is copied first. Nothing is deleted
 * automatically; a build's files are removed only when the user removes that build.
 */
object BuildFiles {

    private fun buildsRoot(context: Context): File = File(context.filesDir, "builds").apply { mkdirs() }

    /**
     * Copies a file, a zip, or a folder into a new build folder, then records it.
     * Returns the new build id. If anything fails, the partial copy is removed.
     */
    fun importBuild(
        context: Context,
        source: Uri,
        isFolder: Boolean,
        projectId: Long?,
        platform: String,
        versionLabel: String
    ): Long {
        val root = File(buildsRoot(context), UUID.randomUUID().toString()).apply { mkdirs() }
        try {
            val payload = File(root, "payload").apply { mkdirs() }
            val displayName: String
            val pushPath: File
            if (isFolder) {
                val tree = DocumentFile.fromTreeUri(context, source)
                    ?: throw IOException("The folder could not be opened.")
                displayName = tree.name ?: "Folder"
                copyTree(context, tree, payload)
                pushPath = payload
            } else {
                val name = displayNameOf(context, source)
                val target = File(payload, sanitize(name))
                val input = context.contentResolver.openInputStream(source)
                    ?: throw IOException("The file could not be opened.")
                input.use { stream -> target.outputStream().use { stream.copyTo(it) } }
                displayName = name
                // A zip is pushed as itself, which Butler accepts. Anything else is pushed as a folder.
                pushPath = if (target.name.endsWith(".zip", ignoreCase = true)) target else payload
            }
            return WorkspaceStore.get(context).insertBuild(
                projectId,
                platform,
                versionLabel,
                displayName,
                root.absolutePath,
                pushPath.absolutePath,
                sizeOf(root)
            )
        } catch (e: Exception) {
            root.deleteRecursively()
            throw e
        }
    }

    /** Deletes a build's files, then its record. Upload history is kept. */
    fun removeBuild(context: Context, build: BuildItem) {
        val folder = File(build.folderPath)
        if (folder.exists() && !folder.deleteRecursively()) {
            throw IOException("Some files could not be removed. The build is still listed.")
        }
        WorkspaceStore.get(context).deleteBuildRecord(build.id, build.displayName)
    }

    private fun copyTree(context: Context, folder: DocumentFile, into: File) {
        for (child in folder.listFiles()) {
            val name = sanitize(child.name ?: continue)
            if (child.isDirectory) {
                copyTree(context, child, File(into, name).apply { mkdirs() })
            } else if (child.isFile) {
                val input = context.contentResolver.openInputStream(child.uri)
                    ?: throw IOException("Could not read $name in the folder.")
                input.use { stream -> File(into, name).outputStream().use { stream.copyTo(it) } }
            }
        }
    }

    private fun displayNameOf(context: Context, uri: Uri): String {
        val fromProvider = context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        return fromProvider ?: uri.lastPathSegment?.substringAfterLast('/') ?: "build"
    }

    /** Removes characters that are not allowed in file names on Android and common desktops. */
    private fun sanitize(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "file" }

    fun sizeOf(dir: File): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
