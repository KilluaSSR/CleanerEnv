package killua.dev.cleaner.data.backend

import killua.dev.arsenal.core.di.ApplicationScope
import killua.dev.cleaner.di.CurrentUser
import killua.dev.cleaner.domain.WatchRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WatchFilePublisher @Inject constructor(
    @ApplicationScope private val scope: CoroutineScope,
    @CurrentUser private val userId: Int,
    private val shell: RootShell,
    private val watches: WatchRepository,
) {
    private val started = AtomicBoolean(false)

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            publishSnapshots(userId, shell.access, flowOf(Unit), watches.pendingPublications, watches::publish)
        }
    }
}
