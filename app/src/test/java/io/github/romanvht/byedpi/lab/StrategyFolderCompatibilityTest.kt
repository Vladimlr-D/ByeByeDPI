package io.github.romanvht.byedpi.lab

import com.google.gson.Gson
import io.github.romanvht.byedpi.data.Command
import io.github.romanvht.byedpi.data.StrategyFolder
import io.github.romanvht.byedpi.utility.StrategyLibraryBackup
import io.github.romanvht.byedpi.utility.StrategyLibraryFormat
import io.github.romanvht.byedpi.utility.ResearchLibrarySave
import org.junit.Assert.*
import org.junit.Test

class StrategyFolderCompatibilityTest {
    @Test fun preservesOldCommandAndPinnedStateWhenAssigningFolder() {
        val gson = Gson()
        val old = gson.fromJson("""{"text":"-s5","pinned":true,"name":"Saved"}""", Command::class.java)
        assertNull(old.folderId)
        val moved = old.copy(folderId = "test-folder")
        assertEquals(moved, gson.fromJson(gson.toJson(moved), Command::class.java))
        assertEquals("Saved", moved.name)
        assertTrue(moved.pinned)
        assertEquals("-s5", moved.text)
    }
    @Test fun explicitResearchSaveCreatesOneFolderPerAppAndDeduplicatesWithinIt() {
        val empty = StrategyLibraryBackup(1, emptyList(), emptyList())
        val first = StrategyLibraryFormat.saveResearchCandidate(empty, "-s5", "app.one", "Video", now = 1)
        assertEquals(ResearchLibrarySave.SAVED, first.result)
        val folder = first.snapshot.folders.single()
        assertEquals("app.one", folder.targetPackage)
        assertEquals(folder.id, first.snapshot.strategies.single().folderId)
        val second = StrategyLibraryFormat.saveResearchCandidate(first.snapshot, "-s5", "app.one", "Renamed", now = 2)
        assertEquals(ResearchLibrarySave.ALREADY_SAVED, second.result)
        assertEquals(first.snapshot, second.snapshot)
        val other = StrategyLibraryFormat.saveResearchCandidate(second.snapshot, "-s5", "app.two", "Video", now = 3)
        assertEquals(2, other.snapshot.folders.size)
        assertEquals(2, other.snapshot.strategies.size)
        assertNotEquals(other.snapshot.folders[0].name, other.snapshot.folders[1].name)
    }

    @Test fun disabledRoutingAndMissingTargetRequireExplicitDestination() {
        val folder = StrategyFolder("app-folder", "Video", targetPackage = "app.one", routeResearchSaves = false)
        val initial = StrategyLibraryBackup(1, listOf(folder), emptyList())
        for (target in listOf(null, "app.one")) {
            val result = StrategyLibraryFormat.saveResearchCandidate(initial, "-s5", target, "Video", now = 1)
            assertEquals(ResearchLibrarySave.CHOOSE_FOLDER, result.result)
            assertEquals(initial, result.snapshot)
        }
        val selected = StrategyLibraryFormat.saveResearchCandidate(initial, "-s5", "app.one", "Video",
            automatic = false, destination = folder.id, now = 2)
        assertEquals(ResearchLibrarySave.SAVED, selected.result)
        assertEquals(folder.id, selected.snapshot.strategies.single().folderId)
    }

    @Test fun importKeepsLocalAppBindingAndLegacyFolderDoesNotRoute() {
        val old = Gson().fromJson("""{"id":"old","name":"Old"}""", StrategyFolder::class.java)
        assertNull(old.targetPackage)
        assertNull(old.routeResearchSaves)
        val local = StrategyFolder("local", "Local", targetPackage = "app.one", routeResearchSaves = false)
        val remote = StrategyFolder("remote", "Remote", targetPackage = "app.one", routeResearchSaves = true)
        val merged = StrategyLibraryFormat.merge(StrategyLibraryBackup(1, listOf(local), emptyList()),
            StrategyLibraryBackup(1, listOf(remote), listOf(Command("-s5", folderId = remote.id, saved = true))))
        assertEquals(listOf(local), merged.folders)
        assertEquals(local.id, merged.strategies.single().folderId)
    }
}
