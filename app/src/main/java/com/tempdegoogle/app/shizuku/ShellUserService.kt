package com.tempdegoogle.app.shizuku

import androidx.annotation.Keep
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Runs inside Shizuku's privileged shell process (UID 2000 / ADB) to execute
 * reversible `pm disable-user` and `pm enable` commands without root.
 */
class ShellUserService @Keep constructor() : IShellUserService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun setPackageEnabled(packageName: String, userId: Int, enable: Boolean): String {
        val args = buildPmCommandArgs(packageName, userId, enable)
            ?: return "EXIT=-1\nInvalid packageName or userId"
        return try {
            val process = ProcessBuilder(args)
                .redirectErrorStream(true)
                .start()
            val finished = process.waitFor(10, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return "EXIT=-2\nCommand timed out after 10s"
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
    }
}
