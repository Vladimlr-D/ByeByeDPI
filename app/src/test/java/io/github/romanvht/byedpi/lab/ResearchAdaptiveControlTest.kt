package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ResearchAdaptiveControlTest {
    private fun id() = UUID.randomUUID().toString()
    private val resource = ResearchResource("https://target.fixture.test/", "core")
    private val plan = ResearchPlan(false, "", 42L, listOf(resource), emptyList(), ResearchProfile.quick,
        90, 60, 200, "fixture", 22L, emptyList(), emptyMap(), "fixture.test")
    private val report = ResearchReport(id(), 0, plan, controlMode = ResearchControlMode.ADAPTIVE)
    private val origin = ResearchMeasurementOrigin(1847, "a".repeat(40), id())

    private fun row(phase: ResearchPhase = ResearchPhase.SCREENING): ResearchMeasurement {
        val task = ResearchWorkerTask(report.id, id(), id(), id())
        val probe = ResearchProbe(resource.url, "core", 100, true, statusCode = 200, socksReplyCode = 0,
            plannedOrdinal = 1, repeatOrdinal = 1, deadlineMs = 3000)
        val measured = ResearchMeasurement("-s2", null, 1, phase, ResearchProfile.quick, listOf(probe),
            "native argv", 321, listOf(resource), ADAPTIVE_SCORING_VERSION, task, origin)
        val local = ResearchScreeningControlTrail(id(), task.workerInstanceId, 321, 100, 101, 200, 22L,
            true, 200, 0, "CONTROL_BODY_VERIFIED")
        return measured.copy(routeReceipt = ResearchRouteReceipt(task, origin, 22L, id(), measured.appliedStrategyHash(),
            screening = local))
    }

    @Test fun stagePolicyReservesOnlyActualDepth() {
        for (phase in ResearchPhase.entries) {
            val screening = phase == ResearchPhase.SCREENING
            assertEquals(screening, ResearchControlMode.ADAPTIVE.usesLocalScreening(phase))
            assertEquals(if (screening) 0 else 7, ResearchControlMode.ADAPTIVE.controlProbeReserve(phase))
            assertEquals(6, ResearchControlMode.STANDARD.controlProbeReserve(phase))
            assertEquals(2, ResearchControlMode.STRICT.controlProbeReserve(phase))
        }
    }

    @Test fun realLocalProofIsPreliminaryOnly() {
        val measured = row()
        assertEquals(MeasurementValidity.VALID, report.assessment(measured).validity)
        assertEquals(listOf(EvidenceOutcome.PRELIMINARY), measured.evidenceOutcomes(report))
        assertNull(measured.attestedExternalRoute(report))
        assertFalse(report.matchesControlPair(listOf(measured, row())))
        assertEquals(listOf(EvidenceOutcome.INVALID), measured.copy(phase = ResearchPhase.VALIDATION).evidenceOutcomes(report))
        assertNull(measured.routeEvidence(report.copy(controlMode = ResearchControlMode.STRICT)))
        assertNull(measured.routeEvidence(report.copy(controlMode = ResearchControlMode.STANDARD)))
    }

    @Test fun staleWrongWorkerWrongNetworkAndAlteredStrategyAreRejected() {
        val measured = row()
        val receipt = checkNotNull(measured.routeReceipt)
        val proof = checkNotNull(receipt.screening)
        for (bad in listOf(proof.copy(matched = false), proof.copy(workerPid = 999), proof.copy(workerId = id()),
            proof.copy(closingNetworkHandle = 33L), proof.copy(checkedAtMs = -1),
            proof.copy(batchStartedMs = 6000, batchFinishedMs = 6001),
            proof.copy(detail = "wrong"), proof.copy(socksReplyCode = 1))) {
            assertNull(measured.copy(routeReceipt = receipt.copy(screening = bad)).routeEvidence(report))
        }
        assertNull(measured.copy(engine = "different").routeEvidence(report))
        assertNull(measured.copy(routeReceipt = null).routeEvidence(report))
    }

    @Test fun oldFullLocalProofRemainsReadableButNeverBecomesSigned() {
        val measured = row(ResearchPhase.VALIDATION)
        val receipt = checkNotNull(measured.routeReceipt)
        val standard = ResearchStandardControlTrail(ResearchControlEndpoint.ANDROID.contractSha256, 101, 200,
            ResearchStandardObservation(id(), 98, null), ResearchStandardObservation(id(), 100, 0),
            ResearchStandardObservation(id(), 201, null), ResearchStandardObservation(id(), 202, 0))
        val full = measured.copy(routeReceipt = receipt.copy(screening = null, standard = standard))
        assertEquals(listOf(EvidenceOutcome.VALID_SUCCESS), full.evidenceOutcomes(report))
        assertEquals(ResearchControlMode.STANDARD, full.routeEvidence(report)?.controlScope()?.mode)
        assertNull(full.attestedExternalRoute(report))
        assertEquals(listOf(EvidenceOutcome.VALID_SUCCESS),
            full.evidenceOutcomes(report.copy(controlMode = ResearchControlMode.STANDARD)))
        assertNull(measured.copy(routeReceipt = receipt.copy(standard = standard)).routeEvidence(report))
    }

    @Test fun adaptiveStartsWithScreeningNotAnUpfrontResourceControlBatch() = runBlocking {
        var screened = false
        val phases = mutableListOf<ResearchPhase>()
        val runner = ResearchRunner(
            now = { 0L },
            measure = { candidate, profile, phase, generation, resources ->
                phases.add(phase)
                val probes = resources.flatMap { resource -> List(profile.repeats) {
                    ResearchProbe(resource.url, resource.category, 1, true)
                } }
                ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                    probes, "fixture", 0)
            },
            save = { checkpoint -> screened = checkpoint.measurements.isNotEmpty() },
            pauseRequested = { screened },
            runRouteControl = true,
            controlProbesPerBatch = ResearchControlMode.ADAPTIVE::controlProbeReserve,
        )
        val result = runner.run(report)
        assertEquals(listOf(ResearchPhase.SCREENING), phases)
        assertEquals(ResearchOutcome.PAUSED, result.outcome)
        assertEquals(1, result.reservedProbes)
    }


    @Test fun scopedCoreCanCommitThroughRunnerInCreationAndImprovementWithoutLearningOrConfirmation() = runBlocking {
        val optional = ResearchResource("https://optional.fixture.test/", "morphe-support")
        for (improve in listOf(false, true)) {
            val initial = report.copy(plan = plan.copy(improve = improve, baseline = if (improve) "-s2" else "",
                resources = listOf(resource, optional)), algorithmVersion = ResearchReport.SCOPED_SCREENING_ALGORITHM,
                adaptiveFromSequence = 0)
            var pause = false
            val runner = ResearchRunner(now = { 0L }, currentMeasurementOrigin = origin,
                measure = { candidate, profile, phase, generation, resources ->
                    assertEquals(ResearchPhase.SCREENING, phase)
                    assertEquals(initial.plan.resources, resources)
                    val task = ResearchWorkerTask(initial.id, id(), id(), id())
                    val mandatory = ResearchProbe(resource.url, resource.category, 100, true, statusCode = 200,
                        socksReplyCode = 0, plannedOrdinal = 1, repeatOrdinal = 1, deadlineMs = 3000)
                    val missing = ResearchProbe(optional.url, optional.category, 3000, false, failure = ProbeFailure.SOCKS,
                        pathStage = ResearchPathStage.SOCKS_CONNECT, plannedOrdinal = 2, repeatOrdinal = 1,
                        deadlineMs = 3000, transportDetail = "PROBE_DEADLINE")
                    val measured = ResearchMeasurement(candidate.args.original, candidate.parent, generation, phase, profile,
                        listOf(mandatory, missing), "fixture argv", 321, resources, ADAPTIVE_SCORING_VERSION, task, origin,
                        observedAtMs = 100L)
                    val trail = ResearchScreeningControlTrail(id(), task.workerInstanceId, 321, 100, 101, 3200,
                        22L, true, 200, 0, "CONTROL_BODY_VERIFIED")
                    measured.copy(routeReceipt = ResearchRouteReceipt(task, origin, 22L, id(), measured.appliedStrategyHash(),
                        screening = trail))
                }, save = { pause = it.measurements.isNotEmpty() }, pauseRequested = { pause },
                recoverTransport = { error("Scoped evidence must not enter transport recovery") })
            val result = runner.run(initial, screeningWorkers = 8)
            assertEquals(ResearchOutcome.PAUSED, result.outcome)
            assertTrue(result.measurements.isNotEmpty())
            assertTrue(result.preliminaryCandidates(10).isNotEmpty())
            assertTrue(result.confirmed.isEmpty())
            assertTrue(result.measurements.indices.all { result.localHypothesesAt(it).isEmpty() })
            assertTrue(result.measurements.all { result.assessment(it).unresolvedOptionalProbes == 1 &&
                it.evidenceOutcomes(result) == listOf(EvidenceOutcome.PRELIMINARY, EvidenceOutcome.INVALID) })
            assertEquals(initial.plan.baseline, result.plan.baseline)
        }
    }

    @Test fun onlyAbsentTransientLocalExchangeCanBeRetried() {
        val probe = ResearchProbe("http://127.0.0.1/", "core", 100, false, failure = ProbeFailure.SOCKS,
            pathStage = ResearchPathStage.SOCKS_GREETING, transportDetail = "SOCKET_TIMEOUT")
        val missing = LocalSocksResult(probe, false, null, null)
        assertTrue(checkNotNull(missing.preflightIssue(true)).localBatchFailure)
        assertFalse(checkNotNull(missing.preflightIssue(false)).retryable)
        assertFalse(checkNotNull(missing.copy(endpointRxBytes = 17).preflightIssue(true)).retryable)
        assertFalse(checkNotNull(missing.copy(probe = probe.copy(transportDetail = "INVALID_GREETING")).preflightIssue(true)).retryable)
        assertFalse(checkNotNull(missing.copy(probe = probe.copy(socksReplyCode = 1)).preflightIssue(true)).retryable)
        assertNull(missing.copy(matched = true, probe = probe.copy(success = true, failure = null)).preflightIssue(true))
    }

    @Test fun shapeClassificationNeverAuthorizesWrongNonceOrResponseEvidence() {
        val path = "/control-fixture"
        assertEquals(LocalControlRequestShape.EXACT, classifyLocalControlRequest("GET $path HTTP/1.1", path))
        assertEquals(LocalControlRequestShape.METHOD_CASE, classifyLocalControlRequest("get $path HTTP/1.1", path))
        assertEquals(LocalControlRequestShape.HTTP_VERSION, classifyLocalControlRequest("GET $path HTTP/1.0", path))
        assertEquals(LocalControlRequestShape.METHOD_CASE_AND_VERSION, classifyLocalControlRequest("GeT $path HTTP/1.0", path))
        assertEquals(LocalControlRequestShape.TARGET_MISMATCH, classifyLocalControlRequest("get /other HTTP/1.1", path))
        assertEquals(LocalControlRequestShape.OTHER_TARGET_METHOD_VERSION, classifyLocalControlRequest("POST $path HTTP/1.1", path))
        assertEquals(LocalControlRequestShape.OTHER_TARGET_SEPARATOR, classifyLocalControlRequest("GET  $path HTTP/1.1", path))
        assertEquals(LocalControlRequestShape.OTHER_TARGET_SEPARATOR, classifyLocalControlRequest("GET\t$path\tHTTP/1.1", path))
        assertEquals(LocalControlRequestShape.OTHER_TARGET_METHOD_VERSION, classifyLocalControlRequest("GET $path HTTP/2.0", path))
        assertEquals(LocalControlRequestShape.OTHER_TARGET_TOKEN_COUNT, classifyLocalControlRequest("GET $path HTTP/1.1 extra", path))
        assertEquals(LocalControlRequestShape.OTHER_TARGET_POSITION, classifyLocalControlRequest("$path GET HTTP/1.1", path))
        assertEquals(LocalControlRequestShape.OTHER_TARGET_REPEATED, classifyLocalControlRequest("GET $path $path", path))
        assertEquals(LocalControlRequestShape.OTHER_TARGET_POSITION, classifyLocalControlRequest("GET /other $path", path))
        assertEquals(LocalControlRequestShape.OTHER, classifyLocalControlRequest("GET  ${path}x HTTP/1.1", path))
        assertEquals(LocalControlRequestShape.OTHER, classifyLocalControlRequest("GET  /other HTTP/1.1", path))
        assertEquals(LocalControlRequestShape.TARGET_MISMATCH, classifyLocalControlRequest("GET ${path}x HTTP/1.1", path))
        assertEquals(LocalControlRequestShape.TARGET_MISMATCH, classifyLocalControlRequest("GET http://localhost$path HTTP/1.1", path))
        assertEquals(LocalControlRequestShape.OTHER, classifyLocalControlRequest("", path))
        val probe = ResearchProbe("http://127.0.0.1/", "core", 8, false, failure = ProbeFailure.RESPONSE,
            pathStage = ResearchPathStage.DESTINATION_HTTP, socksReplyCode = 0, transportDetail = "IO_ERROR")
        val shape = LocalSocksResult(probe, false, 166, null, LocalControlEndpointState.REQUEST_MISMATCH,
            requestShape = LocalControlRequestShape.METHOD_CASE)
        assertTrue(shape.mayVerifyShapeRejection())
        // A shape candidate still fails the original gate; only the service's
        // independent reference can produce a scheduler skip disposition.
        assertFalse(checkNotNull(shape.preflightIssue(true)).retryable)
        assertFalse(checkNotNull(shape.preflightIssue(true)).screeningShapeRejected)
        val exactTargetMalformedMethod = shape.copy(requestShape = LocalControlRequestShape.OTHER_TARGET_METHOD_VERSION,
            endpointRxBytes = 167)
        assertTrue(exactTargetMalformedMethod.mayVerifyShapeRejection())
        assertFalse(checkNotNull(exactTargetMalformedMethod.preflightIssue(true)).retryable)
        assertFalse(checkNotNull(exactTargetMalformedMethod.preflightIssue(true)).screeningShapeRejected)
        assertFalse(checkNotNull(exactTargetMalformedMethod.preflightIssue(false)).screeningShapeRejected)
        for (diagnosticOnly in LocalControlRequestShape.values().filter { it.name.startsWith("OTHER") &&
            it != LocalControlRequestShape.OTHER_TARGET_METHOD_VERSION }) {
            val rejected = shape.copy(requestShape = diagnosticOnly)
            assertFalse(rejected.mayVerifyShapeRejection())
            assertFalse(checkNotNull(rejected.preflightIssue(true)).retryable)
            assertFalse(checkNotNull(rejected.preflightIssue(true)).screeningShapeRejected)
        }
        for (invalid in listOf(exactTargetMalformedMethod.copy(endpointRxBytes = 0),
            exactTargetMalformedMethod.copy(endpointRxBytes = 2049),
            exactTargetMalformedMethod.copy(endpointState = LocalControlEndpointState.INCOMPLETE_REQUEST),
            exactTargetMalformedMethod.copy(endpointError = LocalControlEndpointError.IO_ERROR),
            exactTargetMalformedMethod.copy(endpointTxBytes = 1),
            exactTargetMalformedMethod.copy(probe = probe.copy(bytes = 1)),
            exactTargetMalformedMethod.copy(probe = probe.copy(socksReplyCode = null)),
            exactTargetMalformedMethod.copy(probe = probe.copy(statusCode = 200)),
            exactTargetMalformedMethod.copy(probe = probe.copy(transportDetail = PROBE_IO_CLEANUP_UNVERIFIED)),
            shape.copy(requestShape = LocalControlRequestShape.TARGET_MISMATCH),
            shape.copy(requestShape = null), shape.copy(endpointError = LocalControlEndpointError.IO_ERROR),
            shape.copy(endpointTxBytes = 1), shape.copy(probe = probe.copy(bytes = 1)),
            shape.copy(probe = probe.copy(socksReplyCode = null)),
            shape.copy(probe = probe.copy(transportDetail = PROBE_IO_CLEANUP_UNVERIFIED)))) {
            assertFalse(invalid.mayVerifyShapeRejection())
        }
    }

    @Test fun independentLocalWitnessCorrelatesButNeverAcceptsDamagedRequest() {
        val path = "/control-fixture"
        val witness = "01234567-89ab-cdef-0123-456789abcdef"
        val header = "$LOCAL_CONTROL_WITNESS_HEADER: $witness"
        val original = "GET $path HTTP/1.1"
        val damaged = "GET  " + path + "x HTTP/1.1"
        fun envelope(line: String, headers: String = header) =
            classifyLocalControlEnvelope("$line\r\nHost: 127.0.0.1\r\n$headers\r\n\r\n", path, witness)
        assertEquals(LocalControlRequestShape.EXACT, envelope(original))
        assertEquals(LocalControlRequestShape.CORRELATED_OTHER, envelope(damaged))
        assertEquals(LocalControlRequestShape.TARGET_MISMATCH, envelope("GET /wrong HTTP/1.1"))
        assertEquals(LocalControlRequestShape.OTHER_TARGET_SEPARATOR, envelope("GET  $path HTTP/1.1"))
        assertEquals(LocalControlRequestShape.OTHER_TARGET_METHOD_VERSION, envelope("POST $path HTTP/1.1"))
        for (invalid in listOf("X-Unrelated: $witness", "$LOCAL_CONTROL_WITNESS_HEADER: wrong",
            "$header\r\n$header", "$header\r\nx-netevolve-local-control: wrong",
            "$header\r\n folded", "$header\r\nBad Header: x", "$header\r\nOther: \u0000",
            "x-netevolve-local-control: $witness", "$LOCAL_CONTROL_WITNESS_HEADER : $witness")) {
            assertEquals(LocalControlRequestShape.CONTROL_WITNESS_MISMATCH, envelope(original, invalid))
            assertEquals(LocalControlRequestShape.CONTROL_WITNESS_MISMATCH, envelope(damaged, invalid))
        }
        assertNull(classifyLocalControlEnvelope("$original\r\n$header\r\n", path, witness))
        assertNull(classifyLocalControlEnvelope("$original\r\n$header\r\nX: " + "x".repeat(2048) + "\r\n\r\n", path, witness))
        val probe = ResearchProbe("http://127.0.0.1/", "core", 10, false, failure = ProbeFailure.RESPONSE,
            pathStage = ResearchPathStage.DESTINATION_HTTP, socksReplyCode = 0, transportDetail = "IO_ERROR")
        val correlated = LocalSocksResult(probe, false, 220, null, LocalControlEndpointState.REQUEST_MISMATCH,
            requestShape = LocalControlRequestShape.CORRELATED_OTHER)
        assertTrue(correlated.mayVerifyShapeRejection())
        assertFalse(checkNotNull(correlated.preflightIssue(true)).retryable)
        assertFalse(checkNotNull(correlated.preflightIssue(true)).screeningShapeRejected)
        for (invalid in listOf(correlated.copy(requestShape = LocalControlRequestShape.OTHER),
            correlated.copy(requestShape = LocalControlRequestShape.CONTROL_WITNESS_MISMATCH),
            correlated.copy(requestShape = LocalControlRequestShape.TARGET_MISMATCH),
            correlated.copy(endpointError = LocalControlEndpointError.IO_ERROR),
            correlated.copy(endpointTxBytes = 1), correlated.copy(probe = probe.copy(bytes = 1)),
            correlated.copy(probe = probe.copy(socksReplyCode = null)))) {
            assertFalse(invalid.mayVerifyShapeRejection())
        }
    }

    @Test fun localControlReadOrderReportsOnlyObservedOrder() {
        assertEquals(LocalControlReadOrder.BEFORE_WRITE_START_MARK, localControlReadOrder(9, 10, 20))
        assertEquals(LocalControlReadOrder.AFTER_WRITE_RETURN_MARK, localControlReadOrder(21, 10, 20))
        assertEquals(LocalControlReadOrder.ORDER_UNRESOLVED, localControlReadOrder(15, 10, 20))
        assertEquals(LocalControlReadOrder.ORDER_UNRESOLVED, localControlReadOrder(10, 10, 20))
        assertEquals(LocalControlReadOrder.ORDER_UNRESOLVED, localControlReadOrder(20, 10, 20))
        assertEquals(LocalControlReadOrder.ORDER_UNRESOLVED, localControlReadOrder(15, 10, null))
        assertEquals(LocalControlReadOrder.WRITE_START_NOT_OBSERVED, localControlReadOrder(9, null, null))
        assertEquals(LocalControlReadOrder.ORDER_UNRESOLVED, localControlReadOrder(21, 20, 10))
    }

    @Test fun correlatedRejectedStartLineSplitsMethodVersionAndBothWithoutOpeningGate() {
        val path = "/control-01234567-89ab-cdef-0123-456789abcdef"
        val witness = "11111111-2222-3333-4444-555555555555"
        fun request(method: String, version: String, target: String = path, mark: String = witness) =
            "$method $target $version\r\nHost: 127.0.0.1:12345\r\nConnection: close\r\n" +
            "Accept-Encoding: identity\r\nCache-Control: no-cache, no-store\r\n" +
            "$LOCAL_CONTROL_WITNESS_HEADER: $mark\r\n\r\n"
        val written = LocalControlWriteObservation()
        assertNull(written.writtenStartLine)
        written.writtenStartLine = localControlStartLine(request("GET", "HTTP/1.1").substringBefore("\r\n"), path)
        assertEquals(LocalControlStartLine.EXACT, written.writtenStartLine)
        for ((method, version, category) in listOf(
            Triple("PUT", "HTTP/1.1", LocalControlStartLine.METHOD_ONLY),
            Triple("GET", "HTTP/1.2", LocalControlStartLine.HTTP_VERSION_ONLY),
            Triple("PUT", "HTTP/1.2", LocalControlStartLine.BOTH),
        )) {
            val envelope = request(method, version)
            assertEquals(231, envelope.length)
            val gate = classifyLocalControlEnvelope(envelope, path, witness)
            assertEquals(LocalControlRequestShape.OTHER_TARGET_METHOD_VERSION, gate)
            assertEquals(category, observeRejectedLocalControlStartLine(gate, envelope, path))
            assertNull(observeRejectedLocalControlStartLine(gate, envelope.dropLast(1), path))
        }
        for (envelope in listOf(
            request("GET", "HTTP/1.1"),
            request("PUT", "HTTP/1.1", mark = witness.replaceFirst('1', '9')),
            request("PUT", "HTTP/1.1", target = path.replaceFirst("01234567", "11234567")),
            request("PUT", "HTTP/1.1", target = " $path"),
        )) {
            val gate = classifyLocalControlEnvelope(envelope, path, witness)
            assertNull(observeRejectedLocalControlStartLine(gate, envelope, path))
        }
    }

    @Test fun confirmedBuiltinTemplateCannotSubstituteForTheAttemptWitness() {
        val probe = ResearchProbe("http://127.0.0.1/", "core", 3, false,
            failure = ProbeFailure.RESPONSE, pathStage = ResearchPathStage.DESTINATION_HTTP,
            socksReplyCode = 0, transportDetail = "IO_ERROR")
        val result = LocalSocksResult(
            probe, matched = false, endpointRxBytes = 43, endpointTxBytes = null,
            endpointState = LocalControlEndpointState.REQUEST_MISMATCH,
            requestShape = LocalControlRequestShape.TARGET_MISMATCH,
            mismatchEvidence = LocalControlMismatchEvidence(LocalControlWitnessEvidence.ABSENT,
                LocalControlTargetEvidence.NO_DIFFERENT_CANONICAL_TOKEN, LocalControlTemplateEvidence.BUILTIN_HTTP_MATCH),
            writtenStartLine = LocalControlStartLine.EXACT)
        for (adaptive in listOf(false, true)) {
            val issue = checkNotNull(result.preflightIssue(adaptive))
            assertEquals("LOCAL_CONTROL_FAILED", issue.reason)
            assertFalse(issue.retryable)
            assertFalse(issue.screeningShapeRejected)
            assertFalse(result.mayVerifyShapeRejection())
        }
        // A byte fingerprint and an application-side write do not establish which
        // connection delivered the rejected envelope to the endpoint.
        assertFalse(result.copy(writtenStartLine = null).mayVerifyShapeRejection())
    }

    @Test fun sameLengthShortLoopbackEnvelopeIsNotEvidenceOfBuiltinTemplate() {
        val path = "/control-01234567-89ab-cdef-0123-456789abcdef"
        val witness = "11111111-2222-3333-4444-555555555555"
        val prefix = "GET /test HTTP/1.1\r\nX-Sample: "
        val envelope = prefix + "x".repeat(43 - prefix.length - 4) + "\r\n\r\n"
        assertEquals(43, envelope.length)
        assertEquals(LocalControlRequestShape.TARGET_MISMATCH,
            classifyLocalControlEnvelope(envelope, path, witness))
        assertEquals(LocalControlMismatchEvidence(LocalControlWitnessEvidence.ABSENT,
            LocalControlTargetEvidence.NO_DIFFERENT_CANONICAL_TOKEN, LocalControlTemplateEvidence.OTHER_SAME_LENGTH),
            observeLocalControlMismatch(envelope, path, witness))
        assertNull(observeLocalControlMismatch(envelope.dropLast(1), path, witness))
        assertNull(observeLocalControlMismatch(envelope.replace("/test", "/other"), path, witness)?.builtinTemplate)
    }

    @Test fun rejectedLoopbackEnvelopesExposeDifferentEvidenceWithoutChangingGate() {
        val path = "/control-01234567-89ab-cdef-0123-456789abcdef"
        val other = path.replaceFirst("01234567", "11234567")
        val witness = "11111111-2222-3333-4444-555555555555"
        val different = "91111111-2222-3333-4444-555555555555"
        val header = "$LOCAL_CONTROL_WITNESS_HEADER: $witness"
        fun request(target: String, lastHeader: String) =
            "GET $target HTTP/1.1\r\nHost: 127.0.0.1:12345\r\nConnection: close\r\n" +
            "Accept-Encoding: identity\r\nCache-Control: no-cache, no-store\r\n$lastHeader\r\n\r\n"
        val expected = request(path, header)
        val sameWitness = request(other, header)
        val otherWitness = request(other, "$LOCAL_CONTROL_WITNESS_HEADER: $different")
        val noCanonical = request("/" + "x".repeat(path.length - 1), header)
        assertTrue(listOf(expected, sameWitness, otherWitness, noCanonical).all { it.length == 231 })
        assertEquals(LocalControlRequestShape.EXACT, classifyLocalControlEnvelope(expected, path, witness))
        for (envelope in listOf(sameWitness, otherWitness, noCanonical)) {
            assertEquals(LocalControlRequestShape.TARGET_MISMATCH, classifyLocalControlEnvelope(envelope, path, witness))
        }
        assertEquals(LocalControlMismatchEvidence(LocalControlWitnessEvidence.EXACT,
            LocalControlTargetEvidence.DIFFERENT_CANONICAL_TOKEN), observeLocalControlMismatch(sameWitness, path, witness))
        assertEquals(LocalControlWitnessEvidence.DIFFERENT_OR_MALFORMED,
            observeLocalControlMismatch(otherWitness, path, witness)?.witness)
        assertEquals(LocalControlWitnessEvidence.ABSENT,
            observeLocalControlMismatch(request(other, "X-Unrelated: $witness"), path, witness)?.witness)
        assertEquals(LocalControlWitnessEvidence.DUPLICATE,
            observeLocalControlMismatch(request(other, "$header\r\n$header"), path, witness)?.witness)
        assertEquals(LocalControlTargetEvidence.NO_DIFFERENT_CANONICAL_TOKEN,
            observeLocalControlMismatch(noCanonical, path, witness)?.target)
        assertNull(observeLocalControlMismatch(sameWitness.dropLast(1), path, witness))
    }

    @Test fun onlySingleMalformedTargetWithExactIndependentWitnessCanRequestNeutralReference() {
        val path = "/control-01234567-89ab-cdef-0123-456789abcdef"
        val witness = "11111111-2222-3333-4444-555555555555"
        val header = "$LOCAL_CONTROL_WITNESS_HEADER: $witness"
        fun envelope(target: String, headers: String = header, method: String = "GET", version: String = "HTTP/1.1") =
            classifyLocalControlEnvelope("$method $target $version\r\nHost: 127.0.0.1\r\n$headers\r\n\r\n", path, witness)
        val damaged = listOf(path.replaceFirst("/control-", "/controlx"),
            path.replaceFirst("-89ab", "x89ab"), path.dropLast(1), path + "x")
        for (target in damaged) {
            assertEquals(LocalControlRequestShape.CORRELATED_TARGET_DAMAGE, envelope(target))
            assertEquals(LocalControlRequestShape.TARGET_MISMATCH, envelope(target, "X-Unrelated: $witness"))
            assertEquals(LocalControlRequestShape.TARGET_MISMATCH, envelope(target, "$header\r\n$header"))
            assertEquals(LocalControlRequestShape.TARGET_MISMATCH, envelope(target, method = "POST"))
            assertEquals(LocalControlRequestShape.TARGET_MISMATCH, envelope(target, version = "HTTP/1.0"))
        }
        val foreign = path.replaceFirst("01234567", "11234567")
        for (target in listOf(foreign, "/wrong", path.dropLast(2), path + "xx", path.uppercase(java.util.Locale.ROOT))) {
            assertEquals(LocalControlRequestShape.TARGET_MISMATCH, envelope(target))
        }
        assertEquals(LocalControlRequestShape.TARGET_MISMATCH, envelope(" $foreign"))
        assertEquals(LocalControlRequestShape.EXACT, envelope(path))
        val probe = ResearchProbe("http://127.0.0.1/", "core", 10, false, failure = ProbeFailure.RESPONSE,
            pathStage = ResearchPathStage.DESTINATION_HTTP, socksReplyCode = 0, transportDetail = "IO_ERROR")
        val correlated = LocalSocksResult(probe, false, 231, null, LocalControlEndpointState.REQUEST_MISMATCH,
            requestShape = LocalControlRequestShape.CORRELATED_TARGET_DAMAGE)
        assertTrue(correlated.mayVerifyShapeRejection())
        assertFalse(checkNotNull(correlated.preflightIssue(true)).retryable)
        assertFalse(checkNotNull(correlated.preflightIssue(true)).screeningShapeRejected)
        assertFalse(correlated.copy(requestShape = LocalControlRequestShape.TARGET_MISMATCH).mayVerifyShapeRejection())
        assertFalse(correlated.copy(endpointTxBytes = 1).mayVerifyShapeRejection())
        assertFalse(correlated.copy(probe = probe.copy(bytes = 1)).mayVerifyShapeRejection())
    }

    @Test fun onlyEmptyInterruptedHttpControlIsEligibleForFreshIsolatedRetry() {
        val probe = ResearchProbe("http://127.0.0.1/", "core", 100, false, failure = ProbeFailure.RESPONSE,
            pathStage = ResearchPathStage.DESTINATION_HTTP, socksReplyCode = 0, transportDetail = "IO_ERROR")
        val missing = LocalSocksResult(probe, false, null, null, LocalControlEndpointState.NOT_ACCEPTED)
        val empty = missing.copy(endpointRxBytes = 0, endpointState = LocalControlEndpointState.INCOMPLETE_REQUEST)
        val matched = missing.copy(matched = true, endpointRxBytes = 120, endpointState = LocalControlEndpointState.NONCE_MATCHED)
        for (result in listOf(missing, empty, matched)) {
            val issue = checkNotNull(result.preflightIssue(true))
            assertEquals("LOCAL_CONTROL_HTTP_INTERRUPTED", issue.reason)
            assertTrue(issue.localBatchFailure)
            assertFalse(checkNotNull(result.preflightIssue(false)).retryable)
        }
        val invalid = listOf(
            missing.copy(endpointState = LocalControlEndpointState.UNKNOWN),
            missing.copy(endpointState = LocalControlEndpointState.UNSETTLED),
            empty.copy(endpointRxBytes = 17),
            matched.copy(matched = false, endpointState = LocalControlEndpointState.REQUEST_MISMATCH),
            matched.copy(probe = probe.copy(bytes = 1)),
            matched.copy(probe = probe.copy(statusCode = 200)),
            matched.copy(probe = probe.copy(socksReplyCode = null)),
            matched.copy(probe = probe.copy(transportDetail = "CONTROL_BODY_HASH")),
            matched.copy(probe = probe.copy(failure = ProbeFailure.HTTP_STATUS)),
            matched.copy(probe = probe.copy(transportDetail = PROBE_IO_CLEANUP_UNVERIFIED)),
            matched.copy(probe = probe.copy(transportDetail = PROBE_EXECUTION_DEADLINE_OVERRUN))
        )
        invalid.forEach { assertFalse(checkNotNull(it.preflightIssue(true)).retryable) }
    }

    @Test fun closingDirectRetryIsBoundedAndNeverReplacesProof() = runBlocking {
        val failed = ResearchProbe("https://control.fixture/", "core", 10, false,
            failure = ProbeFailure.CONNECT, pathStage = ResearchPathStage.CONTEXT, transportDetail = "IO_ERROR")
        val passed = failed.copy(success = true, failure = null, statusCode = 204, transportDetail = "CONTROL_BODY_VERIFIED")
        val calls = mutableListOf<Boolean>()
        val labels = mutableListOf<String>()
        val proof = readStandardBoundary(ResearchControlEndpoint.ANDROID, "AFTER", 1, 1, { 200L },
            { direct ->
                calls += direct
                if (calls.size == 1) failed else passed.copy(socksReplyCode = if (direct) null else 0)
            }, { label, _, _ -> labels += label }, retryClosingDirect = true)
        assertEquals(listOf(true, true, false), calls)
        assertEquals(3, labels.distinct().size)
        assertNull(proof.first.socksReplyCode)
        assertEquals(0, proof.second.socksReplyCode)
        for ((boundary, error, enabled, expectedCalls) in listOf(
            RetryCase("AFTER", failed, true, 2),
            RetryCase("BEFORE", failed, true, 1),
            RetryCase("AFTER", failed.copy(failure = ProbeFailure.CERTIFICATE), true, 1),
            RetryCase("AFTER", failed, false, 1))) {
            var count = 0
            val result = runCatching { readStandardBoundary(ResearchControlEndpoint.ANDROID, boundary, 1, 1,
                { 200L }, { count++; error }, { _, _, _ -> }, retryClosingDirect = enabled) }
            assertTrue(result.exceptionOrNull() is ResearchBatchFault)
            assertEquals(expectedCalls, count)
        }
    }

    @Test fun directControlFaultKeepsInitialAndRetryEvidenceWithoutChangingTheDecision() = runBlocking {
        var count = 0
        var last: DirectControlStep? = null
        val fault = runCatching {
            readStandardBoundary(ResearchControlEndpoint.ANDROID, "AFTER", 145, 145, { 200L },
                measure = { direct ->
                    assertTrue(direct)
                    count++
                    last = if (count == 1) DirectControlStep.DNS_LOOKUP else DirectControlStep.TCP_CONNECT
                    val deadline = if (count == 1) 4000 else 491
                    ResearchProbe("https://control.fixture/", "core", deadline.toLong(), false,
                        failure = ProbeFailure.TIMEOUT, pathStage = ResearchPathStage.CONTEXT,
                        transportDetail = "PROBE_DEADLINE", deadlineMs = deadline)
                }, diagnostic = { _, _, valid -> assertFalse(valid) }, retryClosingDirect = true,
                directStep = { last }, diagnosticPhase = "VALIDATION")
        }.exceptionOrNull() as ResearchBatchFault
        assertEquals(2, count)
        assertEquals("STANDARD_CONTROL_AFTER_DIRECT_ANDROID_PROBE_DEADLINE", fault.issue.reason)
        assertFalse(fault.issue.retryable)
        val evidence = checkNotNull(fault.diagnosticStandardControl)
        assertEquals("VALIDATION", evidence.phase)
        assertEquals(DirectControlStep.DNS_LOOKUP, evidence.initial.lastDirectStep)
        assertEquals(4000, evidence.initial.deadlineMs)
        assertEquals(DirectControlStep.TCP_CONNECT, evidence.retry?.lastDirectStep)
        assertEquals(491, evidence.retry?.deadlineMs)
        assertEquals(evidence, fault.withIssue(fault.issue.copy(completed = 144)).diagnosticStandardControl)
        assertNull(fault.withIssue(fault.issue.copy(reason = "OTHER_FAULT")).diagnosticStandardControl)
    }

    @Test fun closingWindowExpirationKeepsEarlierProbeWithoutInventingRetry() = runBlocking {
        var count = 0
        val fault = runCatching {
            readStandardBoundary(ResearchControlEndpoint.ANDROID, "AFTER", 145, 145, { 200L },
                measure = {
                    count++
                    if (count == 2) throw ResearchBatchFault(ResearchTransportIssue(ResearchPathStage.CONTEXT,
                        "STANDARD_CONTROL_AFTER_WINDOW_EXPIRED", 145, 145, 145, retryable = false))
                    ResearchProbe("https://control.fixture/", "core", 4000L, false,
                        failure = ProbeFailure.TIMEOUT, pathStage = ResearchPathStage.CONTEXT,
                        transportDetail = "PROBE_DEADLINE", deadlineMs = 4000)
                }, diagnostic = { _, _, _ -> }, retryClosingDirect = true,
                directStep = { DirectControlStep.DNS_LOOKUP }, diagnosticPhase = "VALIDATION")
        }.exceptionOrNull() as ResearchBatchFault
        assertEquals("STANDARD_CONTROL_AFTER_WINDOW_EXPIRED", fault.issue.reason)
        val evidence = checkNotNull(fault.diagnosticStandardControl)
        assertEquals(DirectControlStep.DNS_LOOKUP, evidence.initial.lastDirectStep)
        assertNull(evidence.retry)
        assertEquals("STANDARD_CONTROL_AFTER_WINDOW_EXPIRED", evidence.retryWithoutProbeReason)
    }

    private data class RetryCase(val boundary: String, val probe: ResearchProbe, val enabled: Boolean, val attempts: Int)

}
