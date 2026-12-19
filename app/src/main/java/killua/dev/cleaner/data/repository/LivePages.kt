package killua.dev.cleaner.data.repository

import android.os.RemoteException
import killua.dev.arsenal.core.paging.PageLoader
import killua.dev.cleaner.data.backend.ServerConnection
import killua.dev.cleaner.ipc.FileEventParcel
import killua.dev.cleaner.ipc.IFileEventListener
import killua.dev.cleaner.ipc.IIsolationDaemon
import killua.dev.cleaner.ipc.WatchEventParcel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Paging loads run in a different coroutine from the flow that owns the listener.
// Serialize the first load with disposal, including cancellation during Binder IPC.
internal class ListenerLease(
    private val io: CoroutineDispatcher,
    private val register: () -> Unit,
    private val unregister: () -> Unit,
) {
    private var registered = false
    private var closed = false

    @Synchronized
    fun ensureRegistered() {
        check(!closed)
        if (!registered) {
            register()
            registered = true
        }
    }

    suspend fun close() = withContext(NonCancellable + io) {
        synchronized(this@ListenerLease) {
            if (!closed) {
                closed = true
                // A failed transaction may have registered before the reply was lost.
                try {
                    unregister()
                } catch (_: RemoteException) {
                    // The remote process has already gone away.
                }
            }
        }
    }
}

// Emit a new Binder snapshot loader on reconnect, clear or a batch of events.
// Paging, cache eviction and refresh positioning belong to ArsenalDevKit.
internal fun <T : Any> ServerConnection.snapshots(
    clears: StateFlow<Int>? = null,
    file: ((FileEventParcel) -> Boolean)? = null,
    watch: ((WatchEventParcel) -> Boolean)? = null,
    snapshot: (IIsolationDaemon) -> PageLoader<T>,
): Flow<PageLoader<T>> = channelFlow {
    server.collectLatest { service ->
        if (service == null) {
            send(PageLoader { _, _ -> emptyList() })
            return@collectLatest
        }
        val changes = Channel<Unit>(Channel.CONFLATED)
        val listener = if (file == null && watch == null) null else object : IFileEventListener.Stub() {
            override fun onFileEvent(event: FileEventParcel) {
                if (file?.invoke(event) == true) changes.trySend(Unit)
            }

            override fun onWatchEvent(event: WatchEventParcel) {
                if (watch?.invoke(event) == true) changes.trySend(Unit)
            }
        }
        val lease = listener?.let {
            ListenerLease(
                io = dispatchers.io,
                register = { service.registerFileEventListener(it) },
                unregister = { service.unregisterFileEventListener(it) },
            )
        }
        suspend fun publishSnapshot() {
            val reader by lazy {
                // Registration failures go through Paging's normal error/retry path.
                lease?.ensureRegistered()
                snapshot(service)
            }
            send(PageLoader { page, size ->
                withContext(dispatchers.io) { reader.load(page, size) }
            })
        }
        try {
            coroutineScope {
                if (clears != null) launch { clears.drop(1).collect { publishSnapshot() } }
                publishSnapshot()
                if (listener != null) {
                    for (signal in changes) {
                        delay(500)
                        changes.tryReceive()
                        publishSnapshot()
                    }
                }
            }
        } finally {
            changes.close()
            lease?.close()
        }
    }
}
