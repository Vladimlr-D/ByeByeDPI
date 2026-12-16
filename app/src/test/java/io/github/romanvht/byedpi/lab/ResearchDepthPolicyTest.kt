package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class ResearchDepthPolicyTest {
    @Test fun everyProfileStartsWithOneAndRetainsSelectedFinalDepth() {
        for (profile in ResearchProfile.builtIns + ResearchProfile("custom", 2, 7, 3, 12, "fixture.test")) {
            val depth = ResearchDepthPolicy.resolve(profile, 10, true)
            assertEquals(profile.copy(repeats = 1), depth.screening)
            assertEquals(profile.copy(repeats = profile.repeats.coerceAtMost(3)), depth.comparison)
            assertEquals(profile, depth.validation)
            assertEquals(profile, ResearchDepthPolicy.resolve(profile, 9, true).screening)
            assertEquals(profile, ResearchDepthPolicy.resolve(profile, 10, true, manual = true).screening)
        }
        assertEquals(ResearchDepthPolicy(ResearchProfile.quick, ResearchProfile.balanced, ResearchProfile.precise),
            ResearchDepthPolicy.resolve(null, 10, true))
        assertEquals(2, ResearchDepthPolicy.resolve(null, 8, true).screening.repeats)
    }
}
