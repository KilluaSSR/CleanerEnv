package killua.dev.cleaner.ui.components

import killua.dev.arsenal.core.paging.PageLoader
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class SnapshotBindingTest {
    @Test
    fun initialLoadWaitsForBinderAndUpdatesRefreshTheSdkLoader() = runBlocking {
        withTimeout(5_000) {
            val snapshots = Channel<PageLoader<String>>()
            val refreshes = Channel<Unit>(2)
            val loader = snapshots.receiveAsFlow().bindSnapshots(this) { refreshes.trySend(Unit) }
            val initial = async { loader.load(0, 24) }
            snapshots.send(PageLoader { page, size -> listOf("a:$page:$size") })
            assertEquals(listOf("a:0:24"), initial.await())
            snapshots.send(PageLoader { page, size -> listOf("b:$page:$size") })
            snapshots.close()
            refreshes.receive()
            assertEquals(listOf("b:3:24"), loader.load(3, 24))
            assertEquals(false, refreshes.tryReceive().isSuccess)
        }
    }
}
