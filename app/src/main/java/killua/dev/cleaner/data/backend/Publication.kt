package killua.dev.cleaner.data.backend

import killua.dev.arsenal.logging.ArsenalLog
import killua.dev.cleaner.domain.model.RootAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update

/** Only called under the repository's publication lock. Never queue a stale payload. */
internal class PendingPublications {
    private val users = MutableStateFlow<Set<Int>>(emptySet())
    val state = users.asStateFlow()

    suspend fun attempt(userId: Int, write: suspend () -> Boolean): Boolean {
        var published = false
        try {
            published = write()
            return published
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            ArsenalLog.w("Publication", "Snapshot for user $userId failed: $failure")
            return false
        } finally {
            users.update { if (published) it - userId else it + userId }
        }
    }
}

internal fun <T> publicationTriggers(access: Flow<RootAccess>, changes: Flow<T>): Flow<T> =
    combine(access, changes) { grant, value -> grant to value }
        .distinctUntilChanged()
        .filter { it.first == RootAccess.Granted }
        .map { it.second }

/** A new process always reconciles the current user's entire Room snapshot on first grant. */
internal suspend fun <T> publishSnapshots(
    userId: Int,
    access: StateFlow<RootAccess>,
    changes: Flow<T>,
    pending: StateFlow<Set<Int>>,
    publish: suspend (Int) -> Boolean,
) {
    val retries = flow {
        var backoff = 2_000L
        while (true) {
            if (access.value != RootAccess.Granted || pending.value.isEmpty()) {
                backoff = 2_000L
                combine(access, pending) { grant, users -> grant == RootAccess.Granted && users.isNotEmpty() }
                    .first { it }
            }
            delay(backoff)
            emit(emptySet<Int>())
            backoff = (backoff * 2).coerceAtMost(60_000L)
        }
    }
    val reconciliations = publicationTriggers(access, changes).map { setOf(userId) }
    merge(reconciliations, retries).collect { requested ->
        for (id in pending.value + requested) {
            if (access.value != RootAccess.Granted) break
            if (!publish(id)) ArsenalLog.w("Publication", "Snapshot pending for user $id")
        }
    }
}
