package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

/** Host-only evidence from owned fixtures; not Android rendering or external app evidence. */
class LocalReaderFunctionalProfileTest {
    private val scope = FunctionalScope("local-reader-fixture", 1, "offline-only", "owned-page")
    private val operations = listOf(
        FunctionalScenario("chapter_text", true, 2, 2),
        FunctionalScenario("chapter_image", true, 2, 2)
    )
    private val plan = FunctionalTrialPlan(operations)

    // SHA-256 of big-endian ARGB pixels: generated once with Java2D for text,
    // and after PNG encode/decode for the owned illustration. These are frozen
    // fixture values, not Android rendering checks or collected application evidence.
    private val referenceText = "25aa9d31bfad534b446b8bddc45be664715c7ce24a58e42165a4de16c6344246"
    private val substitutedText = "74a81a9376bc4a76801396cd4aec38584e69e0acd9e6fb23c60a3c9ed1f64d7e"
    private val referenceImage = "2c05e8ea9dfc039042bd8cdc744c64abb0a12f62080fd1d53448559e13ebb091"
    private val alteredImage = "6c1337c683799a826e0b6e68d90a203056bbbb3af5340e57a4cef728a891f62d"

    private fun observation(actual: String?, expected: String) = when (actual) {
        null -> FunctionalTrialOutcome.UNKNOWN
        expected -> FunctionalTrialOutcome.PASS
        else -> FunctionalTrialOutcome.FAIL
    }

    private fun trials(secondText: String? = referenceText, secondImage: String? = referenceImage) =
        (1..2).flatMap { round ->
            val rendered = if (round == 1) referenceText else secondText
            val decoded = if (round == 1) referenceImage else secondImage
            listOf("chapter_text" to observation(rendered, referenceText), "chapter_image" to observation(decoded, referenceImage))
                .map { (operation, result) ->
                    FunctionalTrial(scope, operation, round, "reader-session-$round", "$operation-$round",
                        FunctionalEvidenceSource.SYNTHETIC_FIXTURE, result, plan,
                        FunctionalFixtureExecution("reader-fixture-run", "reader-block-$round",
                            "reader-attempt-$round", "no-network"))
                }
        }

    @Test fun matchingTextRasterAndDecodedImagePassOnlyTheReaderShadowFixture() {
        val result = assessFunctionalGoal(scope, operations, trials())
        assertEquals(FunctionalGoalStatus.SHADOW_PASS, result.status)
        assertEquals(2, result.completeScenarios)
        assertEquals(100.0, checkNotNull(result.simulatedQualityPercent), 0.0)
    }

    @Test fun alteredTextOrValidPngWithWrongPixelsVetoReaderShadowSuccess() {
        for ((operation, input) in listOf(
            "chapter_text" to trials(secondText = substitutedText),
            "chapter_image" to trials(secondImage = alteredImage)
        )) {
            val result = assessFunctionalGoal(scope, operations, input)
            assertEquals(FunctionalGoalStatus.SHADOW_FAIL, result.status)
            assertFalse(result.simulatedThresholdMet)
            assertEquals(75.0, checkNotNull(result.simulatedQualityPercent), 0.0)
            assertEquals(setOf(FunctionalReason.BELOW_THRESHOLD),
                result.coverage.single { it.operation.id == operation }.reasons)
        }
    }

    @Test fun absentImageAndReplayedSessionNeverBecomeQualifiedReaderEvidence() {
        val missing = assessFunctionalGoal(scope, operations, trials(secondImage = null))
        assertEquals(FunctionalGoalStatus.INCOMPLETE, missing.status)
        assertNull(missing.simulatedQualityPercent)
        assertEquals(setOf(FunctionalReason.UNKNOWN_OUTCOME), missing.reasons)
        val rows = trials()
        val replay = assessFunctionalGoal(scope, operations, rows.map {
            if (it.round == 2) it.copy(sessionId = rows.first().sessionId) else it
        })
        assertEquals(FunctionalGoalStatus.INVALID, replay.status)
        assertNull(replay.simulatedQualityPercent)
        val imported = assessFunctionalGoal(scope, operations,
            rows.map { it.copy(source = FunctionalEvidenceSource.DIAGNOSTIC_ONLY) })
        assertEquals(FunctionalGoalStatus.UNQUALIFIED, imported.status)
        assertNull(imported.simulatedQualityPercent)
    }
}
