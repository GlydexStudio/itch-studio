package com.glydexstudio.itchstudio.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

private const val DB_NAME = "itch_studio.db"
private const val DB_VERSION = 4
private const val BACKUP_FORMAT = "itch-studio-notes"

private const val CREATE_PROJECTS = """
CREATE TABLE projects (
    id INTEGER PRIMARY KEY,
    title TEXT NOT NULL,
    url TEXT NOT NULL,
    cover_url TEXT,
    project_type TEXT,
    classification TEXT,
    published INTEGER NOT NULL,
    published_at INTEGER,
    created_at INTEGER,
    views_count INTEGER,
    downloads_count INTEGER,
    purchases_count INTEGER,
    short_text TEXT,
    platforms TEXT,
    earnings TEXT,
    synced_at INTEGER NOT NULL
)
"""

private const val CREATE_BUILDS = """
CREATE TABLE builds (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    project_id INTEGER,
    platform TEXT NOT NULL,
    version_label TEXT NOT NULL,
    display_name TEXT NOT NULL,
    folder_path TEXT NOT NULL,
    push_path TEXT NOT NULL,
    size_bytes INTEGER NOT NULL,
    created_at INTEGER NOT NULL
)
"""

private const val CREATE_UPLOADS = """
CREATE TABLE uploads (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    build_id INTEGER,
    build_name TEXT NOT NULL,
    target TEXT NOT NULL,
    channel TEXT NOT NULL,
    user_version TEXT NOT NULL,
    status TEXT NOT NULL,
    message TEXT,
    started_at INTEGER NOT NULL,
    finished_at INTEGER
)
"""

private const val BUILD_SELECT =
    "SELECT b.id, b.project_id, p.title AS project_title, b.platform, b.version_label, b.display_name, " +
        "b.folder_path, b.push_path, b.size_bytes, b.created_at " +
        "FROM builds b LEFT JOIN projects p ON p.id = b.project_id"

private const val CREATE_DEVLOGS = """
CREATE TABLE devlog_drafts (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    project_id INTEGER,
    title TEXT NOT NULL,
    body TEXT NOT NULL,
    status TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    posted_at INTEGER
)
"""

/** Devlog status values. "posted" means you marked it posted; the app cannot verify that on itch.io. */
const val DEVLOG_DRAFT = "draft"
const val DEVLOG_POSTED = "posted"

private const val DEVLOG_SELECT =
    "SELECT d.id, d.project_id, p.title AS project_title, d.title, d.body, d.status, " +
        "d.created_at, d.updated_at, d.posted_at " +
        "FROM devlog_drafts d LEFT JOIN projects p ON p.id = d.project_id"

data class Note(
    val id: Long,
    val title: String,
    val body: String,
    val createdAt: Long,
    val updatedAt: Long
)

data class ActivityEntry(val createdAt: Long, val message: String)

data class DevlogDraft(
    val id: Long,
    val projectId: Long?,
    val projectTitle: String?,
    val title: String,
    val body: String,
    val status: String,
    val createdAt: Long,
    val updatedAt: Long,
    val postedAt: Long?
) {
    val isPosted: Boolean get() = status == DEVLOG_POSTED
}

data class BuildItem(
    val id: Long,
    val projectId: Long?,
    val projectTitle: String?,
    val platform: String,
    val versionLabel: String,
    val displayName: String,
    val folderPath: String,
    val pushPath: String,
    val sizeBytes: Long,
    val createdAt: Long
)

data class UploadRecord(
    val id: Long,
    val buildId: Long?,
    val buildName: String,
    val target: String,
    val channel: String,
    val userVersion: String,
    val status: String,
    val message: String?,
    val startedAt: Long,
    val finishedAt: Long?
)

/**
 * Totals across the cached projects. Each total includes only the projects where itch.io
 * reported that number, so a null total means nothing was reported at all.
 */
data class ProjectTotals(
    val total: Int,
    val published: Int,
    val views: Long?,
    val downloads: Long?,
    val purchases: Long?
)

