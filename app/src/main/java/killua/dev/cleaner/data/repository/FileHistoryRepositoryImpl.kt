package killua.dev.cleaner.data.repository

import killua.dev.arsenal.core.paging.PageLoader
import killua.dev.cleaner.data.backend.ServerConnection
import killua.dev.cleaner.data.toDomain
import killua.dev.cleaner.domain.FileHistoryRepository
import killua.dev.cleaner.domain.model.FileEvent
import killua.dev.cleaner.domain.model.MountRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FileHistoryRepositoryImpl @Inject constructor(
    private val daemonLink: ServerConnection,
) : FileHistoryRepository {

    private val invalidations = MutableStateFlow(0)

    override fun observe(packageName: String, userId: Int): Flow<PageLoader<FileEvent>> =
        daemonLink.snapshots(invalidations, file = { it.userId == userId && it.packageName == packageName }) { server ->
            val pages = server.queryFileEvents(packageName, userId)
            PageLoader { page, size -> pages.load(page * size, size).map { it.toDomain() } }
        }

    override fun observeLatestPerApp(userId: Int): Flow<PageLoader<FileEvent>> =
        daemonLink.snapshots(invalidations, file = { it.userId == userId }) { server ->
            val pages = server.latestFileEvents(userId)
            PageLoader { page, size -> pages.load(page * size, size).map { it.toDomain() } }
        }

    override suspend fun clear(packageName: String?, userId: Int) {
        daemonLink.call { it.clearFileEvents(packageName, userId) }
        invalidations.update { it + 1 }
    }

    override suspend fun mountRecords(limit: Int): List<MountRecord> =
        daemonLink.call { it.getMountRecords(limit) }.orEmpty().map { it.toDomain() }
}
