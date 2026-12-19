package killua.dev.cleaner.data.settings

import android.content.Context
import killua.dev.arsenal.appmanager.auto.NewAppHandler
import killua.dev.arsenal.appmanager.auto.NewAppInfo
import killua.dev.arsenal.appmanager.auto.NewAppPolicy
import killua.dev.arsenal.appmanager.auto.SkipReason
import killua.dev.arsenal.appmanager.auto.skipNewApp
import killua.dev.arsenal.data.settings.SettingsStore
import killua.dev.arsenal.spi.annotation.SpiImpl
import killua.dev.cleaner.domain.Publication
import killua.dev.cleaner.domain.RuleRepository
import killua.dev.cleaner.domain.model.AppRule
import javax.inject.Inject

@SpiImpl
class NewAppIsolationHandler @Inject constructor(
    settings: SettingsStore,
    private val rules: RuleRepository,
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
        val result = if (retry) {
            rules.republish(app.packageName, app.userId) ?: skipNewApp(SkipReason.NO_SAVED_CONFIG)
        } else {
            rules.update(app.packageName, app.userId) { saved ->
                if (saved != null) skipNewApp(SkipReason.ALREADY_CONFIGURED)
                AppRule.empty(app.packageName, app.userId)
                    .copy(enabled = true, handleProviders = true, allowGallery = true)
            }
        }
        check(result.publication == Publication.Published) {
            "Failed to publish isolation rule for ${app.packageName}"
        }
    }
}
