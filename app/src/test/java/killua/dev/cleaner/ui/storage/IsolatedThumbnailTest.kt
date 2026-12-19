package killua.dev.cleaner.ui.storage

import killua.dev.cleaner.domain.model.FileEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class IsolatedThumbnailTest {
    @Test
    fun cacheSeparatesUsersPackagesPathsVersionsAndDimensions() {
        val entry = FileEntry("a.jpg", "DCIM/1:a.jpg", false, 42L, 123L, 0)
        val model = IsolatedThumbnail(0, "dev.example", entry, 160)
        val requests = listOf(
            model,
            model.copy(userId = 10),
            model.copy(packageName = "dev.other"),
            model.copy(entry = entry.copy(subPath = "Pictures/1:a.jpg")),
            model.copy(entry = entry.copy(lastModified = 124L)),
            model.copy(entry = entry.copy(size = 43L)),
            model.copy(sizePx = 320),
        )
        assertEquals(requests.size, requests.map { it.cacheKey }.distinct().size)
        assertEquals(model.cacheKey, model.copy(entry = entry.copy()).cacheKey)
    }

    @Test
    fun coilOwnsStreamUntilSourceCloses() = runBlocking {
        val stream = TrackingStream()
        val result = IsolatedThumbnailFetcher(FileSystem.SYSTEM) { stream }.fetch()
        result.source.use {
            assertFalse(stream.closed)
            assertEquals(42.toByte(), it.source().readByte())
        }
        assertTrue(stream.closed)
    }

    @Test
    fun cancellationDuringOpenClosesStreamBeforeHandoff() = runBlocking {
        val stream = TrackingStream()
        val job = launch {
            val fetcher = IsolatedThumbnailFetcher(FileSystem.SYSTEM) {
                currentCoroutineContext().cancel()
                stream
            }
            assertTrue(runCatching { fetcher.fetch() }.exceptionOrNull() is CancellationException)
        }
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(stream.closed)
    }

    @Test
    fun missingDescriptorFailsWithoutFallback() = runBlocking {
        val fetcher = IsolatedThumbnailFetcher(FileSystem.SYSTEM) { null }
        assertTrue(runCatching { fetcher.fetch() }.exceptionOrNull() is IOException)
    }

    private class TrackingStream : ByteArrayInputStream(byteArrayOf(42)) {
        var closed = false
        override fun close() {
            closed = true
            super.close()
        }
    }
}
