package com.glydexstudio.itchstudio.data

import android.net.Uri

/**
 * Butler targets a project as user/game. For a project at https://leafo.itch.io/x-moon that is
 * leafo/x-moon. Projects on other domains have no such target, so this returns null.
 */
object ProjectTarget {

    fun of(project: Project): String? {
        val uri = Uri.parse(project.url)
        val host = uri.host ?: return null
        if (!host.endsWith(".itch.io")) return null
        val user = host.removeSuffix(".itch.io")
        val slug = uri.pathSegments.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
        if (user.isBlank()) return null
        return "$user/$slug"
    }
}
