package killua.dev.cleaner.data.repository

import android.content.Context
import android.os.ParcelFileDescriptor
import killua.dev.arsenal.core.coroutine.DispatcherProvider
import killua.dev.arsenal.core.paging.PageLoader
import kotlinx.coroutines.flow.Flow
import dagger.hilt.android.qualifiers.ApplicationContext
import killua.dev.arsenal.permission.hasAllFilesAccess
import killua.dev.cleaner.data.backend.ServerConnection
import killua.dev.cleaner.data.toDomain
import killua.dev.cleaner.domain.IsolatedStorageRepository
import killua.dev.cleaner.domain.model.FileEntry
import killua.dev.cleaner.ipc.RuleFileCodec
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class IsolatedStorageRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val daemonLink: ServerConnection,
    private val dispatchers: DispatcherProvider,
) : IsolatedStorageRepository {

    override suspend fun list(packageName: String, userId: Int, subPath: String): List<FileEntry> =
        daemonLink.call { it.listIsolated(packageName, userId, subPath) }.orEmpty().map { it.toDomain() }

    override suspend fun analyze(packageName: String, userId: Int): List<FileEntry> =
        daemonLink.call { it.analyzeIsolated(packageName, userId) }.orEmpty().map { it.toDomain() }

    override fun media(packageName: String, userId: Int): Flow<PageLoader<FileEntry>> =
        daemonLink.snapshots { server ->
            val pages = server.listIsolatedMedia(packageName, userId)
            PageLoader { page, size -> pages.load(page * size, size).map { it.toDomain() } }
        }

    override suspend fun realFolders(userId: Int, subPath: String): List<String>? =
        localFolders(userId, subPath) ?: daemonLink.call { it.listRealFolders(userId, subPath) }

    override suspend fun isolatedFolders(packageName: String, userId: Int, subPath: String): List<String>? =
        daemonLink.call { it.listIsolated(packageName, userId, subPath) }
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.map { it.name }
            ?.sortedWith(String.CASE_INSENSITIVE_ORDER)

    private suspend fun localFolders(userId: Int, subPath: String): List<String>? = withContext(dispatchers.io) {
        if (!context.hasAllFilesAccess()) return@withContext null
        val relative = if (subPath.isEmpty()) "" else RuleFileCodec.normalizeRelativePath(subPath) ?: return@withContext null
        if (APP_PRIVATE_DIRS.any { relative == it || relative.startsWith("$it/") }) return@withContext null
        File("$SHARED_STORAGE/$userId", relative)
            .listFiles { file -> file.isDirectory && !file.name.startsWith(".") }
            ?.map { it.name }
            ?.sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

    override suspend fun openThumbnail(packageName: String, userId: Int, subPath: String): InputStream? {
        // call() changes dispatcher: cancellation may discard its return value after Binder opened the fd.
        var pending: ParcelFileDescriptor? = null
        try {
            daemonLink.call { pending = it.openIsolated(packageName, userId, subPath) }
            currentCoroutineContext().ensureActive()
            val descriptor = pending ?: return null
            return ParcelFileDescriptor.AutoCloseInputStream(descriptor).also { pending = null }
        } finally {
            pending?.close()
        }
    }

    private companion object {
        const val SHARED_STORAGE = "/storage/emulated"
        val APP_PRIVATE_DIRS = listOf("Android/data", "Android/obb")
    }
}
