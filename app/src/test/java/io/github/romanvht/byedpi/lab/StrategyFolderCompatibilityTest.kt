package io.github.romanvht.byedpi.lab

import com.google.gson.Gson
import io.github.romanvht.byedpi.data.Command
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
}
