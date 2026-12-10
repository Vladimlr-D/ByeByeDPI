package io.github.romanvht.byedpi.lab

import io.github.romanvht.byedpi.data.Command
import io.github.romanvht.byedpi.data.StrategyFolder
import io.github.romanvht.byedpi.utility.StrategyLibraryBackup
import io.github.romanvht.byedpi.utility.StrategyLibraryFormat
import org.junit.Assert.*
import org.junit.Test

class OperatorFolderSaveTest {
    private fun plan(improve: Boolean, profile: String?, code: String?) =
        ResearchPlan(improve, "", 42L, emptyList(), emptyList(), ResearchProfile.quick,
            90, 60, 0, "Wi-Fi", 1L, emptyList(), emptyMap(), "google.com",
            context = ResearchContext(null, null, profile, code, emptyList()))

    @Test fun frozenIdentityForBothModes() {
        for (improve in listOf(false, true)) {
            assertEquals("ASARTA", plan(improve, " ASARTA ", null).operatorFolderName())
            assertEquals("T2", plan(improve, "T2", "25020").operatorFolderName())
            assertEquals("PLMN 25020", plan(improve, null, "25020").operatorFolderName())
            assertNull(plan(improve, null, null).operatorFolderName())
            assertNull(plan(improve, null, "unknown").operatorFolderName())
        }
    }

    @Test fun createsFolderAndPermanentStrategyAtomicallyInSnapshot() {
        val empty = StrategyLibraryBackup(1, emptyList(), emptyList())
        val result = StrategyLibraryFormat.saveForOperator(empty, "ASARTA", "-d1", 10L)
        val folder = result.snapshot.folders.single()
        val strategy = result.snapshot.strategies.single()
        assertEquals("ASARTA", folder.name)
        assertEquals(folder.id, strategy.folderId)
        assertTrue(strategy.saved)
        assertFalse(result.alreadySaved)
        assertEquals(result.snapshot, StrategyLibraryFormat.decode(StrategyLibraryFormat.encode(result.snapshot)))
    }

    @Test fun reusesFolderAndAvoidsDuplicatesWithoutMovingExistingStrategies() {
        val folder = StrategyFolder("a", "asarta")
        val unrelated = Command("-d1", id = "unfiled")
        val original = StrategyLibraryBackup(1, listOf(folder), listOf(unrelated))
        val first = StrategyLibraryFormat.saveForOperator(original, "ASARTA", "-d1", 10L)
        assertEquals(listOf(folder), first.snapshot.folders)
        assertEquals(2, first.snapshot.strategies.size)
        assertEquals("a", first.snapshot.strategies.first().folderId)
        assertEquals(unrelated, first.snapshot.strategies.last())
        val second = StrategyLibraryFormat.saveForOperator(first.snapshot, "asarta", "-d1", 20L)
        assertTrue(second.alreadySaved)
        assertEquals(first.snapshot, second.snapshot)
        val other = StrategyLibraryFormat.saveForOperator(second.snapshot, "T2", "-d1", 30L)
        assertEquals(2, other.snapshot.folders.size)
        assertEquals(3, other.snapshot.strategies.size)
    }
}
