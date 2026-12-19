package killua.dev.cleaner.domain.usecase

import javax.inject.Inject
import killua.dev.arsenal.appmanager.AppQuery
import killua.dev.arsenal.appmanager.AppSort
import killua.dev.arsenal.appmanager.appLabelComparator
import killua.dev.arsenal.appmanager.appTextMatches
import killua.dev.arsenal.appmanager.applyAppQuery
import killua.dev.cleaner.domain.model.AppEntry
import killua.dev.cleaner.domain.model.AppFilter
import killua.dev.cleaner.domain.model.AppScope

/**
 * Builds this app's [AppQuery] from its own filter dimensions (scope, show-disabled,
 * storage-only, query + an isolation-first sort) and runs it through the framework
 * pipeline. Each dimension is just another predicate — adding one never requires an
 * ordering value.
 */
class FilterApps @Inject constructor() {

    operator fun invoke(apps: List<AppEntry>, filter: AppFilter): List<AppEntry> {
        val query = AppQuery<AppEntry>(
            text = filter.query,
            predicates = listOf(
                { app -> filter.scope == AppScope.All || !app.isSystemApp },
                { app -> filter.showDisabled || app.isEnabled },
                { app -> !filter.onlyStorageApps || app.requestsStorage },
            ),
            comparator = AppSort.PriorityFirst.comparator(appLabelComparator<AppEntry> { it.label }) {
                it.isolationEnabled
            },
        )
        return apps.applyAppQuery(query) { app, text ->
            appTextMatches(text, app.label, app.packageName)
        }
    }
}
