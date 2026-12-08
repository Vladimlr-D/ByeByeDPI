package io.github.romanvht.byedpi.benchmark

import io.github.romanvht.byedpi.lab.PairedVerdict
import io.github.romanvht.byedpi.lab.evaluatePairs

internal fun verifyEvolutionContract(mode: EvolutionComparisonMode): Observation {
    val reference = EvolutionFingerprint("champion", "fixture-core", "fixture-scoring", "holdout-v1",
        "frozen-memory", "controlled-route", "baseline")
    val candidate = when (mode) {
        EvolutionComparisonMode.VERSION -> reference.copy(algorithm = "challenger")
        EvolutionComparisonMode.LEARNED -> reference.copy(memory = "frozen-learned")
        EvolutionComparisonMode.CROSS_NETWORK -> reference.copy(memory = "hypotheses-only", intervention = "hypothesis-transfer")
        EvolutionComparisonMode.ABLATION -> reference.copy(intervention = "rejection-disabled")
    }
    val fixtures = (1..64).map { number ->
        val right = EvolutionArm("test-$number", true, EvolutionResolution.CORRECT, 10, 100)
        EvolutionCase("holdout-$number", "oracle-$number", 101L + number, right.copy(runId = "ref-$number", probes = 90), right)
    }
    val design = EvolutionDesign(mode, reference, candidate, fixtures.map(EvolutionCase::caseId).toSet(),
        setOf("train-a", "train-b"), frozenAtMs = 100, probeBudget = 100, timeBudgetMs = 1000)
    val clean = evaluateEvolution(design, fixtures)
    val falseWin = evaluateEvolution(design, fixtures.toMutableList().apply {
        val first = this.first()
        this[0] = first.copy(candidate = first.candidate.copy(resolution = EvolutionResolution.FALSE_WIN, probes = 1))
    })
    val contaminated = evaluateEvolution(design.copy(trainingCases = setOf(fixtures.first().caseId)), fixtures)
    val unmatched = evaluateEvolution(design.copy(candidate = candidate.copy(network = "other-route")), fixtures)
    val invalid = evaluateEvolution(design, fixtures.toMutableList().apply {
        val first = this.first()
        this[0] = first.copy(reference = first.reference.copy(valid = false))
    })
    val unresolved = evaluateEvolution(design, fixtures.toMutableList().apply {
        val first = this.first()
        this[0] = first.copy(reference = first.reference.copy(resolution = EvolutionResolution.UNRESOLVED, probes = 1),
            candidate = first.candidate.copy(resolution = EvolutionResolution.UNRESOLVED, probes = 1))
    })
    val expected = mapOf("controlled" to "IMPROVED", "falseWin" to "REGRESSION", "falseWinsCounted" to 1,
        "contaminated" to "HOLDOUT_CONTAMINATED", "unmatched" to "UNMATCHED_CONDITIONS", "invalid" to "INVALID_MEASUREMENT",
        "liveClaim" to false, "unresolvedCounted" to 1, "chargedCandidate" to 730L,
        "learningEfficiencyPresent" to (mode == EvolutionComparisonMode.LEARNED))
    val actual = mapOf("controlled" to clean.verdict.name, "falseWin" to falseWin.verdict.name,
        "falseWinsCounted" to falseWin.candidate?.falseWins, "contaminated" to contaminated.reason, "unmatched" to unmatched.reason,
        "invalid" to invalid.reason, "liveClaim" to clean.eligibleForLiveClaim,
        "unresolvedCounted" to unresolved.candidate?.unresolved, "chargedCandidate" to unresolved.candidate?.probesIncludingUnresolved,
        "learningEfficiencyPresent" to (clean.learningEfficiencyPercent != null))
    return Observation("evolution.contract.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
        benchmarkJson.toJsonTree(mapOf("mode" to mode, "pairedCases" to fixtures.size, "controlledComparison" to clean,
            "qualityRegression" to falseWin)))
}

internal fun verifyPairedScoringContract(): Observation {
    val report = controlledPairReport(1000)
    val design = checkNotNull(report.measurements.first().pair).design
    val improvement = report.evaluatePairs(design, report.measurements)
    val incomplete = report.evaluatePairs(design, report.measurements.dropLast(1))
    val invalid = report.evaluatePairs(design, report.measurements.toMutableList().apply {
        this[0] = this[0].copy(routeReceipt = null)
    })
    val expected = mapOf("valid" to PairedVerdict.IMPROVED.name, "pairs" to design.plannedBlocks,
        "incomplete" to PairedVerdict.INSUFFICIENT_EVIDENCE.name, "invalid" to PairedVerdict.INSUFFICIENT_EVIDENCE.name,
        "excluded" to 1)
    val actual = mapOf("valid" to improvement.verdict.name, "pairs" to improvement.validBlocks,
        "incomplete" to incomplete.verdict.name, "invalid" to invalid.verdict.name, "excluded" to invalid.excludedBlocks)
    return Observation("scoring.paired-contract.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
        benchmarkJson.toJsonTree(mapOf("source" to "controlled-route-fixture", "evaluation" to improvement, "invalid" to invalid)))
}
