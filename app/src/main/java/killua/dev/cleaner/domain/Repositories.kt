package killua.dev.cleaner.domain

import killua.dev.arsenal.core.paging.PageLoader
import killua.dev.cleaner.domain.model.AppEntry
import killua.dev.cleaner.domain.model.AppRule
import killua.dev.cleaner.domain.model.BundledModule
import killua.dev.cleaner.domain.model.FileEntry
import killua.dev.cleaner.domain.model.FileEvent
import killua.dev.cleaner.domain.model.ModuleInstallPlan
import killua.dev.cleaner.domain.model.MountRecord
import killua.dev.cleaner.domain.model.RuntimeState
import killua.dev.cleaner.domain.model.WatchHit
import killua.dev.cleaner.domain.model.WatchRule
import kotlinx.coroutines.flow.Flow
import java.io.InputStream

interface AppCatalog {
    fun observeApps(): Flow<List<AppEntry>>

    suspend fun refresh()

    suspend fun appOf(packageName: String): AppEntry?
}

interface RuleRepository {
    fun observeAll(userId: Int): Flow<List<AppRule>>

    fun observeRule(packageName: String, userId: Int): Flow<AppRule>

    suspend fun get(packageName: String, userId: Int): AppRule


    suspend fun save(rule: AppRule): Boolean
}

interface IsolationController {
    fun observeRuntime(): Flow<RuntimeState>

    fun observeConnected(): Flow<Boolean>

    suspend fun refresh()

    suspend fun ensureServer(): Boolean

    suspend fun stopServer()

    suspend fun restartApp(packageName: String, userId: Int): Boolean

    suspend fun bundledModule(): BundledModule?

    suspend fun moduleInstallPlan(): ModuleInstallPlan

    suspend fun installModule(): Boolean

    suspend fun enableModule(): Boolean

    suspend fun reboot()
}

interface IsolatedStorageRepository {
    suspend fun list(packageName: String, userId: Int, subPath: String): List<FileEntry>

    suspend fun analyze(packageName: String, userId: Int): List<FileEntry>

    fun media(packageName: String, userId: Int): Flow<PageLoader<FileEntry>>

    /** Caller owns the returned Binder-backed stream and must close it. */
    suspend fun openThumbnail(packageName: String, userId: Int, subPath: String): InputStream?

    suspend fun realFolders(userId: Int, subPath: String): List<String>?

    suspend fun isolatedFolders(packageName: String, userId: Int, subPath: String): List<String>?
}

interface WatchRepository {
    fun observeRules(userId: Int): Flow<List<WatchRule>>

    suspend fun get(id: String): WatchRule?

    suspend fun save(rule: WatchRule): Boolean

    suspend fun saveAll(rules: List<WatchRule>): Boolean

    suspend fun delete(rule: WatchRule)

    suspend fun deleteAll(rules: List<WatchRule>)

    fun observeEvents(ruleId: String, userId: Int): Flow<PageLoader<WatchHit>>

    suspend fun latestEvents(userId: Int): Map<String, WatchHit>

    suspend fun pending(userId: Int): Set<String>

    suspend fun clearEvents(ruleId: String, userId: Int)
}

interface FileHistoryRepository {
    fun observe(packageName: String, userId: Int): Flow<PageLoader<FileEvent>>

    fun observeLatestPerApp(userId: Int): Flow<PageLoader<FileEvent>>

    suspend fun clear(packageName: String?, userId: Int)

    suspend fun mountRecords(limit: Int = 0): List<MountRecord>
}
