package killua.dev.cleaner.data.repository

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenerLeaseTest {
    @Test
    fun cancellationDuringRegistrationStillUnregistersOnce() = runBlocking {
        val entered = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val calls = mutableListOf<String>()
        val lease = ListenerLease(
            io = Dispatchers.IO,
            register = {
                entered.countDown()
                check(finish.await(5, TimeUnit.SECONDS))
                calls.add("register")
            },
            unregister = { calls.add("unregister") },
        )
        val owner = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                lease.close()
            }
        }
        val load = launch(Dispatchers.IO) { lease.ensureRegistered() }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        owner.cancel()
        kotlinx.coroutines.yield()
        finish.countDown()
        withTimeout(5_000) {
            load.join()
            owner.join()
        }
        assertEquals(listOf("register", "unregister"), calls)
        lease.close()
        assertThrows(IllegalStateException::class.java) { lease.ensureRegistered() }
        assertEquals(2, calls.size)
    }

    @Test
    fun retryAndSubsequentSnapshotsShareOneRegistration() = runBlocking {
        var attempts = 0
        var releases = 0
        val lease = ListenerLease(Dispatchers.IO, { check(++attempts > 1) }, { releases++ })
        assertThrows(IllegalStateException::class.java) { lease.ensureRegistered() }
        repeat(20) { lease.ensureRegistered() }
        lease.close()
        assertEquals(2, attempts)
        assertEquals(1, releases)
    }
}
