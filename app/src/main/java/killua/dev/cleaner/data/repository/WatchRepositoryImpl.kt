package killua.dev.cleaner.data.repository

import killua.dev.arsenal.core.paging.PageLoader
import killua.dev.cleaner.data.backend.PendingPublications
import killua.dev.cleaner.data.backend.ServerConnection
import killua.dev.cleaner.data.backend.WatchFileWriter
import killua.dev.cleaner.data.local.WatchRuleDao
import killua.dev.cleaner.data.toDomain
import killua.dev.cleaner.data.toEntity
import killua.dev.cleaner.data.toSpec
import killua.dev.cleaner.domain.WatchRepository
import killua.dev.cleaner.domain.model.WatchHit
import killua.dev.cleaner.domain.model.WatchRule
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WatchRepositoryImpl @Inject constructor(
    private val dao: WatchRuleDao,
    private val files: WatchFileWriter,
    private val daemonLink: ServerConnection,
) : WatchRepository {

    private val publication = Mutex()
    private val unpublished = PendingPublications()
    override val pendingPublications = unpublished.state
    private val invalidations = MutableStateFlow(0)

    override fun observeRules(userId: Int): Flow<List<WatchRule>> =
        dao.observeAll(userId).map { rules -> rules.map { it.toDomain() } }

    override suspend fun get(id: String): WatchRule? = dao.get(id)?.toDomain()

    override suspend fun save(rule: WatchRule): Boolean = saveAll(listOf(rule))

    override suspend fun setEnabled(userId: Int, ids: Set<String>, enabled: Boolean): Pair<Int, Boolean> =
        publication.withLock {
            val changed = dao.all(userId).filter { it.id in ids && it.enabled != enabled }
            if (changed.isEmpty()) return@withLock 0 to (userId !in pendingPublications.value)
            withContext(NonCancellable) { dao.upsert(changed.map { it.copy(enabled = enabled) }) }
            changed.size to publishLocked(userId)
        }

    override suspend fun saveAll(rules: List<WatchRule>): Boolean {
        if (rules.isEmpty()) return true
        return publication.withLock {
            withContext(NonCancellable) { dao.upsert(rules.map { it.toEntity() }) }
            rules.map { it.userId }.distinct().map { publishLocked(it) }.all { it }
        }
    }

    override suspend fun delete(rule: WatchRule) = deleteAll(listOf(rule))

    override suspend fun deleteAll(rules: List<WatchRule>) {
        if (rules.isEmpty()) return
        publication.withLock {
            withContext(NonCancellable) { dao.delete(rules.map { it.toEntity() }) }
            rules.map { it.userId }.distinct().forEach { publishLocked(it) }
        }
        daemonLink.call { server -> rules.forEach { server.clearWatchEvents(it.id, it.userId) } }
        invalidations.update { it + 1 }
    }

    override suspend fun publish(userId: Int): Boolean = publication.withLock { publishLocked(userId) }

    private suspend fun publishLocked(userId: Int): Boolean = unpublished.attempt(userId) {
        val written = files.write(userId, dao.all(userId).map { it.toDomain().toSpec() })
        if (written) daemonLink.call { it.reloadWatches(userId) }
        written
    }

    override fun observeEvents(ruleId: String, userId: Int): Flow<PageLoader<WatchHit>> =
        daemonLink.snapshots(invalidations, watch = { it.ruleId == ruleId && it.userId == userId }) { server ->
            val pages = server.queryWatchEvents(ruleId, userId)
            PageLoader { page, size -> pages.load(page * size, size).map { it.toDomain() } }
        }

    override suspend fun latestEvents(userId: Int): Map<String, WatchHit> {
        val ids = dao.all(userId).map { it.id }
        return daemonLink.call { server ->
            ids.mapNotNull { id -> server.queryWatchEvents(id, userId).load(0, 1).firstOrNull()?.let { id to it.toDomain() } }.toMap()
        }.orEmpty()
    }

    override suspend fun pending(userId: Int): Set<String> =
        daemonLink.call { it.pendingWatches(userId) }.orEmpty().toSet()

    override suspend fun clearEvents(ruleId: String, userId: Int) {
        daemonLink.call { it.clearWatchEvents(ruleId, userId) }
        invalidations.update { it + 1 }
    }
}
