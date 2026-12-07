package io.github.romanvht.byedpi.lab

import io.github.romanvht.byedpi.utility.DiagnosticExport
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class DiagnosticExportTest {
    @Test fun journalPreservesAllowlistedErrorsWithoutArbitraryMessagesOrTraceDetails() {
        val journal = DiagnosticExport.safeJournal(sequenceOf(
            "12-07 17:18:00.001 221 333 E AndroidRuntime: FATAL EXCEPTION: personal-thread",
            "12-07 17:18:00.002 221 333 E AndroidRuntime: android.os.NetworkOnMainThreadException: private.example",
            "12-07 17:18:00.003 221 333 E AndroidRuntime: at app.secret.Stack.trace(Stack.kt:10)",
            "12-07 17:18:00.004 221 333 E NativeSession: Failed to start engine at 192.0.2.3",
            "12-07 17:18:00.005 221 333 D ByeDpiVpnService: DNS: private.example",
            "12-07 17:18:00.006 221 333 E OtherApp: unrelated private data",
            "12-07 17:18:00.007 221 333 E NativeSession: PersonalIdentifierException",
        ))
        assertTrue(journal.contains("FATAL EXCEPTION"))
        assertTrue(journal.contains("NetworkOnMainThreadException"))
        assertTrue(journal.contains("Failed to start engine"))
        assertTrue(journal.contains("events=4"))
        for (detail in listOf("private", "personal", "Stack", "192.0.2.3", "OtherApp", "PersonalIdentifier")) {
            assertFalse(journal.contains(detail))
        }
    }

    @Test fun zipContainsTheSameTwoReportsAsSeparateExports() {
        val output = ByteArrayOutputStream()
        DiagnosticExport.writeZip(output, "version=1825\n", "events=0\n")
        val entries = mutableMapOf<String, String>()
        ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertEquals(mapOf("summary.txt" to "version=1825\n", "journal.txt" to "events=0\n"), entries)
    }
}
