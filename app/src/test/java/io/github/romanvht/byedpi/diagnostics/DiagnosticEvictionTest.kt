package io.github.romanvht.byedpi.diagnostics

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class DiagnosticEvictionTest {
    private val boundary = setOf(DiagnosticKind.OPENED, DiagnosticKind.CLOSED, DiagnosticKind.TERMINAL,
        DiagnosticKind.CHECKPOINT, DiagnosticKind.CLEARED, DiagnosticKind.DEPENDENCY_UNAVAILABLE)

    private fun event(index: Int, kind: DiagnosticKind) = DiagnosticEvent(
        "fixture-$index", index, "fixture", index.toLong(), DiagnosticCategory.ENGINE, kind, DiagnosticDetails())

    private fun original(events: List<DiagnosticEvent>): List<Int> {
        val newest = boundary.mapNotNull { kind ->
            events.indexOfLast { it.kind == kind }.takeIf { it >= 0 }
        }.toSet()
        return (1 until events.lastIndex).sortedBy { index ->
            when {
                events[index].kind !in boundary -> 0
                index !in newest -> 1
                else -> 2
            }
        }
    }

    @Test fun stableLinearOrderMatchesOriginalRetentionForAllGeneratedHistories() {
        val random = Random(1851)
        repeat(2000) {
            val rows = List(random.nextInt(0, 402)) { index ->
                event(index, DiagnosticKind.entries[random.nextInt(DiagnosticKind.entries.size)])
            }
            val fast = diagnosticEvictionOrder(rows, boundary)
            assertEquals(original(rows), fast)
            assertEquals((1 until rows.lastIndex).toSet(), fast.toSet())
        }
    }

    @Test fun lastBoundaryOfSameKindIsProtectedRelativeToOlderBoundaries() {
        val rows = listOf(DiagnosticKind.OPENED, DiagnosticKind.CHECKPOINT, DiagnosticKind.BATCH,
            DiagnosticKind.TERMINAL, DiagnosticKind.CHECKPOINT, DiagnosticKind.CLOSED).mapIndexed(::event)
        assertEquals(listOf(2, 1, 3, 4), diagnosticEvictionOrder(rows, boundary))
    }
}
