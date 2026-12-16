package io.github.romanvht.byedpi.lab

import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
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

    private fun textPixels(text: String): BufferedImage =
        BufferedImage(160, 32, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().also { graphics ->
                try {
                    graphics.color = Color.WHITE
                    graphics.fillRect(0, 0, width, height)
                    graphics.color = Color.BLACK
                    graphics.font = Font(Font.MONOSPACED, Font.PLAIN, 16)
                    graphics.drawString(text, 4, 22)
                } finally {
                    graphics.dispose()
                }
            }
        }

    private fun illustration(tint: Color): BufferedImage =
        BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB).apply {
            for (y in 0 until height) for (x in 0 until width) {
                setRGB(x, y, if (y >= x) tint.rgb else Color.WHITE.rgb)
            }
        }

    private fun png(image: BufferedImage): ByteArray = ByteArrayOutputStream().use { buffer ->
        check(ImageIO.write(image, "png", buffer))
        buffer.toByteArray()
    }

    private fun pixels(actual: BufferedImage?, expected: BufferedImage): FunctionalTrialOutcome {
        if (actual == null) return FunctionalTrialOutcome.UNKNOWN
        if (actual.width != expected.width || actual.height != expected.height) return FunctionalTrialOutcome.FAIL
        for (y in 0 until expected.height) for (x in 0 until expected.width) {
            if (actual.getRGB(x, y) != expected.getRGB(x, y)) return FunctionalTrialOutcome.FAIL
        }
        return FunctionalTrialOutcome.PASS
    }

    private val referenceText = "Chapter 1: north"
    private val expectedText = textPixels(referenceText)
    private val expectedImage = illustration(Color.BLUE)
    private val correctPng = png(expectedImage)

    private fun trials(secondText: String? = referenceText, secondPng: ByteArray? = correctPng) =
        (1..2).flatMap { round ->
            val rendered = (if (round == 1) referenceText else secondText)?.let(::textPixels)
            val decoded = (if (round == 1) correctPng else secondPng)?.let {
                ByteArrayInputStream(it).use { input -> checkNotNull(ImageIO.read(input)) }
            }
            listOf("chapter_text" to pixels(rendered, expectedText), "chapter_image" to pixels(decoded, expectedImage))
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
            "chapter_text" to trials(secondText = "Chapter 1: south"),
            "chapter_image" to trials(secondPng = png(illustration(Color.RED)))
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
        val missing = assessFunctionalGoal(scope, operations, trials(secondPng = null))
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
