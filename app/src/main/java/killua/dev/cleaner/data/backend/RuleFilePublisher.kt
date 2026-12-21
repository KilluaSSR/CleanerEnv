package killua.dev.cleaner.data.backend

import killua.dev.arsenal.core.di.ApplicationScope
import killua.dev.arsenal.data.settings.SettingsStore
import killua.dev.cleaner.data.settings.AppSettings
import killua.dev.cleaner.di.CurrentUser
import killua.dev.cleaner.domain.RuleRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RuleFilePublisher @Inject constructor(
    @ApplicationScope private val scope: CoroutineScope,
    @CurrentUser private val userId: Int,
    private val shell: RootShell,
    private val rules: RuleRepository,
    private val settings: SettingsStore,
) {
    private val started = AtomicBoolean(false)

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            settings.awaitLoaded()
            publishSnapshots(
                userId, shell.access, settings.flow(AppSettings.defaultLocation),
                rules.pendingPublications, rules::publish,
            )
        }
    }
}
