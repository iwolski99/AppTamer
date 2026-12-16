package com.apptamer.app

import android.os.ParcelFileDescriptor
import kotlin.system.exitProcess

/**
 * Runs inside a separate process that Shizuku starts with ADB-shell privileges.
 * It has no Android Context; it just executes commands.
 */
class ShellService : IShellService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun run(command: String): ParcelFileDescriptor {
        val pipe = ParcelFileDescriptor.createPipe()
        val readEnd = pipe[0]
        val writeEnd = pipe[1]
        Thread {
            ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { out ->
                try {
                    val proc = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
                    proc.inputStream.use { it.copyTo(out) }
                    proc.waitFor()
                } catch (t: Throwable) {
                    out.write("ERROR: ${t.message}".toByteArray())
                }
            }
        }.start()
        return readEnd
    }
}