/**
 * Local SQLite store for notes, the activity log, and the cached project list.
 * Methods perform blocking database I/O, so call them from Dispatchers.IO. The exception is
 * saveNote during onPause, a small synchronous write made on purpose.
 */
class WorkspaceStore private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    companion object {
        @Volatile
        private var instance: WorkspaceStore? = null

        fun get(context: Context): WorkspaceStore =
            instance ?: synchronized(this) {
                instance ?: WorkspaceStore(context).also { instance = it }
            }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE notes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE activity_log (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                created_at INTEGER NOT NULL,
                message TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(CREATE_PROJECTS)
        db.execSQL(CREATE_DEVLOGS)
        db.execSQL(CREATE_BUILDS)
        db.execSQL(CREATE_UPLOADS)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 1: notes and activity log. Version 2 adds the projects cache.
        // Version 3 adds devlog drafts. Version 4 adds builds and upload history.
        // Add later migrations as further `if (oldVersion < n)` blocks.
        if (oldVersion < 2) {
            db.execSQL(CREATE_PROJECTS)
        }
        if (oldVersion < 3) {
            db.execSQL(CREATE_DEVLOGS)
        }
        if (oldVersion < 4) {
            db.execSQL(CREATE_BUILDS)
            db.execSQL(CREATE_UPLOADS)
        }
    }

    // ---------- Notes ----------

    fun listNotes(): List<Note> =
        readableDatabase.query("notes", null, null, null, null, null, "updated_at DESC").use { c ->
            buildList<Note> { while (c.moveToNext()) add(c.toNote()) }
        }

    fun getNote(id: Long): Note? =
        readableDatabase
            .query("notes", null, "id = ?", arrayOf(id.toString()), null, null, null)
            .use { c -> if (c.moveToFirst()) c.toNote() else null }

    fun countNotes(): Int = DatabaseUtils.queryNumEntries(readableDatabase, "notes").toInt()

    fun latestUpdate(): Long? =
        readableDatabase
            .query("notes", arrayOf("updated_at"), null, null, null, null, "updated_at DESC", "1")
            .use { c -> if (c.moveToFirst()) c.getLong(0) else null }

    /** Inserts a new note when id is null, otherwise updates it. Returns the note id. */
    fun saveNote(id: Long?, title: String, body: String): Long {
        val now = System.currentTimeMillis()
        val db = writableDatabase
        if (id == null) {
            val values = ContentValues().apply {
                put("title", title)
                put("body", body)
                put("created_at", now)
                put("updated_at", now)
            }
            val newId = db.insertOrThrow("notes", null, values)
            log("Created note \"${title.ifBlank { "Untitled" }}\"")
            return newId
        }
        val values = ContentValues().apply {
            put("title", title)
            put("body", body)
            put("updated_at", now)
        }
        val rows = db.update("notes", values, "id = ?", arrayOf(id.toString()))
        check(rows == 1) { "This note was removed from the workspace." }
        return id
    }

    fun deleteNote(id: Long, title: String) {
        val rows = writableDatabase.delete("notes", "id = ?", arrayOf(id.toString()))
        check(rows == 1) { "The note was already removed." }
        log("Deleted note \"${title.ifBlank { "Untitled" }}\"")
    }

    // ---------- Activity log ----------

    fun log(message: String) {
        val values = ContentValues().apply {
            put("created_at", System.currentTimeMillis())
            put("message", message)
        }
        writableDatabase.insert("activity_log", null, values)
    }

    fun recentActivity(limit: Int): List<ActivityEntry> =
        readableDatabase
            .query("activity_log", null, null, null, null, null, "id DESC", limit.toString())
            .use { c ->
                buildList<ActivityEntry> {
                    while (c.moveToNext()) {
                        add(
                            ActivityEntry(
                                createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
                                message = c.getString(c.getColumnIndexOrThrow("message"))
                            )
                        )
                    }
                }
            }

    // ---------- Projects cache ----------

