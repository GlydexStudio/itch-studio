package com.glydexstudio.itchstudio.butler

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class ButlerException(message: String) : Exception(message)

/**
 * Runs the Butler command-line tool. The CI build places the linux-arm64 binary at
 * jniLibs/arm64-v8a/libbutler.so, and Android installs it into the native library directory.
 * Android only lets an app execute files from that directory (not from its data folders), which
 * is why the binary lives there.
 *
 * The API key goes in the BUTLER_API_KEY environment variable. It never appears in the argument
 * list, so it is not visible to other processes.
 */
object Butler {

    private const val BINARY = "libbutler.so"
    private const val CAPTURE_TIMEOUT_SECONDS = 120L

    class CommandResult(val exitCode: Int, val lines: List<String>)

    class PushOutcome(val exitCode: Int, val tail: List<String>)

    interface PushListener {
        fun onStarted(process: Process)
        fun onProgress(percent: Double, line: String)
        fun onLine(line: String)
    }

    /** The bundled binary, or null if this build does not include it. */
    fun binary(context: Context): File? =
        File(context.applicationInfo.nativeLibraryDir, BINARY).takeIf { it.isFile }

    /**
     * Runs `butler -V`. This is the compatibility test: if it prints a version, Android ran Butler.
     */
    fun version(context: Context): String {
        val exe = requireBinary(context)
        val result = capture(context, listOf(exe.absolutePath, "-V"), null)
        if (result.exitCode != 0) {
            throw ButlerException(
                "Butler started but exited with code ${result.exitCode}: ${result.lines.lastOrNull() ?: "no output"}"
            )
        }
        return result.lines.joinToString("\n").ifBlank { "Butler ran but printed nothing." }
    }

    /** Asks itch.io what a channel currently holds, using Butler's own status command. */
    fun status(context: Context, apiKey: String, targetWithChannel: String): String {
        val exe = requireBinary(context)
        val result = capture(context, listOf(exe.absolutePath, "status", targetWithChannel), apiKey)
        if (result.exitCode != 0) {
            throw ButlerException(
                result.lines.lastOrNull() ?: "Butler status failed with code ${result.exitCode}."
            )
        }
        return result.lines.joinToString("\n").ifBlank { "Butler returned no status details." }
    }

    /**
     * Pushes a folder or zip to a channel. Runs until Butler exits. Progress comes from Butler's
     * JSON-lines output (--json); lines that are not progress are passed to the listener as text.
     */
    fun push(
        context: Context,
        apiKey: String,
        path: String,
        targetWithChannel: String,
        userVersion: String,
        listener: PushListener
    ): PushOutcome {
        val exe = requireBinary(context)
        val args = listOf(
            exe.absolutePath, "--json", "push", path, targetWithChannel, "--userversion", userVersion
        )
        val process = start(context, args, apiKey)
        listener.onStarted(process)

        val tail = ArrayDeque<String>()
        process.inputStream.bufferedReader().forEachLine { raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEachLine
            val percent = progressOf(line)
            if (percent != null) {
                listener.onProgress(percent, "Uploading… ${percent.toInt()}%")
            } else {
                listener.onLine(line)
            }
            tail.addLast(line)
            if (tail.size > 20) tail.removeFirst()
        }
        val exit = process.waitFor()
        return PushOutcome(exit, tail.toList())
    }

    private fun progressOf(line: String): Double? {
        if (!line.startsWith("{")) return null
        return try {
            val json = JSONObject(line)
            if (json.optString("type") != "progress") return null
            val percentage = json.optDouble("percentage", Double.NaN)
            when {
                !percentage.isNaN() -> percentage.coerceIn(0.0, 100.0)
                json.has("progress") -> (json.getDouble("progress") * 100.0).coerceIn(0.0, 100.0)
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun requireBinary(context: Context): File =
        binary(context) ?: throw ButlerException("This build does not include Butler. Uploads are unavailable.")

    private fun homeDir(context: Context): File = File(context.filesDir, "butler-home").apply { mkdirs() }

    private fun start(context: Context, args: List<String>, apiKey: String?): Process {
        val builder = ProcessBuilder(args).redirectErrorStream(true)
        builder.directory(homeDir(context))
        builder.environment()["HOME"] = homeDir(context).absolutePath
        builder.environment()["TMPDIR"] = context.cacheDir.absolutePath
        if (apiKey != null) builder.environment()["BUTLER_API_KEY"] = apiKey
        return try {
            builder.start()
        } catch (e: IOException) {
            throw ButlerException("Android would not start Butler (${e.message ?: "unknown reason"}).")
        }
    }

    /**
     * Runs a short command and collects its output. Output is read after the process ends,
     * which is safe for version and status text (small output). Push uses streaming instead.
     */
    private fun capture(context: Context, args: List<String>, apiKey: String?): CommandResult {
        val process = start(context, args, apiKey)
        val finished = process.waitFor(CAPTURE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            throw ButlerException(
                "Butler did not finish within $CAPTURE_TIMEOUT_SECONDS seconds. Check the connection and try again."
            )
        }
        val lines = process.inputStream.bufferedReader().readLines().map { it.trim() }.filter { it.isNotEmpty() }
        return CommandResult(process.exitValue(), lines)
    }
}
