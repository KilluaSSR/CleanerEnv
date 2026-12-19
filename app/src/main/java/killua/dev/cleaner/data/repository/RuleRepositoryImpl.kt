package killua.dev.cleaner.data.repository

import killua.dev.arsenal.data.settings.SettingsStore
import killua.dev.cleaner.data.backend.PendingPublications
import killua.dev.cleaner.data.backend.RuleFileWriter
import killua.dev.cleaner.data.local.RuleDao
import killua.dev.cleaner.data.settings.AppSettings
import killua.dev.cleaner.data.toDomain
import killua.dev.cleaner.data.toEntity
import killua.dev.cleaner.data.toParcel
import killua.dev.cleaner.domain.Publication
import killua.dev.cleaner.domain.RuleRepository
import killua.dev.cleaner.domain.RuleUpdate
import killua.dev.cleaner.domain.model.AppRule
import killua.dev.cleaner.domain.model.StorageLocation
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RuleRepositoryImpl internal constructor(
    private val dao: RuleDao,
    private val files: RuleFileWriter,
    private val defaultLocation: suspend () -> StorageLocation,
) : RuleRepository {
    @Inject constructor(dao: RuleDao, files: RuleFileWriter, settings: SettingsStore) : this(dao, files, {
        settings.awaitLoaded()
        settings.get(AppSettings.defaultLocation)
    })

    private val pending = PendingPublications()
    override val pendingPublications = pending.state

    override fun observeAll(userId: Int): Flow<List<AppRule>> =
        dao.observeAll(userId).map { list -> list.map { it.toDomain() } }.distinctUntilChanged()

    override fun observeRule(packageName: String, userId: Int): Flow<AppRule> =
        dao.observe(packageName, userId)
            .map { it?.toDomain() ?: AppRule.empty(packageName, userId) }
            .distinctUntilChanged()

    override suspend fun get(packageName: String, userId: Int): AppRule =
        dao.get(packageName, userId)?.toDomain() ?: AppRule.empty(packageName, userId)

    override suspend fun update(
        packageName: String,
        userId: Int,
        transform: (AppRule?) -> AppRule,
    ): RuleUpdate = files.serialized {
        val saved = dao.get(packageName, userId)?.toDomain()
        val rule = transform(saved)
        require(rule.packageName == packageName && rule.userId == userId)
        if (rule == (saved ?: AppRule.empty(packageName, userId))) {
            return@serialized RuleUpdate(rule, Publication.Unchanged)
        }
        // Once the commit starts, always reach publication bookkeeping, even on screen close.
        withContext(NonCancellable) { dao.upsert(rule.toEntity(System.currentTimeMillis())) }
        publishRule(rule)
    }

    override suspend fun republish(packageName: String, userId: Int): RuleUpdate? = files.serialized {
        dao.get(packageName, userId)?.toDomain()?.let { publishRule(it) }
    }

    private suspend fun RuleFileWriter.Session.publishRule(rule: AppRule): RuleUpdate {
        val published = pending.attempt(rule.userId) {
            // A single successful edit must not clear another package's failed publication.
            if (rule.userId in pendingPublications.value) snapshot(rule.userId)
            else write(rule.toParcel(defaultLocation()))
        }
        return RuleUpdate(rule, if (published) Publication.Published else Publication.Pending)
    }

    override suspend fun publish(userId: Int): Boolean = files.serialized {
        pending.attempt(userId) { snapshot(userId) }
    }

    private suspend fun RuleFileWriter.Session.snapshot(userId: Int): Boolean {
        val location = defaultLocation()
        return replaceAll(userId, observeAll(userId).first().map { it.toParcel(location) })
    }
}
