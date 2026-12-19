package killua.dev.cleaner.data.settings

import android.content.Context
import killua.dev.arsenal.appmanager.auto.NewAppHandler
import killua.dev.arsenal.appmanager.auto.NewAppInfo
import killua.dev.arsenal.data.settings.SettingsStore
import killua.dev.arsenal.spi.annotation.SpiImpl
import killua.dev.cleaner.domain.RuleRepository
import javax.inject.Inject

@SpiImpl
class NewAppIsolationHandler @Inject constructor(
    private val settings: SettingsStore,
    private val rules: RuleRepository,
) : NewAppHandler {
    override suspend fun onNewAppInstalled(context: Context, app: NewAppInfo) {
        if (app.applicationInfo == null || app.isSystemApp) return
        // 启动补偿可能早于设置加载完成。
        settings.awaitLoaded()
        if (!settings.get(AppSettings.isolateNewApps)) return

        val rule = rules.get(app.packageName, app.userId)
        check(rules.save(rule.copy(enabled = true, handleProviders = true, allowGallery = true))) {
            "Failed to publish isolation rule for ${app.packageName}"
        }
    }
}
