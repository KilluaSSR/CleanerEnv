package killua.dev.cleaner.server

import android.os.FileObserver
import killua.dev.cleaner.ipc.FileEventParcel
import killua.dev.cleaner.ipc.IpcConstants
import killua.dev.cleaner.ipc.RuleParcel
import java.io.File

internal class FileMonitor(
    private val history: HistoryStore,
    private val hub: DirectoryWatchHub,
    private val onEvent: (FileEventParcel) -> Unit,
) {
    // Guard observer ownership and directory subscriptions with the same lock.
    private val watchers = mutableMapOf<String, RootObserver>()

    @Volatile
    var enabled: Boolean = false
        private set

    @Synchronized
    fun setEnabled(value: Boolean, rules: List<RuleParcel>) {
        enabled = value
        if (value) sync(rules) else stopAll()
    }

    @Synchronized
    fun sync(rules: List<RuleParcel>) {
        if (!enabled) return
        val wanted = rules.filter { it.enabled }.associate { rule ->
            val relative = IpcConstants.isolatedRelativeRoot(rule.packageName, rule.location)
            key(rule.packageName, rule.userId) to Watch(rule.packageName, rule.userId, File("/data/media/${rule.userId}/$relative"))
        }
        (watchers.keys - wanted.keys).forEach { stop(it) }
        wanted.forEach { (id, watch) ->
            val current = watchers[id]
            val exists = watch.root.isDirectory
            if (exists && current?.watch == watch) return@forEach
            stop(id)
            if (!exists) return@forEach
            val watcher = RootObserver(id, watch)
            if (watcher.startWatching()) watchers[id] = watcher
        }
    }

    @Synchronized
    fun stopAll() {
        watchers.keys.toList().forEach(::stop)
    }

    private fun stop(id: String) {
        watchers.remove(id)?.stopWatching()
    }

    private fun key(packageName: String, userId: Int) = "$userId/$packageName"

    private companion object {
        const val MODIFY_WINDOW_MS = 2_000L
    }

    private data class Watch(val packageName: String, val userId: Int, val root: File)

    private inner class RootObserver(private val id: String, val watch: Watch) {
        private val dirs = mutableSetOf<File>()
        private val lastModify = mutableMapOf<String, Long>()
        private val listener = DirectoryWatchHub.Listener(::handle)

        fun startWatching(): Boolean {
            // The root can disappear between sync's existence check and subscription.
            if (!hub.subscribe(watch.root, listener)) return false
            dirs.add(watch.root)
            watch.root.walkTopDown().filter { it.isDirectory }.forEach(::watchDir)
            return true
        }

        fun stopWatching() {
            dirs.forEach { hub.unsubscribe(it, listener) }
            dirs.clear()
        }

        private fun watchDir(dir: File) {
            if (dir !in dirs && hub.subscribe(dir, listener)) dirs.add(dir)
        }

        private fun handle(dir: File, event: Int, name: String) {
            val parcel = synchronized(this@FileMonitor) {
                // The hub may already have snapshotted this listener before stop().
                if (watchers[id] !== this || dir !in dirs) return
                prepareEvent(dir, event, name) ?: return
            }
            // Never hold the lifecycle lock across disk I/O or Binder callbacks.
            history.record(parcel)
            onEvent(parcel)
        }

        private fun prepareEvent(dir: File, event: Int, name: String): FileEventParcel? {
            if (event and DirectoryWatchHub.SELF_GONE != 0) {
                if (dir == watch.root) stop(id) else dirs.remove(dir)
                return null
            }
            val target = File(dir, name)
            val isDir = event and DirectoryWatchHub.IS_DIR != 0
            val type = eventTypeOf(event, isDir)
            if (type == 0) return null
            if (type == IpcConstants.EVENT_MODIFY) {
                val now = System.currentTimeMillis()
                val last = lastModify[target.path]
                if (last != null && now - last < MODIFY_WINDOW_MS) return null
                lastModify[target.path] = now
            }
            if (isDir && event and (FileObserver.CREATE or FileObserver.MOVED_TO) != 0) watchDir(target)
            val relative = target.relativeToOrSelf(watch.root).path
            return FileEventParcel(
                occurredAtMs = System.currentTimeMillis(),
                packageName = watch.packageName,
                userId = watch.userId,
                subPath = relative,
                type = type,
            )
        }
    }
}

internal fun eventTypeOf(event: Int, isDir: Boolean): Int = when {
    event and FileObserver.CREATE != 0 -> if (isDir) IpcConstants.EVENT_CREATE_DIR else IpcConstants.EVENT_CREATE
    event and FileObserver.DELETE != 0 -> if (isDir) IpcConstants.EVENT_DELETE_DIR else IpcConstants.EVENT_DELETE
    event and FileObserver.MODIFY != 0 -> IpcConstants.EVENT_MODIFY
    event and FileObserver.MOVED_FROM != 0 -> IpcConstants.EVENT_MOVED_FROM
    event and FileObserver.MOVED_TO != 0 -> IpcConstants.EVENT_MOVED_TO
    else -> 0
}
