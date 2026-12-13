package dev.linktune.app.engine

import dev.linktune.app.data.QueryLog
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import kotlin.io.path.createTempDirectory

class ReliabilityTest {
    @Test
    fun brokenSyncKeepsLastGoodListAndCleansTemporaryFile() {
        val dir = createTempDirectory().toFile()
        try {
            val target = dir.resolve("filter.txt")
            val valid = (1..8000).joinToString("\n") { "ads$it.example.org" }
            target.writeText("previous")
            replaceFilter(target, valid.byteInputStream())
            for (bad in listOf("", "<html>error</html>".repeat(8000), "a".repeat(13 * 1024 * 1024))) {
                assertThrows(IOException::class.java) { replaceFilter(target, bad.byteInputStream()) }
                assertEquals(valid, target.readText())
                assertEquals(listOf(target), dir.listFiles()!!.toList())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun queryLogIsBoundedAndMovesDuplicatesToFront() {
        val log = QueryLog(2)
        log.record("a", true)
        log.record("b", false)
        log.record("a", false)
        val snapshot = log.recent()
        log.record("c", true)
        assertEquals(listOf("a", "b"), snapshot.map { it.domain })
        assertEquals(listOf("c", "a"), log.recent().map { it.domain })
        assertEquals(2, snapshot.first().count)
        assertFalse(snapshot.first().blocked)
    }
}
