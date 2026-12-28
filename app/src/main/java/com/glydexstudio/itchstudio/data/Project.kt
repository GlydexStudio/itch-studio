package com.glydexstudio.itchstudio.data

/**
 * One project (game) owned by or editable by the signed-in itch.io account.
 * Optional fields are null when itch.io did not report them. The UI shows "not reported"
 * for those, never a guessed value.
 */
data class Project(
    val id: Long,
    val title: String,
    val url: String,
    val coverUrl: String?,
    val projectType: String?,
    val classification: String?,
    val published: Boolean,
    val publishedAt: Long?,
    val createdAt: Long?,
    val viewsCount: Long?,
    val downloadsCount: Long?,
    val purchasesCount: Long?,
    val shortText: String?,
    val platforms: String?,
    val earnings: String?
)
