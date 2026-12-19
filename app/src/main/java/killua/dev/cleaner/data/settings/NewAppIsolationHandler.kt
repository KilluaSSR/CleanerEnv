package killua.dev.cleaner.data.settings

import android.content.Context
import killua.dev.arsenal.appmanager.auto.NewAppHandler
import killua.dev.arsenal.appmanager.auto.NewAppInfo
import killua.dev.arsenal.appmanager.auto.NewAppPolicy
import killua.dev.arsenal.appmanager.auto.SkipReason
import killua.dev.arsenal.appmanager.auto.skipNewApp
import killua.dev.arsenal.data.settings.SettingsStore
import killua.dev.arsenal.spi.annotation.SpiImpl
import killua.dev.cleaner.data.backend.RuleFileWriter
import killua.dev.cleaner.data.local.RuleDao
import killua.dev.cleaner.data.toDomain
import killua.dev.cleaner.data.toEntity
import killua.dev.cleaner.data.toParcel
import killua.dev.cleaner.domain.model.AppRule
import javax.inject.Inject

@SpiImpl
class NewAppIsolationHandler @Inject constructor(
    private val settings: SettingsStore,
    private val dao: RuleDao,
    private val files: RuleFileWriter,
) : NewAppHandler {
    override val policy = NewAppPolicy(
        includeSystemApps = false,
        enabled = settings.loadedGate(AppSettings.isolateNewApps),
    )

    override suspend fun onNewAppInstalled(context: Context, app: NewAppInfo) =
        publish(app, retry = false)

    override suspend fun onRetry(context: Context, app: NewAppInfo) =
        publish(app, retry = true)

    private suspend fun publish(app: NewAppInfo, retry: Boolean) {
        // Read inside the same publication lock as manual saves. Never upsert on retry.
        val published = files.write {
            val saved = dao.get(app.packageName, app.userId)
            val rule = if (retry) {
                saved?.toDomain() ?: skipNewApp(SkipReason.NO_SAVED_CONFIG)
            } else {
                if (saved != null) skipNewApp(SkipReason.ALREADY_CONFIGURED)
                AppRule.empty(app.packageName, app.userId)
                    .copy(enabled = true, handleProviders = true, allowGallery = true)
                    .also { dao.upsert(it.toEntity(System.currentTimeMillis())) }
            }
            rule.toParcel(settings.get(AppSettings.defaultLocation))
        }
        check(published) {
            "Failed to publish isolation rule for ${app.packageName}"
        }
    }
}
