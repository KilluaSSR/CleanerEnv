package killua.dev.cleaner.data.repository

import killua.dev.cleaner.data.backend.RuleFileWriter
import killua.dev.cleaner.data.local.RuleDao
import killua.dev.cleaner.data.local.RuleEntity
import killua.dev.cleaner.domain.Publication
import killua.dev.cleaner.domain.model.AppRule
import killua.dev.cleaner.domain.model.StorageLocation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleRepositoryTest {
    private val pkg = "dev.example"
    private val dao = MemoryRules()

    private fun repository(write: suspend (String) -> Boolean) =
        RuleRepositoryImpl(dao, RuleFileWriter(write)) { StorageLocation.DataFolder }

    @Test
    fun `concurrent edits read the latest row inside the publication lock`() = runBlocking {
        withTimeout(5_000) {
            val release = CompletableDeferred<Unit>()
            val rules = repository { release.await(); true }
            val first = async(start = CoroutineStart.UNDISPATCHED) {
                rules.update(pkg, 0) { AppRule(pkg, 0, enabled = true) }
            }
            var transformed = false
            val second = async(start = CoroutineStart.UNDISPATCHED) {
                rules.update(pkg, 0) {
                    transformed = true
                    checkNotNull(it).copy(allowGallery = true)
                }
            }
            assertFalse(transformed)
            release.complete(Unit)
            first.await()
            second.await()
            assertEquals(AppRule(pkg, 0, enabled = true, allowGallery = true), rules.get(pkg, 0))
        }
    }

    @Test
    fun `failed install then manual edit retries latest saved values without another upsert`() = runBlocking {
        var available = false
        var payload = ""
        val rules = repository { payload = it; available }
        val installed = rules.update(pkg, 10) { AppRule(pkg, 10, enabled = true, allowGallery = true) }
        assertEquals(Publication.Pending, installed.publication)
        rules.update(pkg, 10) { checkNotNull(it).copy(enabled = false, handleProviders = true) }
        assertEquals(setOf(10), rules.pendingPublications.value)
        available = true
        assertNull(rules.republish(pkg, 0))
        assertEquals(Publication.Published, rules.republish(pkg, 10)?.publication)
        assertTrue(payload.contains("enabled=0\n"))
        assertTrue(payload.contains("providers=1\n"))
        assertTrue(payload.contains("gallery=1\n"))
        assertTrue(rules.pendingPublications.value.isEmpty())
        assertEquals(2, dao.upserts)
    }

    @Test
    fun `successful edit reconciles other pending packages and restart uses Room`() = runBlocking {
        var payload = ""
        val rules = repository { payload = it; dao.upserts > 1 }
        rules.update(pkg, 0) { AppRule(pkg, 0, enabled = true) }
        rules.update("dev.other", 0) { AppRule("dev.other", 0, allowGallery = true) }
        assertTrue(payload.contains(pkg) && payload.contains("dev.other"))
        assertTrue(rules.pendingPublications.value.isEmpty())
        val previous = payload
        val restarted = repository { payload = it; true }
        payload = ""
        assertTrue(restarted.publish(0))
        assertEquals(previous, payload)
        assertEquals(2, dao.upserts)
    }

    private class MemoryRules : RuleDao {
        private val rows = mutableMapOf<Pair<String, Int>, RuleEntity>()
        var upserts = 0

        override fun observeAll(userId: Int) = flowOf(rows.values.filter { it.userId == userId })
        override fun observe(packageName: String, userId: Int) = flowOf(rows[packageName to userId])
        override suspend fun get(packageName: String, userId: Int) = rows[packageName to userId]

        override suspend fun upsert(entity: RuleEntity) {
            upserts++
            rows[entity.packageName to entity.userId] = entity
        }
    }
}
