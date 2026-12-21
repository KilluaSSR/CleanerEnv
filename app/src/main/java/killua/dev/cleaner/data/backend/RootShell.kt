package killua.dev.cleaner.data.backend

import killua.dev.cleaner.domain.model.RootAccess
import killua.dev.arsenal.core.coroutine.DispatcherProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class ShellResult(val exitCode: Int, val stdout: String) {
    val isSuccess: Boolean get() = exitCode == 0

    companion object {
        const val UNAVAILABLE = -1
        const val TIMED_OUT = -2
    }
}

@Singleton
class RootShell @Inject constructor(private val dispatchers: DispatcherProvider) {

    private val _access = MutableStateFlow(RootAccess.Unknown)
    val access: StateFlow<RootAccess> = _access.asStateFlow()

    private val accessLock = Mutex()

    suspend fun run(script: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): ShellResult = withContext(dispatchers.io) {
        val process = try {
            ProcessBuilder(SU).start()
        } catch (_: IOException) {
            _access.value = RootAccess.Denied
            return@withContext ShellResult(ShellResult.UNAVAILABLE, "")
        }
        coroutineScope {
            val stdout = async(dispatchers.io) { process.inputStream.bufferedReader().readText() }
            val stderr = async(dispatchers.io) { process.errorStream.bufferedReader().readText() }
            runCatching {
                process.outputStream.bufferedWriter().use { writer ->
                    writer.write(script)
                    writer.newLine()
                    writer.write("exit")
                    writer.newLine()
                }
            }
            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) process.destroyForcibly()
            val result = ShellResult(if (finished) process.exitValue() else ShellResult.TIMED_OUT, stdout.await())
            stderr.await()
            result
        }
    }

    suspend fun ensureAccess(): Boolean = accessLock.withLock {
        if (_access.value == RootAccess.Granted) return@withLock true
        probeAccess() == RootAccess.Granted
    }

    suspend fun requestAccess(): RootAccess = accessLock.withLock {
        probeAccess()
    }

    private suspend fun probeAccess(): RootAccess {
        val result = run("id -u", ACCESS_TIMEOUT_MS)
        val access = if (result.isSuccess && result.stdout.trim() == "0") RootAccess.Granted else RootAccess.Denied
        _access.value = access
        return access
    }

    private companion object {
        const val SU = "su"
        const val DEFAULT_TIMEOUT_MS = 30_000L
        const val ACCESS_TIMEOUT_MS = 60_000L
    }
}
