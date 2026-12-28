package com.glydexstudio.itchstudio.butler

import android.content.Context
import com.glydexstudio.itchstudio.data.CredentialStore
import com.glydexstudio.itchstudio.data.WorkspaceStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class UploadRequest(
    val buildId: Long?,
    val buildName: String,
    val pushPath: String,
    val target: String,
    val channel: String,
    val userVersion: String
)

sealed interface UploadState {
    data object Idle : UploadState
    data class Running(val uploadId: Long, val percent: Double?, val line: String) : UploadState
    data class Finished(
        val uploadId: Long,
        val succeeded: Boolean,
        val cancelled: Boolean,
        val message: String
    ) : UploadState
}

/**
 * Runs one Butler upload at a time. An upload is recorded before it starts and is marked
 * "succeeded" only when Butler exits with code 0. It runs in the app process, so it continues
 * while you are on other screens, but Android can stop it if the app is closed. An upload that
 * was interrupted that way is marked "interrupted" the next time the Build manager opens.
 */
object UploadRunner {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<UploadState>(UploadState.Idle)
    val state: StateFlow<UploadState> = _state.asStateFlow()

    @Volatile private var process: Process? = null
    @Volatile private var cancelRequested = false

    fun isRunning(): Boolean = _state.value is UploadState.Running

    /** Starts an upload. Returns false if another upload is still running. */
    fun start(context: Context, request: UploadRequest): Boolean {
        if (isRunning()) return false
        val app = context.applicationContext
        cancelRequested = false
        scope.launch { execute(app, request) }
        return true
    }

    /** Stops the running upload. Butler may leave the channel partly updated; the UI says so. */
    fun cancel() {
        cancelRequested = true
        process?.destroy()
    }

    private suspend fun execute(app: Context, request: UploadRequest) {
        val store = WorkspaceStore.get(app)
        val uploadId = store.insertUpload(
            request.buildId, request.buildName, request.target, request.channel, request.userVersion
        )
        _state.value = UploadState.Running(uploadId, null, "Starting Butler…")

        var lastPercent: Double? = null
        var succeeded = false
        var message = "The upload failed."
        try {
            val apiKey = CredentialStore.load(app)
                ?: throw ButlerException("No API key is saved. Add one in Settings first.")
            val outcome = Butler.push(
                app,
                apiKey,
                request.pushPath,
                "${request.target}:${request.channel}",
                request.userVersion,
                object : Butler.PushListener {
                    override fun onStarted(process: Process) {
                        this@UploadRunner.process = process
                    }

                    override fun onProgress(percent: Double, line: String) {
                        lastPercent = percent
                        _state.value = UploadState.Running(uploadId, percent, line)
                    }

                    override fun onLine(line: String) {
                        _state.value = UploadState.Running(uploadId, lastPercent, line)
                    }
                }
            )
            succeeded = outcome.exitCode == 0 && !cancelRequested
            message = when {
                cancelRequested -> "Stopped by you. The channel may be partly updated; check it on itch.io."
                succeeded -> "Butler finished without errors."
                else -> "Butler stopped with code ${outcome.exitCode}: ${outcome.tail.lastOrNull() ?: "no output"}"
            }
        } catch (e: Exception) {
            message = e.message ?: "The upload failed."
        }
        process = null

        val status = when {
            cancelRequested -> "cancelled"
            succeeded -> "succeeded"
            else -> "failed"
        }
        store.finishUpload(uploadId, status, message)
        _state.value = UploadState.Finished(uploadId, succeeded, cancelRequested, message)
    }
}
