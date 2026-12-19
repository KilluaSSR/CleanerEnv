package killua.dev.cleaner.data.backend

import killua.dev.cleaner.domain.model.RootAccess
import killua.dev.cleaner.ipc.IpcConstants
import killua.dev.cleaner.ipc.RuleFileCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RulePublicationTest {
    @Test
    fun `pending users retry without waiting for another grant`() = runBlocking {
        withTimeout(5_000) {
            val pending = MutableStateFlow<Set<Int>>(emptySet())
            val started = CompletableDeferred<Unit>()
            val retried = CompletableDeferred<Int>()
            val publisher = launch {
                publishSnapshots(0, MutableStateFlow(RootAccess.Granted), flowOf(Unit), pending) { id ->
                    if (id == 0) started.complete(Unit) else retried.complete(id)
                    true
                }
            }
            started.await()
            pending.value = setOf(10)
            assertEquals(10, retried.await())
            publisher.cancelAndJoin()
        }
    }

    @Test
    fun `both snapshot publishers fire again after denial with unchanged settings`() = runBlocking {
        val grants = flowOf(
            RootAccess.Unknown, RootAccess.Granted, RootAccess.Granted,
            RootAccess.Denied, RootAccess.Granted,
        )
        assertEquals(2, publicationTriggers(grants, flowOf(Unit)).toList().size)
        assertEquals(2, publicationTriggers(grants, flowOf("same location")).toList().size)
        assertTrue(publicationTriggers(flowOf(RootAccess.Denied), flowOf(1, 2)).toList().isEmpty())
    }

    @Test
    fun `save cannot touch Room during a snapshot and cancellation releases the lock`() = runBlocking {
        val writer = RuleFileWriter { error("No file writes expected") }
        val snapshot = launch(start = CoroutineStart.UNDISPATCHED) {
            writer.serialized { awaitCancellation() }
        }
        var saving = false
        val save = launch(start = CoroutineStart.UNDISPATCHED) {
            writer.serialized {
                saving = true
                throw CancellationException("Stop before invoking the root shell")
            }
        }
        assertFalse(saving)
        snapshot.cancelAndJoin()
        withTimeout(5_000) { save.join() }
        assertTrue(saving)
    }

    @Test
    fun `rule and watch scripts clean up their own temporary file on failure`() {
        val rule = RuleFileCodec.decode("dev.example", 0, "enabled=1")
        val scripts = listOf(
            RuleFileScript.write(listOf(rule)) to IpcConstants.ruleFile(0, rule.packageName),
            WatchFileScript.write(0, emptyList()) to IpcConstants.watchFile(0),
        )
        for ((script, target) in scripts) {
            assertTrue(script.contains("tmp=\$(mktemp '$target.tmp.XXXXXX')"))
            assertTrue(script.contains("trap 'rm -f \"\$tmp\"' EXIT\ncat > \"\$tmp\""))
            assertTrue(script.contains("mv -f \"\$tmp\" '$target'\ntrap - EXIT"))
        }
    }
}
