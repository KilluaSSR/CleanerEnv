package killua.dev.cleaner.server

import java.io.File
import killua.dev.cleaner.ipc.IpcConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EventLogsTest {
    @get:Rule val temp = TemporaryFolder()

    private fun logs() = EventLogs(temp.root) { line, _, _ ->
        line.takeIf { '\t' in it }?.substringAfterLast('\t')
    }

    @Test
    fun pagesStayStableAcrossAppendAndClear() {
        val logs = logs()
        repeat(60) { logs.append("app", 0, 10, 1, "$it") }
        val old = logs.snapshot("app", 0)
        assertEquals("59", logs.latest(0).single())
        logs.append("app", 0, 10, 1, "new")
        assertEquals("new", logs.latest(0).single())
        val size = IpcConstants.PAGE_SIZE
        assertEquals(size, old.load(0, Int.MAX_VALUE).size)
        assertEquals("new", logs.snapshot("app", 0).load(0, 1).single())
        logs.clear("app", 0)
        assertTrue(logs.latest(0).isEmpty())
        assertTrue(logs.snapshot("app", 0).load(0, 1).isEmpty())
        assertEquals((59 downTo 0).map { "$it" }, (0 until 60 step size).flatMap { old.load(it, size) })
        assertTrue(old.load(Int.MAX_VALUE, size).isEmpty())
    }

    @Test
    fun legacyTailAndRotationKeepWholeUtf8Records() {
        val file = File(temp.newFolder("10"), "app.log")
        val path = "图片".repeat(200)
        file.writeText((0..300).joinToString("") { "$it\t1\t$path$it\n" })
        val logs = logs()
        val old = logs.snapshot("app", 10)
        assertEquals("${path}300", old.load(0, 1).single())
        repeat(500) { logs.append("app", 10, it.toLong(), 1, "$path-$it") }
        assertTrue(file.length() <= 256 * 1024)
        assertEquals("${path}300", old.load(0, 1).single())
        assertEquals("$path-499", logs().latest(10).single())
        assertTrue(logs().snapshot("app", 10).load(0, 20).all { it.startsWith(path) })
        logs.clear(null, 10)
        assertTrue(logs.latest(10).isEmpty())
    }
}
