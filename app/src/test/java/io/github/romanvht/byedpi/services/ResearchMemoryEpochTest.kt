package io.github.romanvht.byedpi.services

import io.github.romanvht.byedpi.lab.ResearchControlMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ResearchMemoryEpochTest {
    @Test fun standardDoesNotOpenOrAdoptMemoryEvenOnResume() = runBlocking {
        for (epoch in listOf(null, "old")) {
            for (hasRows in listOf(false, true)) {
                assertNull(resolveResearchMemoryEpoch(ResearchControlMode.STANDARD, epoch, hasRows) {
                    error("Standard research must not open Memory")
                })
            }
        }
    }

    @Test fun strictFreshRunMayAdoptCurrentEpoch() = runBlocking {
        assertEquals("active", resolveResearchMemoryEpoch(ResearchControlMode.STRICT, null, false) { "active" })
    }

    @Test fun strictResumeOnlyBindsOriginalEpoch() = runBlocking {
        assertEquals("active", resolveResearchMemoryEpoch(ResearchControlMode.STRICT, "active", true) { "active" })
        assertNull(resolveResearchMemoryEpoch(ResearchControlMode.STRICT, "old", true) { "active" })
        assertNull(resolveResearchMemoryEpoch(ResearchControlMode.STRICT, null, true) { "active" })
        assertNull(resolveResearchMemoryEpoch(ResearchControlMode.STRICT, "old", false) { "active" })
    }

    @Test fun adaptiveBindsFreshOrOriginalEpochButNeverUnboundHistory() = runBlocking {
        assertEquals("active", resolveResearchMemoryEpoch(ResearchControlMode.ADAPTIVE, null, false) { "active" })
        assertEquals("active", resolveResearchMemoryEpoch(ResearchControlMode.ADAPTIVE, "active", true) { "active" })
        assertNull(resolveResearchMemoryEpoch(ResearchControlMode.ADAPTIVE, null, true) { "active" })
        assertNull(resolveResearchMemoryEpoch(ResearchControlMode.ADAPTIVE, "old", true) { "active" })
    }

}
