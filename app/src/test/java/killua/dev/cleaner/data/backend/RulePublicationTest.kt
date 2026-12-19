package killua.dev.cleaner.data.backend

import killua.dev.arsenal.core.coroutine.DefaultDispatcherProvider
import killua.dev.cleaner.ipc.IpcConstants
import killua.dev.cleaner.ipc.RuleFileCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RulePublicationTest {
    @Test
    fun `save cannot touch Room during a snapshot and cancellation releases the lock`() = runBlocking {
        val writer = RuleFileWriter(RootShell(DefaultDispatcherProvider()))
        val snapshot = launch(start = CoroutineStart.UNDISPATCHED) {
            writer.replaceAll(0) { awaitCancellation() }
        }
        var saving = false
        val save = launch(start = CoroutineStart.UNDISPATCHED) {
            writer.write {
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
