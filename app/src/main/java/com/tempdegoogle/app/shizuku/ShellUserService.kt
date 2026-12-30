package com.tempdegoogle.app.shizuku

import android.os.Build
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
        Thread {
            runCatching { Thread.sleep(100) }
            exitProcess(0)
        }.apply { isDaemon = true; start() }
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
        val args = buildRemoveWorkProfileArgs(userId, Build.VERSION.SDK_INT)
            ?: return "EXIT=-1\nInvalid work profile userId (must be > 0)"
        return runProcess(args, timeoutSeconds = 20)
    }

    private fun runProcess(args: List<String>, timeoutSeconds: Long = 10): String {
        var process: Process? = null
        return try {
            process = ProcessBuilder(args)
                .redirectErrorStream(true)
                .start()

            val sb = StringBuffer()
            val readerThread = Thread {
                runCatching {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        val buf = CharArray(2048)
                        var remaining = MAX_OUTPUT_CHARS
                        while (remaining > 0) {
                            val n = reader.read(buf, 0, minOf(buf.size, remaining))
                            if (n < 0) break
                            sb.append(buf, 0, n)
                            remaining -= n
                        }
                    }
                }
            }.apply { isDaemon = true; start() }

            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                process.waitFor(1, TimeUnit.SECONDS)
                runCatching { process.inputStream.close() }
                readerThread.join(500)
                return "EXIT=-2\nCommand timed out after ${timeoutSeconds}s"
            }

            readerThread.join(1000)
            "EXIT=${process.exitValue()}\n${sb.toString().trim()}".trim()
        } catch (e: Exception) {
            process?.destroyForcibly()
            "EXIT=-1\n${e.message.orEmpty()}"
        }
    }

    companion object {
        private const val MAX_OUTPUT_CHARS = 64 * 1024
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

        internal fun buildRemoveWorkProfileArgs(userId: Int, sdkInt: Int = Build.VERSION.SDK_INT): List<String>? {
            if (userId <= 0) return null
            return if (sdkInt >= Build.VERSION_CODES.R) {
                listOf("pm", "remove-user", "--wait", userId.toString())
            } else {
                listOf("pm", "remove-user", userId.toString())
            }
        }
    }
}