    /** Replaces the whole cache in one transaction, so a failed write never leaves a half-updated list. */
    fun replaceProjects(projects: List<Project>, syncedAt: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("projects", null, null)
            for (p in projects) {
                val values = ContentValues().apply {
                    put("id", p.id)
                    put("title", p.title)
                    put("url", p.url)
                    put("cover_url", p.coverUrl)
                    put("project_type", p.projectType)
                    put("classification", p.classification)
                    put("published", if (p.published) 1 else 0)
                    put("published_at", p.publishedAt)
                    put("created_at", p.createdAt)
                    put("views_count", p.viewsCount)
                    put("downloads_count", p.downloadsCount)
                    put("purchases_count", p.purchasesCount)
                    put("short_text", p.shortText)
                    put("platforms", p.platforms)
                    put("earnings", p.earnings)
                    put("synced_at", syncedAt)
                }
                db.insertOrThrow("projects", null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun listProjects(): List<Project> =
        readableDatabase
            .query("projects", null, null, null, null, null, "published DESC, title COLLATE NOCASE ASC")
            .use { c -> buildList<Project> { while (c.moveToNext()) add(c.toProject()) } }

    fun getProject(id: Long): Project? =
        readableDatabase
            .query("projects", null, "id = ?", arrayOf(id.toString()), null, null, null)
            .use { c -> if (c.moveToFirst()) c.toProject() else null }

    fun lastProjectSync(): Long? =
        readableDatabase
            .query("projects", arrayOf("synced_at"), null, null, null, null, "synced_at DESC", "1")
            .use { c -> if (c.moveToFirst()) c.getLong(0) else null }

    fun projectTotals(): ProjectTotals =
        readableDatabase.rawQuery(
            "SELECT COUNT(*), COALESCE(SUM(published), 0), SUM(views_count), " +
                "SUM(downloads_count), SUM(purchases_count) FROM projects",
            null
        ).use { c ->
            c.moveToFirst()
            ProjectTotals(
                total = c.getInt(0),
                published = c.getInt(1),
                views = c.longAtOrNull(2),
                downloads = c.longAtOrNull(3),
                purchases = c.longAtOrNull(4)
            )
        }

    // ---------- Devlog drafts ----------

    fun listDevlogs(): List<DevlogDraft> =
        readableDatabase.rawQuery("$DEVLOG_SELECT ORDER BY d.updated_at DESC", null).use { c ->
            buildList<DevlogDraft> { while (c.moveToNext()) add(c.toDevlog()) }
        }

    fun getDevlog(id: Long): DevlogDraft? =
        readableDatabase.rawQuery("$DEVLOG_SELECT WHERE d.id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) c.toDevlog() else null
        }

    /** Inserts a new draft when id is null, otherwise updates its text. Status is not changed here. */
    fun saveDevlog(id: Long?, projectId: Long?, title: String, body: String): Long {
        val now = System.currentTimeMillis()
        val db = writableDatabase
        if (id == null) {
            val values = ContentValues().apply {
                put("project_id", projectId)
                put("title", title)
                put("body", body)
                put("status", DEVLOG_DRAFT)
                put("created_at", now)
                put("updated_at", now)
            }
            val newId = db.insertOrThrow("devlog_drafts", null, values)
            log("Created devlog draft \"${title.ifBlank { "Untitled" }}\"")
            return newId
        }
        val values = ContentValues().apply {
            put("project_id", projectId)
            put("title", title)
            put("body", body)
            put("updated_at", now)
        }
        val rows = db.update("devlog_drafts", values, "id = ?", arrayOf(id.toString()))
        check(rows == 1) { "This draft was removed." }
        return id
    }

    fun setDevlogPosted(id: Long, posted: Boolean) {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("status", if (posted) DEVLOG_POSTED else DEVLOG_DRAFT)
            put("posted_at", if (posted) now else null)
            put("updated_at", now)
        }
        val rows = writableDatabase.update("devlog_drafts", values, "id = ?", arrayOf(id.toString()))
        check(rows == 1) { "This draft was removed." }
        log(if (posted) "Marked a devlog as posted on itch.io" else "Moved a devlog back to drafts")
    }

    fun deleteDevlog(id: Long, title: String) {
        val rows = writableDatabase.delete("devlog_drafts", "id = ?", arrayOf(id.toString()))
        check(rows == 1) { "The draft was already removed." }
        log("Deleted devlog draft \"${title.ifBlank { "Untitled" }}\"")
    }

    // ---------- Builds and uploads ----------

    fun listBuilds(): List<BuildItem> =
        readableDatabase
            .rawQuery("$BUILD_SELECT ORDER BY (p.title IS NULL), p.title COLLATE NOCASE, b.platform, b.created_at DESC", null)
            .use { c -> buildList<BuildItem> { while (c.moveToNext()) add(c.toBuild()) } }

    fun getBuild(id: Long): BuildItem? =
        readableDatabase.rawQuery("$BUILD_SELECT WHERE b.id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) c.toBuild() else null
        }

    fun insertBuild(
        projectId: Long?,
        platform: String,
        versionLabel: String,
        displayName: String,
        folderPath: String,
        pushPath: String,
        sizeBytes: Long
    ): Long {
        val values = ContentValues().apply {
            put("project_id", projectId)
            put("platform", platform)
            put("version_label", versionLabel)
            put("display_name", displayName)
            put("folder_path", folderPath)
            put("push_path", pushPath)
            put("size_bytes", sizeBytes)
            put("created_at", System.currentTimeMillis())
        }
        val id = writableDatabase.insertOrThrow("builds", null, values)
        log("Saved build \"$displayName\" ($platform, version $versionLabel)")
        return id
    }

    fun deleteBuildRecord(id: Long, displayName: String) {
        val rows = writableDatabase.delete("builds", "id = ?", arrayOf(id.toString()))
        check(rows == 1) { "The build was already removed." }
        log("Removed build \"$displayName\" from this phone")
    }

    fun insertUpload(
        buildId: Long?,
        buildName: String,
        target: String,
        channel: String,
        userVersion: String
    ): Long {
        val values = ContentValues().apply {
            put("build_id", buildId)
            put("build_name", buildName)
            put("target", target)
            put("channel", channel)
            put("user_version", userVersion)
            put("status", "running")
            put("started_at", System.currentTimeMillis())
        }
        return writableDatabase.insertOrThrow("uploads", null, values)
    }

    fun finishUpload(id: Long, status: String, message: String) {
        val values = ContentValues().apply {
            put("status", status)
            put("message", message)
            put("finished_at", System.currentTimeMillis())
        }
        writableDatabase.update("uploads", values, "id = ?", arrayOf(id.toString()))
        log("Upload $status: $message")
    }

    /** Uploads still marked running when no upload is active were cut short by the app closing. */
    fun markStaleUploads() {
        val values = ContentValues().apply {
            put("status", "interrupted")
            put("message", "The app closed before this upload finished. Check the channel on itch.io before uploading again.")
            put("finished_at", System.currentTimeMillis())
        }
        writableDatabase.update("uploads", values, "status = ?", arrayOf("running"))
    }

    fun listUploads(buildId: Long): List<UploadRecord> =
        readableDatabase
            .query("uploads", null, "build_id = ?", arrayOf(buildId.toString()), null, null, "started_at DESC", "20")
            .use { c -> buildList<UploadRecord> { while (c.moveToNext()) add(c.toUpload()) } }

    // ---------- Backup ----------

    fun exportJson(): String {
        val notes = JSONArray()
        for (note in listNotes()) {
            notes.put(
                JSONObject().apply {
                    put("title", note.title)
                    put("body", note.body)
                    put("created_at", note.createdAt)
                    put("updated_at", note.updatedAt)
                }
            )
        }
        return JSONObject().apply {
            put("format", BACKUP_FORMAT)
            put("version", 1)
            put("exported_at", System.currentTimeMillis())
            put("notes", notes)
        }.toString(2)
    }

    /** Adds the notes from a backup file. Existing notes are kept. Returns how many were added. */
    fun importJson(text: String): Int {
        val root = JSONObject(text)
        require(root.optString("format") == BACKUP_FORMAT) {
            "This file is not an itch studio notes backup."
        }
        val notes = root.getJSONArray("notes")
        val db = writableDatabase
        var count = 0
        db.beginTransaction()
        try {
            for (i in 0 until notes.length()) {
                val item = notes.getJSONObject(i)
                val now = System.currentTimeMillis()
                val values = ContentValues().apply {
                    put("title", item.optString("title", ""))
                    put("body", item.optString("body", ""))
                    put("created_at", item.optLong("created_at", now))
                    put("updated_at", item.optLong("updated_at", now))
                }
                db.insertOrThrow("notes", null, values)
                count++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        log("Imported $count notes from a backup file")
        return count
    }

    // ---------- Cursor helpers ----------

    private fun Cursor.toBuild() = BuildItem(
        id = getLong(getColumnIndexOrThrow("id")),
        projectId = nullableLong("project_id"),
        projectTitle = nullableString("project_title"),
        platform = getString(getColumnIndexOrThrow("platform")),
        versionLabel = getString(getColumnIndexOrThrow("version_label")),
        displayName = getString(getColumnIndexOrThrow("display_name")),
        folderPath = getString(getColumnIndexOrThrow("folder_path")),
        pushPath = getString(getColumnIndexOrThrow("push_path")),
        sizeBytes = getLong(getColumnIndexOrThrow("size_bytes")),
        createdAt = getLong(getColumnIndexOrThrow("created_at"))
    )

    private fun Cursor.toUpload() = UploadRecord(
        id = getLong(getColumnIndexOrThrow("id")),
        buildId = nullableLong("build_id"),
        buildName = getString(getColumnIndexOrThrow("build_name")),
        target = getString(getColumnIndexOrThrow("target")),
        channel = getString(getColumnIndexOrThrow("channel")),
        userVersion = getString(getColumnIndexOrThrow("user_version")),
        status = getString(getColumnIndexOrThrow("status")),
        message = nullableString("message"),
        startedAt = getLong(getColumnIndexOrThrow("started_at")),
        finishedAt = nullableLong("finished_at")
    )


    private fun Cursor.toDevlog() = DevlogDraft(
        id = getLong(getColumnIndexOrThrow("id")),
        projectId = nullableLong("project_id"),
        projectTitle = nullableString("project_title"),
        title = getString(getColumnIndexOrThrow("title")),
        body = getString(getColumnIndexOrThrow("body")),
        status = getString(getColumnIndexOrThrow("status")),
        createdAt = getLong(getColumnIndexOrThrow("created_at")),
        updatedAt = getLong(getColumnIndexOrThrow("updated_at")),
        postedAt = nullableLong("posted_at")
    )


    private fun Cursor.toNote() = Note(
        id = getLong(getColumnIndexOrThrow("id")),
        title = getString(getColumnIndexOrThrow("title")),
        body = getString(getColumnIndexOrThrow("body")),
        createdAt = getLong(getColumnIndexOrThrow("created_at")),
        updatedAt = getLong(getColumnIndexOrThrow("updated_at"))
    )

    private fun Cursor.toProject() = Project(
        id = getLong(getColumnIndexOrThrow("id")),
        title = getString(getColumnIndexOrThrow("title")),
        url = getString(getColumnIndexOrThrow("url")),
        coverUrl = nullableString("cover_url"),
        projectType = nullableString("project_type"),
        classification = nullableString("classification"),
        published = getInt(getColumnIndexOrThrow("published")) == 1,
        publishedAt = nullableLong("published_at"),
        createdAt = nullableLong("created_at"),
        viewsCount = nullableLong("views_count"),
        downloadsCount = nullableLong("downloads_count"),
        purchasesCount = nullableLong("purchases_count"),
        shortText = nullableString("short_text"),
        platforms = nullableString("platforms"),
        earnings = nullableString("earnings")
    )

    private fun Cursor.nullableString(column: String): String? {
        val i = getColumnIndexOrThrow(column)
        return if (isNull(i)) null else getString(i)
    }

    private fun Cursor.nullableLong(column: String): Long? {
        val i = getColumnIndexOrThrow(column)
        return if (isNull(i)) null else getLong(i)
    }

    private fun Cursor.longAtOrNull(index: Int): Long? = if (isNull(index)) null else getLong(index)
}
