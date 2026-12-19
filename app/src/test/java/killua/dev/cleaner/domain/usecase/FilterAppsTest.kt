package killua.dev.cleaner.domain.usecase

import killua.dev.cleaner.domain.model.AppEntry
import killua.dev.cleaner.domain.model.AppFilter
import killua.dev.cleaner.domain.model.AppScope
import killua.dev.cleaner.domain.model.StorageAccess
import org.junit.Assert.assertEquals
import org.junit.Test

class FilterAppsTest {
    @Test fun isolationOutranksLabelAfterStorageScopeAndPackageSearch() {
        val first = AppEntry("org.alpha", 0, "Alpha", "1", 1L, 34, false, true, StorageAccess.Media, false)
        val isolated = first.copy(packageName = "org.zeta", label = "Zeta", isolationEnabled = true)
        val system = isolated.copy(packageName = "org.sys", isSystemApp = true, isEnabled = false)
        val apps = listOf(first, isolated, system, first.copy(packageName = "org.none", storageAccess = StorageAccess.None))
        val filter = FilterApps()
        val query = AppFilter(onlyStorageApps = true, query = " ORG. ")
        assertEquals(listOf(isolated, first), filter(apps, query))
        assertEquals(listOf(isolated, system, first), filter(apps, query.copy(scope = AppScope.All, showDisabled = true)))
    }
}
