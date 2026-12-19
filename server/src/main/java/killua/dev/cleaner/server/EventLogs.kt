package killua.dev.cleaner.server

import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import killua.dev.cleaner.ipc.IpcConstants

internal fun interface Pages<T> {
    fun load(offset: Int, limit: Int): List<T>
}

internal fun <T> List<T>.pages(): Pages<T> = Pages { offset, limit ->
    val start = offset.coerceIn(0, size)
    subList(start, start + limit.coerceIn(0, IpcConstants.PAGE_SIZE).coerceAtMost(size - start))
}

// Keep the existing TSV format. Only active logs are indexed in memory.
// A snapshot captures a prefix of an append-only buffer; compaction replaces
// the entire buffer so an in-flight reader never shifts to a different page.
internal class EventLogs<T : Any>(
    private val directory: File,
    private val parse: (String, String, Int) -> T?,
) {
    private val cache = object : LinkedHashMap<File, ArrayList<T>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<File, ArrayList<T>>) = size > 8
    }
    // Only populated for users that opened the per-app summary. Do not rescan
    // every app's log whenever one app produces an event.
    private val latestByUser = mutableMapOf<Int, MutableMap<String, T>>()

    private fun file(id: String, userId: Int) = File(directory, "$userId/$id.log")

    @Synchronized
    fun append(id: String, userId: Int, time: Long, type: Int, path: String) {
        val file = file(id, userId)
        file.parentFile?.mkdirs()
        val line = "$time\t$type\t${path.replace('\n', ' ').replace('\r', ' ')}"
        val bytes = "$line\n".toByteArray()
        if (file.length() + bytes.size > MAX_BYTES) compact(file)
        file.appendBytes(bytes)
        val rows = cache[file]
        val latest = latestByUser[userId]
        if (rows != null || latest != null) {
            val event = parse(line, id, userId) ?: return
            rows?.add(event)
            latest?.put(id, event)
        }
    }

    @Synchronized
    fun snapshot(id: String, userId: Int): Pages<T> {
        val file = file(id, userId)
        if (!file.exists()) return emptyList<T>().pages()
        if (file.length() > MAX_BYTES) compact(file)
        val rows = cache.getOrPut(file) {
            file.useLines { lines -> lines.mapNotNullTo(ArrayList()) { parse(it, id, userId) } }
        }
        val end = rows.size
        return Pages { offset, limit ->
            synchronized(this) {
                val until = end - offset.coerceIn(0, end)
                val count = limit.coerceIn(0, IpcConstants.PAGE_SIZE).coerceAtMost(until)
                List(count) { rows[until - 1 - it] }
            }
        }
    }

    @Synchronized
    fun latest(userId: Int): List<T> = latestByUser.getOrPut(userId) {
        val summary = mutableMapOf<String, T>()
        File(directory, "$userId").listFiles().orEmpty().filter { it.extension == "log" }.forEach { file ->
            val id = file.nameWithoutExtension
            val event = cache[file]?.lastOrNull() ?: tail(file, 8192).lineSequence()
                .mapNotNull { parse(it, id, userId) }.lastOrNull()
            if (event != null) summary[id] = event
        }
        summary
    }.values.toList()

    @Synchronized
    fun clear(id: String?, userId: Int) {
        if (id == null) {
            val parent = File(directory, "$userId")
            latestByUser.remove(userId)
            cache.keys.removeAll { it.parentFile == parent }
            parent.deleteRecursively()
        } else {
            val target = file(id, userId)
            latestByUser[userId]?.remove(id)
            cache.remove(target)
            target.delete()
        }
    }

    private fun compact(file: File) {
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(tail(file, MAX_BYTES / 2))
        Files.move(tmp.toPath(), file.toPath(), ATOMIC_MOVE)
        cache.remove(file)
    }

    private fun tail(file: File, bytes: Int): String = RandomAccessFile(file, "r").use { input ->
        val start = (input.length() - bytes).coerceAtLeast(0)
        input.seek(start)
        val data = ByteArray((input.length() - start).toInt())
        input.readFully(data)
        // Skip a partial first record, including any partial UTF-8 code point.
        val from = if (start == 0L) 0 else data.indexOf('\n'.code.toByte()).let { if (it < 0) data.size else it + 1 }
        String(data, from, data.size - from, Charsets.UTF_8)
    }

    private companion object {
        const val MAX_BYTES = 256 * 1024
    }
}
