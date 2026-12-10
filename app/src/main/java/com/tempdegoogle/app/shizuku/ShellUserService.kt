package com.tempdegoogle.app.shizuku

import androidx.annotation.Keep
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Runs inside Shizuku's privileged shell process (UID 2000 / ADB) to execute
 * reversible `pm` and `am` commands without root.
 */
class ShellUserService @Keep constructor() : IShellUserService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun setPackageEnabled(packageName: String, userId: Int, enable: Boolean): String {
        val args = buildPmCommandArgs(packageName, userId, enable)
            ?: return "EXIT=-1\nInvalid packageName or userId"
        return runProcess(args)
    }

    override fun setWorkProfileRunning(userId: Int, running: Boolean): String {
        val args = buildWorkProfileRunningArgs(userId, running)
            ?: return "EXIT=-1\nInvalid work profile userId (must be > 0)"
        return runProcess(args)
    }

    override fun removeWorkProfile(userId: Int): String {
        val args = buildRemoveWorkProfileArgs(userId)
            ?: return "EXIT=-1\nInvalid work profile userId (must be > 0)"
        return runProcess(args, timeoutSeconds = 20)
    }

    private fun runProcess(args: List<String>, timeoutSeconds: Long = 10): String {
        return try {
            val process = ProcessBuilder(args)
                .redirectErrorStream(true)
                .start()
            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return "EXIT=-2\nCommand timed out after ${timeoutSeconds}s"
            }
            val output = BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                reader.readText()
            }
            "EXIT=${process.exitValue()}\n$output".trim()
        } catch (e: Exception) {
            "EXIT=-1\n${e.message.orEmpty()}"
        }
    }

    companion object {
        private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z0-9_.]+$")

        internal fun buildPmCommandArgs(packageName: String, userId: Int, enable: Boolean): List<String>? {
            if (userId < 0 || !PACKAGE_NAME_REGEX.matches(packageName)) return null
            val subcommand = if (enable) "enable" else "disable-user"
            return listOf("pm", subcommand, "--user", userId.toString(), packageName)
        }

        internal fun buildWorkProfileRunningArgs(userId: Int, running: Boolean): List<String>? {
            if (userId <= 0) return null
            return if (running) {
                listOf("am", "start-user", userId.toString())
            } else {
                listOf("am", "stop-user", "-f", userId.toString())
            }
        }

        internal fun buildRemoveWorkProfileArgs(userId: Int): List<String>? {
            if (userId <= 0) return null
            return listOf("pm", "remove-user", "--wait", userId.toString())
        }
    }
}
