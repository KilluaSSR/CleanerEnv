package killua.dev.cleaner.server

import killua.dev.cleaner.ipc.FileEventParcel
import killua.dev.cleaner.ipc.IpcConstants
import java.io.File

internal class HistoryStore {

    private val logs = EventLogs(File(IpcConstants.HISTORY_DIR), ::parse)

    fun record(event: FileEventParcel) =
        logs.append(event.packageName, event.userId, event.occurredAtMs, event.type, event.subPath)

    fun query(packageName: String, userId: Int) = logs.snapshot(packageName, userId)

    fun latest(userId: Int) = logs.latest(userId).sortedByDescending { it.occurredAtMs }.pages()

    fun clear(packageName: String?, userId: Int) = logs.clear(packageName, userId)

    private fun parse(line: String, packageName: String, userId: Int): FileEventParcel? {
        val first = line.indexOf('\t')
        val second = line.indexOf('\t', first + 1)
        if (first !in 1..<second) return null
        return FileEventParcel(
            occurredAtMs = line.substring(0, first).toLongOrNull() ?: return null,
            packageName = packageName,
            userId = userId,
            subPath = line.substring(second + 1),
            type = line.substring(first + 1, second).toIntOrNull() ?: return null,
        )
    }
}
