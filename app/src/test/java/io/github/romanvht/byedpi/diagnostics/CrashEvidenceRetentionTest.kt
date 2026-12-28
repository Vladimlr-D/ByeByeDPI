package io.github.romanvht.byedpi.diagnostics

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID

class CrashEvidenceRetentionTest {
    @Rule @JvmField val folder = TemporaryFolder()

    private val build = DiagnosticBuild("test", 1912, "source", "core", 2, 1)
    private fun capsule(): CrashCapsule {
        val id = UUID.randomUUID().toString()
        return CrashCapsule(1, id, build, id, 42, "APP", 100, 10, true,
            emptyList(), IllegalStateException("local fixture").crashTrace())
    }

    private fun recordOlderCapsule(dir: File, store: CrashEvidence): CrashCapsule {
        val capsule = capsule()
        assertTrue(store.record(capsule))
        assertTrue(dir.resolve("${capsule.eventId}.json").setLastModified(1_000))
        return capsule
    }

    private fun addCorruptNewerFiles(dir: File) {
        repeat(24) { index ->
            val file = dir.resolve("${UUID.randomUUID()}.json")
            file.writeText("{corrupted")
            assertTrue(file.setLastModified(10_000L + index * 1_000))
        }
    }

    @Test fun snapshotKeepsReadableOlderCapsuleWhenNewerFilesAreCorrupt() {
        val dir = folder.newFolder()
        val store = CrashEvidence(dir)
        store.prepare()
        val older = recordOlderCapsule(dir, store)
        addCorruptNewerFiles(dir)
        assertEquals(listOf(older), store.snapshot())
    }

    @Test fun prepareDoesNotDeleteOlderReadableCapsuleWhenNewerFilesAreCorrupt() {
        val dir = folder.newFolder()
        val store = CrashEvidence(dir)
        store.prepare()
        val older = recordOlderCapsule(dir, store)
        addCorruptNewerFiles(dir)
        val oldFile = dir.resolve("${older.eventId}.json")
        val originalBytes = oldFile.readBytes()
        store.prepare()
        assertTrue("A damaged newer file is not grounds to discard a readable older capsule", oldFile.isFile)
        assertArrayEquals(originalBytes, oldFile.readBytes())
        assertEquals(listOf(older), store.snapshot())
    }
}
