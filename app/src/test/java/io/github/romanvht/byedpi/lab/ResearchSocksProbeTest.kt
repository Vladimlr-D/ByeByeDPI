package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class ResearchSocksProbeTest {
    @Test fun standardControlScopesTlsFailureToWorkerAndChangesEndpointOnlyAtOpening() = runBlocking {
        val android = ResearchControlEndpoint.ANDROID
        val cloudflare = ResearchControlEndpoint.CLOUDFLARE
        val valid = ResearchProbe("https://fixture.invalid/", "core", 30, true, 204,
            pathStage = ResearchPathStage.DESTINATION_HTTP, transportDetail = "CONTROL_BODY_VERIFIED")
        val tls = valid.copy(success = false, statusCode = null, failure = ProbeFailure.TLS,
            pathStage = ResearchPathStage.DESTINATION_TLS, transportDetail = null)
        val deadline = tls.copy(failure = ProbeFailure.SOCKS, socksReplyCode = null,
            pathStage = ResearchPathStage.SOCKS_CONNECT, transportDetail = "PROBE_DEADLINE")
        val calls = mutableListOf<String>()
        suspend fun boundary(endpoint: ResearchControlEndpoint, name: String, direct: ResearchProbe,
                             worker: ResearchProbe): Pair<ResearchStandardObservation, ResearchStandardObservation> =
            readStandardBoundary(endpoint, name, 4, 4, { 200L }, { if (it) direct else worker },
                diagnostic = { label, _, _ -> calls.add(label) })
        val opening = readStandardOpening(android) { endpoint ->
            boundary(endpoint, "BEFORE", valid, (if (endpoint == android) tls else valid).copy(socksReplyCode = 0))
        }
        assertEquals(cloudflare, opening.endpoint)
        assertEquals(listOf("STANDARD_CONTROL_BEFORE_DIRECT_ANDROID", "STANDARD_CONTROL_BEFORE_WORKER_ANDROID",
            "STANDARD_CONTROL_BEFORE_DIRECT_CLOUDFLARE", "STANDARD_CONTROL_BEFORE_WORKER_CLOUDFLARE"), calls)
        val closing = runCatching { boundary(opening.endpoint, "AFTER", valid, deadline) }.exceptionOrNull() as ResearchBatchFault
        assertTrue(closing.issue.localBatchFailure)
        assertEquals("STANDARD_CONTROL_AFTER_WORKER_CLOUDFLARE_PROBE_DEADLINE", closing.issue.reason)
        assertEquals(4, closing.issue.invalid)

        val missingDirect = runCatching { boundary(android, "BEFORE", tls, valid.copy(socksReplyCode = 0)) }
            .exceptionOrNull() as ResearchBatchFault
        assertFalse(missingDirect.issue.localBatchFailure)
        assertEquals("STANDARD_CONTROL_BEFORE_DIRECT_ANDROID_TLS", missingDirect.issue.reason)
        assertEquals("STANDARD_CONTROL_BEFORE_DIRECT_ANDROID", calls.last())
        val certificate = runCatching { boundary(android, "BEFORE", valid, tls.copy(failure = ProbeFailure.CERTIFICATE, socksReplyCode = 0)) }
            .exceptionOrNull() as ResearchBatchFault
        assertFalse(certificate.issue.retryable)
    }

    @Test fun matchedLoopbackDeadlinesKeepRequestAndContentContractConstant() = runBlocking {
        val expected = ResearchControlResponse(4, "230d8358dc8e8890b4c58deeb62912ee2f20357ae92a5cc861b98e68fe31acb5")
        val requests = java.util.concurrent.LinkedBlockingQueue<String>()
        val served = java.util.concurrent.CompletableFuture<Unit>()
        ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 4000
            thread(isDaemon = true) {
                try {
                    repeat(2) {
                        server.accept().use { socket ->
                            socket.soTimeout = 3000
                            val (domain, input) = negotiate(socket)
                            requests.put(domain + " " + input.readLine())
                            while (input.readLine().orEmpty().isNotEmpty()) Unit
                            val output = socket.getOutputStream()
                            output.write("HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nb".toByteArray())
                            Thread.sleep(500)
                            runCatching { output.write("ody".toByteArray()) }
                        }
                    }
                    served.complete(Unit)
                } catch (issue: Throwable) {
                    served.completeExceptionally(issue)
                }
            }
            val client = ResearchProbeClient(server.localPort) { System.nanoTime() / 1_000_000L }
            val url = "http://127.0.0.1/control"
            val short = client.measureControl(url, expected, 250)
            val long = client.measureControl(url, expected, 1800)
            served.get(5, TimeUnit.SECONDS)
            assertEquals(ProbeFailure.TIMEOUT, short.failure)
            assertEquals(ResearchPathStage.DESTINATION_HTTP, short.pathStage)
            assertTrue(short.transportDetail in listOf("PROBE_DEADLINE", "SOCKET_TIMEOUT"))
            assertEquals(250, short.deadlineMs)
            assertTrue(long.success)
            assertEquals("CONTROL_BODY_VERIFIED", long.transportDetail)
            assertEquals(1800, long.deadlineMs)
            assertEquals(listOf("127.0.0.1 GET /control HTTP/1.1", "127.0.0.1 GET /control HTTP/1.1"), requests.toList())
        }
    }

    @Test(timeout = 45000) fun localEndpointObservationsDistinguishRelayInterruptionFromWrongNonce() = runBlocking {
        suspend fun sample(mode: String): LocalSocksResult {
            val served = java.util.concurrent.CompletableFuture<Unit>()
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
                server.soTimeout = 4000
                thread(isDaemon = true) {
                    try {
                        server.accept().use { proxy ->
                            proxy.soTimeout = 4000
                            val input = DataInputStream(proxy.getInputStream())
                            val output = proxy.getOutputStream()
                            check(ByteArray(3).also(input::readFully).contentEquals(byteArrayOf(5, 1, 0)))
                            output.write(byteArrayOf(5, 0))
                            check(ByteArray(4).also(input::readFully).contentEquals(byteArrayOf(5, 1, 0, 1)))
                            check(ByteArray(4).also(input::readFully).contentEquals(byteArrayOf(127, 0, 0, 1)))
                            val endpointPort = input.readUnsignedShort()
                            output.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0, 0))
                            val request = StringBuilder()
                            while (request.length < 2048 && !request.endsWith("\r\n\r\n")) {
                                val byte = input.read()
                                check(byte >= 0)
                                request.append(byte.toChar())
                            }
                            if (mode != "drop-before-endpoint") {
                                java.net.Socket("127.0.0.1", endpointPort).use { endpoint ->
                                    endpoint.soTimeout = 4000
                                    val payload = when (mode) {
                                        "wrong-nonce" -> "GET /wrong HTTP/1.1\r\n\r\n"
                                        "method-case" -> request.toString().replaceFirst("GET ", "get ")
                                        "http-version" -> request.toString().replaceFirst("HTTP/1.1", "HTTP/1.0")
                                        "extra-space" -> request.toString().replaceFirst("GET ", "GET  ")
                                        "other-method" -> request.toString().replaceFirst("GET ", "POST ")
                                        "other-version" -> request.toString().replaceFirst("HTTP/1.1", "HTTP/1.10")
                                        "other-method-wrong-nonce" -> "POST /wrong HTTP/1.1\r\n\r\n"
                                        "correlated-other" -> request.toString().replaceFirst("GET ", "GET  ").replaceFirst(" HTTP/1.1", "x HTTP/1.1")
                                        "correlated-target-damage" -> request.toString().replaceFirst("/control-", "/controlx")
                                        "foreign-valid-nonce" -> {
                                            val at = request.indexOf("/control-") + "/control-".length
                                            request.toString().replaceRange(at, at + 1, if (request[at] == '0') "1" else "0")
                                        }
                                        "missing-witness" -> request.toString().split("\r\n").filterNot { it.startsWith("$LOCAL_CONTROL_WITNESS_HEADER:") }.joinToString("\r\n")
                                        "duplicate-witness" -> request.toString().replace("\r\n\r\n", "\r\n" + request.toString().split("\r\n").single { it.startsWith("$LOCAL_CONTROL_WITNESS_HEADER:") } + "\r\n\r\n")
                                        else -> request.toString()
                                    }
                                    endpoint.getOutputStream().write(payload.toByteArray(Charsets.US_ASCII))
                                    val response = endpoint.getInputStream().readBytes()
                                    if (mode == "valid") output.write(response)
                                    if (mode in setOf("wrong-nonce", "method-case", "http-version", "extra-space", "other-method", "other-version", "other-method-wrong-nonce", "correlated-other", "missing-witness", "duplicate-witness", "correlated-target-damage", "foreign-valid-nonce")) check(response.isEmpty())
                                    // For a verified request with a dropped response, the
                                    // endpoint sends its genuine body but the relay omits it.
                                }
                            }
                        }
                        served.complete(Unit)
                    } catch (issue: Throwable) {
                        served.completeExceptionally(issue)
                    }
                }
                val result = localSocksProbeWithClock(server.localPort, true, { System.nanoTime() / 1_000_000L })
                served.get(5, TimeUnit.SECONDS)
                return result
            }
        }

        val valid = sample("valid")
        assertTrue(valid.matched)
        assertTrue(valid.probe.success)
        assertEquals(LocalControlEndpointState.RESPONSE_SENT, valid.endpointState)
        assertNull(valid.preflightIssue(true))
        val absent = sample("drop-before-endpoint")
        assertFalse(absent.probe.success)
        assertEquals(LocalControlEndpointState.NOT_ACCEPTED, absent.endpointState)
        assertEquals("LOCAL_CONTROL_HTTP_INTERRUPTED", absent.preflightIssue(true)?.reason)
        assertTrue(checkNotNull(absent.preflightIssue(true)).localBatchFailure)
        val dropped = sample("drop-after-endpoint")
        assertTrue(dropped.matched)
        assertFalse(dropped.probe.success)
        assertEquals(LocalControlEndpointState.RESPONSE_SENT, dropped.endpointState)
        assertTrue(checkNotNull(dropped.preflightIssue(true)).localBatchFailure)
        val mismatch = sample("wrong-nonce")
        assertFalse(mismatch.matched)
        assertEquals(LocalControlEndpointState.REQUEST_MISMATCH, mismatch.endpointState)
        assertFalse(checkNotNull(mismatch.preflightIssue(true)).retryable)
        assertEquals(LocalControlRequestShape.TARGET_MISMATCH, mismatch.requestShape)
        assertFalse(mismatch.mayVerifyShapeRejection())
        val malformed = sample("extra-space")
        assertFalse(malformed.matched)
        assertFalse(malformed.probe.success)
        assertEquals(LocalControlEndpointState.REQUEST_MISMATCH, malformed.endpointState)
        assertEquals(LocalControlRequestShape.OTHER_TARGET_SEPARATOR, malformed.requestShape)
        assertFalse(malformed.mayVerifyShapeRejection())
        assertFalse(checkNotNull(malformed.preflightIssue(true)).retryable)
        val wrongTargetAndMethod = sample("other-method-wrong-nonce")
        assertFalse(wrongTargetAndMethod.matched)
        assertFalse(wrongTargetAndMethod.probe.success)
        assertEquals(LocalControlRequestShape.TARGET_MISMATCH, wrongTargetAndMethod.requestShape)
        assertFalse(wrongTargetAndMethod.mayVerifyShapeRejection())
        for (mode in listOf("missing-witness", "duplicate-witness")) {
            val rejected = sample(mode)
            assertFalse(rejected.matched)
            assertFalse(rejected.probe.success)
            assertEquals(LocalControlRequestShape.CONTROL_WITNESS_MISMATCH, rejected.requestShape)
            assertFalse(rejected.mayVerifyShapeRejection())
        }
        val foreign = sample("foreign-valid-nonce")
        assertFalse(foreign.matched)
        assertFalse(foreign.probe.success)
        assertEquals(LocalControlRequestShape.TARGET_MISMATCH, foreign.requestShape)
        assertFalse(foreign.mayVerifyShapeRejection())
        for ((mode, shape) in listOf("correlated-other" to LocalControlRequestShape.CORRELATED_OTHER,
            "correlated-target-damage" to LocalControlRequestShape.CORRELATED_TARGET_DAMAGE,
            "method-case" to LocalControlRequestShape.METHOD_CASE,
            "http-version" to LocalControlRequestShape.HTTP_VERSION,
            "other-method" to LocalControlRequestShape.OTHER_TARGET_METHOD_VERSION,
            "other-version" to LocalControlRequestShape.OTHER_TARGET_METHOD_VERSION)) {
            val rejected = sample(mode)
            assertFalse(rejected.probe.success)
            assertFalse(rejected.matched)
            assertEquals(LocalControlEndpointState.REQUEST_MISMATCH, rejected.endpointState)
            assertEquals(shape, rejected.requestShape)
            assertTrue(rejected.mayVerifyShapeRejection())
            assertFalse(checkNotNull(rejected.preflightIssue(true)).retryable)
            assertFalse(checkNotNull(rejected.preflightIssue(true)).screeningShapeRejected)
        }
    }

    @Test fun controlRequiresCompleteIdentityEncodedBodyWithExactHash() = runBlocking {
        val expected = ResearchControlResponse(4, "230d8358dc8e8890b4c58deeb62912ee2f20357ae92a5cc861b98e68fe31acb5")
        val header = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 4\r\n"
        val genuine = exchange("core", "$header\r\nbody", expected)
        assertTrue(genuine.success)
        assertEquals("CONTROL_BODY_VERIFIED", genuine.transportDetail)
        assertEquals(header.length + 6, genuine.bytes)
        assertEquals("CONTROL_BODY_TRUNCATED", exchange("core", "$header\r\nbod", expected).transportDetail)
        assertEquals("CONTROL_BODY_HASH", exchange("core", "$header\r\nfake", expected).transportDetail)
        assertEquals("CONTROL_TRAILING_BYTES", exchange("core", "$header\r\nbody!", expected).transportDetail)
        assertEquals("CONTROL_CONTENT_ENCODING",
            exchange("core", "${header}Content-Encoding: gzip\r\n\r\nbody", expected).transportDetail)
        assertEquals("CONTROL_BODY_FRAMING",
            exchange("core", "${header}Transfer-Encoding: chunked\r\n\r\nbody", expected).transportDetail)
        assertEquals("CONTROL_CONTENT_LENGTH",
            exchange("core", "${header}Content-Length: 4\r\n\r\nbody", expected).transportDetail)
        val redirect = exchange("core", "HTTP/1.1 302 Found\r\nLocation: /elsewhere\r\n\r\n", expected)
        assertEquals(ProbeFailure.HTTP_STATUS, redirect.failure)
        assertFalse(redirect.success)
    }

    @Test fun preservesHostnameAndPathAndRejectsFailedResourceContracts() = runBlocking {
        val response = "HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: 3\r\n\r\nPNG"
        val accepted = exchange("images", response)
        assertTrue(accepted.success)
        assertEquals(1, accepted.plannedOrdinal)
        assertEquals(1, accepted.repeatOrdinal)
        assertEquals(3000, accepted.deadlineMs)
        assertEquals(response.length, accepted.bytes)
        val notAnImage = exchange("images", response.replace("image/png", "text/html"))
        assertEquals(ProbeFailure.RESPONSE, notAnImage.failure)
        val redirect = exchange("core", "HTTP/1.1 302 Found\r\nLocation: /elsewhere\r\n\r\n")
        assertEquals(302, redirect.statusCode)
        assertEquals(ProbeFailure.HTTP_STATUS, redirect.failure)
        val oversized = exchange("core", "HTTP/1.1 200 OK\r\nX-Test: " + "x".repeat(9000))
        assertEquals(ProbeFailure.RESPONSE, oversized.failure)
        assertEquals(ResearchExpert.MAX_HTTP_BYTES_PER_PROBE, oversized.bytes)
    }

    @Test fun ordinaryHttpSuccessRequiresAnIntactSampleAndMatchingRange() = runBlocking {
        assertEquals("HTTP_BODY_TRUNCATED", exchange("core",
            "HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nb").transportDetail)
        val matched = exchange("core", "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-3/10\r\nContent-Length: 4\r\n\r\nbody")
        assertTrue(matched.success)
        assertEquals("HTTP_SAMPLE_VERIFIED", matched.transportDetail)
        assertEquals("HTTP_RANGE_INVALID", exchange("core",
            "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 2-3/10\r\n\r\ndy").transportDetail)
        assertEquals("HTTP_RANGE_LENGTH", exchange("core",
            "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-3/10\r\nContent-Length: 1\r\n\r\nb").transportDetail)
        assertEquals("HTTP_BODY_FRAMING", exchange("core",
            "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nContent-Length: 4\r\n\r\n4\r\nbody\r\n0\r\n\r\n").transportDetail)
        assertTrue(exchange("core", "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n4\r\nbody\r\n0\r\n\r\n").success)
        for (code in listOf(202, 204, 403, 429, 503)) {
            val result = exchange("core", "HTTP/1.1 $code Other\r\n\r\nbody")
            assertFalse(result.success)
            assertEquals(code, result.statusCode)
            assertEquals(ProbeFailure.HTTP_STATUS, result.failure)
        }
    }

    @Test fun distinguishesBrokenLocalGreetingFromAValidDestinationRefusal() = runBlocking {
        suspend fun sample(replyGreeting: ByteArray, reply: Int?, suffix: ByteArray = byteArrayOf(0, 1, 127, 0, 0, 1, 0, 0)): ResearchProbe {
            return ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
                server.soTimeout = 4000
                val handled = java.util.concurrent.CompletableFuture<Unit>()
                thread(isDaemon = true) {
                    try {
                        server.accept().use { socket ->
                            socket.soTimeout = 4000
                            val input = DataInputStream(socket.getInputStream())
                            val output = socket.getOutputStream()
                            check(ByteArray(3).also(input::readFully).contentEquals(byteArrayOf(5, 1, 0)))
                            output.write(replyGreeting)
                            if (reply != null) {
                                check(ByteArray(4).also(input::readFully).contentEquals(byteArrayOf(5, 1, 0, 3)))
                                val length = input.readUnsignedByte()
                                input.readFully(ByteArray(length + 2))
                                output.write(byteArrayOf(5, reply.toByte()) + suffix)
                            }
                        }
                        handled.complete(Unit)
                    } catch (issue: Throwable) {
                        handled.completeExceptionally(issue)
                    }
                }
                val result = ResearchProbeClient(server.localPort) { System.nanoTime() / 1_000_000L }
                    .measure(listOf(ResearchResource("http://fixture.example/", "core")), ResearchProfile.quick).single()
                handled.get(5, TimeUnit.SECONDS)
                result
            }
        }
        val invalid = sample(byteArrayOf(4, 0), null)
        assertEquals(ProbeFailure.SOCKS, invalid.failure)
        assertEquals("INVALID_GREETING", invalid.transportDetail)
        assertEquals(ResearchPathStage.SOCKS_GREETING, invalid.pathStage)
        assertNull(invalid.socksReplyCode)
        val refused = sample(byteArrayOf(5, 0), 4)
        assertEquals(ProbeFailure.CONNECT, refused.failure)
        assertEquals(ResearchPathStage.SOCKS_CONNECT, refused.pathStage)
        assertEquals(4, refused.socksReplyCode)
        assertEquals("DESTINATION_HOST_UNREACHABLE", refused.transportDetail)
        assertNull(transportIssue(listOf(refused), 1))
        val truncated = sample(byteArrayOf(5, 0), 4, byteArrayOf(0, 1))
        assertEquals(ProbeFailure.SOCKS, truncated.failure)
        assertEquals("UNEXPECTED_EOF", truncated.transportDetail)
        val unknown = sample(byteArrayOf(5, 0), 255)
        assertEquals(ProbeFailure.SOCKS, unknown.failure)
        assertEquals("INVALID_CONNECT_REPLY", unknown.transportDetail)
        val network = sample(byteArrayOf(5, 0), 3)
        assertEquals(ProbeFailure.CONNECT, network.failure)
        assertEquals("DESTINATION_NETWORK_UNREACHABLE", network.transportDetail)
        val mixed = transportIssue(List(11) { refused } + invalid, 12)!!
        assertEquals("Isolated worker SOCKS protocol failures: 1/12 probes", mixed.technicalMessage)
        assertTrue(mixed.retryable)
        assertEquals(mapOf("SOCKS_GREETING" to 1), mixed.stageCounts)
        assertEquals(mapOf(4 to 11), mixed.replyCodes)
    }

    @Test fun aTimedOutConnectOnAnIndependentlyBoundMixedSeriesStaysDiagnosticOnly() = runBlocking {
        val profile = ResearchProfile.quick.copy(timeoutSeconds = 1)
        val stalled = ResearchResource("http://stalled.fixture.test/", "core")
        val working = ResearchResource("http://working.fixture.test/", "core")
        val consumed = java.util.concurrent.CompletableFuture<Unit>()
        val timeout = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            server.soTimeout = 4000
            thread(isDaemon = true) {
                try {
                    server.accept().use { socket ->
                        socket.soTimeout = 4000
                        val input = DataInputStream(socket.getInputStream())
                        check(ByteArray(3).also(input::readFully).contentEquals(byteArrayOf(5, 1, 0)))
                        socket.getOutputStream().write(byteArrayOf(5, 0))
                        check(ByteArray(4).also(input::readFully).contentEquals(byteArrayOf(5, 1, 0, 3)))
                        val length = input.readUnsignedByte()
                        input.readFully(ByteArray(length + 2))
                        check(input.read() == -1)
                    }
                    consumed.complete(Unit)
                } catch (issue: Throwable) {
                    consumed.completeExceptionally(issue)
                }
            }
            ResearchProbeClient(server.localPort) { System.nanoTime() / 1_000_000L }.measure(listOf(stalled), profile).single()
        }
        consumed.get(5, TimeUnit.SECONDS)
        assertEquals(ResearchPathStage.SOCKS_CONNECT, timeout.pathStage)
        assertEquals(ProbeFailure.SOCKS, timeout.failure)
        assertNull(timeout.socksReplyCode)
        val success = exchange("core", "HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nbody")
            .copy(url = working.url, plannedOrdinal = 2, deadlineMs = 1000)
        fun id() = java.util.UUID.randomUUID().toString()
        val task = ResearchWorkerTask(id(), id(), id(), id())
        val origin = ResearchMeasurementOrigin(1840, "a".repeat(40), id())
        val targets = listOf(stalled, working)
        val plan = ResearchPlan(false, "", 42, targets, emptyList(), profile, 90, 60, 200,
            "fixture", 22L, emptyList(), emptyMap(), "fixture.test")
        val report = ResearchReport(task.runId, 0, plan, controlMode = ResearchControlMode.STANDARD)
        val trail = ResearchStandardControlTrail(ResearchControlEndpoint.ANDROID.contractSha256, 12, 14,
            ResearchStandardObservation(id(), 10, null), ResearchStandardObservation(id(), 11, 0),
            ResearchStandardObservation(id(), 15, null), ResearchStandardObservation(id(), 16, 0))
        val raw = ResearchMeasurement("configuration", null, 0, ResearchPhase.CONTROL, profile,
            listOf(timeout, success), "fixture", 321, targets, ADAPTIVE_SCORING_VERSION, task, origin)
        val bound = raw.copy(routeReceipt = ResearchRouteReceipt(task, origin, 22L, id(), raw.appliedStrategyHash(), standard = trail))
        assertTrue(bound.batchTransportIssue(report, targets)!!.isolatedConnectTimeout)
        assertEquals(List(2) { EvidenceOutcome.INVALID }, bound.evidenceOutcomes(report))
        assertNull(report.assessment(bound).networkRating)
        assertFalse(raw.batchTransportIssue(report, targets)!!.isolatedConnectTimeout)
        assertFalse(bound.copy(probes = listOf(timeout, success.copy(plannedOrdinal = 1)))
            .batchTransportIssue(report, targets)!!.isolatedConnectTimeout)
        assertFalse(bound.copy(probes = listOf(timeout.copy(pathStage = ResearchPathStage.SOCKS_GREETING), success))
            .batchTransportIssue(report, targets)!!.isolatedConnectTimeout)
        assertFalse(bound.copy(probes = listOf(timeout, timeout.copy(url = working.url, plannedOrdinal = 2)))
            .batchTransportIssue(report, targets)!!.isolatedConnectTimeout)
        assertFalse(bound.copy(engine = "stale").batchTransportIssue(report, targets)!!.isolatedConnectTimeout)
        val adaptive = report.copy(controlMode = ResearchControlMode.ADAPTIVE)
        val greeting = timeout.copy(pathStage = ResearchPathStage.SOCKS_GREETING, transportDetail = "SOCKET_TIMEOUT")
        val validation = bound.copy(phase = ResearchPhase.VALIDATION, probes = listOf(greeting, success))
        val local = checkNotNull(validation.batchTransportIssue(adaptive, targets))
        assertTrue(local.isolatedAdaptiveSocksTimeout)
        assertTrue(local.localBatchFailure)
        assertEquals(List(2) { EvidenceOutcome.INVALID }, validation.evidenceOutcomes(adaptive))
        assertNull(adaptive.assessment(validation).networkRating)
        assertFalse(validation.batchTransportIssue(report, targets)!!.localBatchFailure)
        for (invalid in listOf(
            greeting.copy(transportDetail = "INVALID_GREETING"),
            greeting.copy(transportDetail = "UNEXPECTED_EOF"),
            greeting.copy(socksReplyCode = 0),
            greeting.copy(plannedOrdinal = 2),
        )) {
            assertFalse(validation.copy(probes = listOf(invalid, success))
                .batchTransportIssue(adaptive, targets)!!.localBatchFailure)
        }
        assertFalse(validation.copy(routeReceipt = null).batchTransportIssue(adaptive, targets)!!.localBatchFailure)
        assertFalse(validation.copy(probes = listOf(greeting, greeting.copy(url = working.url, plannedOrdinal = 2)))
            .batchTransportIssue(adaptive, targets)!!.localBatchFailure)
        val mixedTargets = listOf(stalled, working, ResearchResource("http://third.fixture.test/", "core"))
        val mixedReport = adaptive.copy(plan = adaptive.plan.copy(resources = mixedTargets))
        val mixed = validation.copy(expectedResources = mixedTargets, probes = listOf(greeting,
            timeout.copy(url = working.url, plannedOrdinal = 2), success.copy(url = mixedTargets[2].url, plannedOrdinal = 3)))
        assertTrue(mixed.batchTransportIssue(mixedReport, mixedTargets)!!.isolatedAdaptiveSocksTimeout)
        assertTrue(mixed.evidenceOutcomes(mixedReport).all { it == EvidenceOutcome.INVALID })
        // Reproduces diagnostic #20: a complete preliminary batch with one
        // unanswered SOCKS CONNECT is retryable, but not scored or learned.
        val screening = bound.copy(phase = ResearchPhase.SCREENING,
            routeReceipt = ResearchRouteReceipt(task, origin, 22L, id(), raw.appliedStrategyHash(),
                screening = ResearchScreeningControlTrail(id(), task.workerInstanceId, 321, 10, 12, 14,
                    22L, true, 200, 0, "CONTROL_BODY_VERIFIED")))
        assertTrue(screening.batchTransportIssue(adaptive, targets)!!.localBatchFailure)
        assertTrue(screening.evidenceOutcomes(adaptive).all { it == EvidenceOutcome.INVALID })
        assertNull(adaptive.assessment(screening).networkRating)
        assertFalse(screening.copy(routeReceipt = null).batchTransportIssue(adaptive, targets)!!.localBatchFailure)
        assertFalse(screening.copy(probes = listOf(timeout.copy(transportDetail = "INVALID_GREETING"), success))
            .batchTransportIssue(adaptive, targets)!!.localBatchFailure)
        assertFalse(screening.copy(probes = listOf(timeout, timeout.copy(url = working.url, plannedOrdinal = 2)))
            .batchTransportIssue(adaptive, targets)!!.localBatchFailure)
        assertFalse(screening.copy(probes = listOf(timeout, success.copy(plannedOrdinal = 1)))
            .batchTransportIssue(adaptive, targets)!!.localBatchFailure)

        // Complete mandatory scope and an unresolved optional target, using the
        // real socket deadline above. Full evidence and learning stay unavailable.
        val optional = stalled.copy(category = "morphe-support")
        val coreTargets = listOf(optional, working)
        val newReport = adaptive.copy(plan = adaptive.plan.copy(resources = coreTargets),
            algorithmVersion = ResearchReport.SCOPED_SCREENING_ALGORITHM, adaptiveFromSequence = 0)
        val scoped = screening.copy(expectedResources = coreTargets,
            probes = listOf(timeout.copy(category = optional.category), success),
            command = raw.command, observedAtMs = 100L)
        assertNotNull(scoped.screeningCoreEvidence(newReport))
        assertNull(scoped.routeEvidence(newReport))
        assertEquals(listOf(EvidenceOutcome.INVALID, EvidenceOutcome.PRELIMINARY), scoped.evidenceOutcomes(newReport))
        assertTrue(scoped.acceptsEvidence(newReport))
        val score = newReport.assessment(scoped)
        assertEquals(MeasurementValidity.VALID, score.validity)
        assertEquals(1, score.resourceCount)
        assertEquals(1, score.totalProbes)
        assertEquals(1, score.unresolvedOptionalProbes)
        assertEquals(100.0, score.availability!!, 0.0)
        assertNull(scoped.assessment().networkRating)
        val saved = newReport.copy(measurements = listOf(scoped))
        assertEquals(listOf(scoped), saved.preliminaryCandidates(10))
        assertTrue(saved.confirmed.isEmpty())
        assertTrue(saved.localHypothesesAt(0).isEmpty())
        assertFalse(scoped.meetsTarget(newReport.plan))
        assertFalse(scoped.acceptsEvidence(newReport.copy(algorithmVersion = ResearchReport.PROGRESSIVE_DEPTH_ALGORITHM)))
        assertFalse(scoped.acceptsEvidence(newReport.copy(controlMode = ResearchControlMode.STANDARD)))
        assertFalse(scoped.copy(phase = ResearchPhase.VALIDATION).acceptsEvidence(newReport))
        assertFalse(scoped.copy(routeReceipt = null).acceptsEvidence(newReport))
        assertFalse(scoped.copy(engine = "stale").acceptsEvidence(newReport))
        assertFalse(scoped.copy(probes = listOf(scoped.probes.first().copy(pathStage = ResearchPathStage.SOCKS_GREETING), success))
            .acceptsEvidence(newReport))
        assertFalse(scoped.copy(probes = listOf(scoped.probes.first(), success.copy(plannedOrdinal = 1)))
            .acceptsEvidence(newReport))
        assertFalse(scoped.copy(probes = listOf(scoped.probes.first(), success.copy(success = false,
            socksReplyCode = null, failure = ProbeFailure.SOCKS, pathStage = ResearchPathStage.SOCKS_CONNECT,
            transportDetail = "PROBE_DEADLINE"))).acceptsEvidence(newReport))
        assertFalse(scoped.copy(probes = listOf(scoped.probes.first(), success.copy(socksReplyCode = 4)))
            .acceptsEvidence(newReport))
    }

    @Test fun contentDiagnosticReadsRealWorkerBytesWithoutChangingHttpVerdict() = runBlocking {
        val contract = ResourceContentContract("fixture.prefix.v1", ResourceContentLevel.PREFIX, "MATCH") { sample ->
            if (sample?.contentType == "image/png" && sample.body.contentEquals("PNG".toByteArray())) "MATCH" else "MISMATCH"
        }
        val header = "HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: 3\r\n\r\n"
        val valid = exchange("images", header + "PNG", content = contract)
        val invalid = exchange("images", header + "BAD", content = contract)
        val legacy = exchange("images", header + "PNG")
        assertTrue(valid.success)
        assertTrue(invalid.success) // legacy HTTP sample remains distinct from typed content.
        assertEquals(ResourceHttpOutcome.CONTENT_PREFIX_VERIFIED, valid.contentObservation?.outcome)
        assertEquals(ResourceHttpOutcome.CONTENT_NOT_VERIFIED, invalid.contentObservation?.outcome)
        assertNull(legacy.contentObservation)
        assertEquals(1, valid.plannedOrdinal)
        assertEquals(1, valid.repeatOrdinal)
        assertEquals(3000, valid.deadlineMs)
        assertEquals(legacy.bytes, valid.bytes)
        assertEquals("HTTP_SAMPLE_VERIFIED", invalid.transportDetail)
    }

    private suspend fun exchange(kind: String, response: String, expected: ResearchControlResponse? = null,
                                 content: ResourceContentContract? = null): ResearchProbe {
        val transcript = java.util.concurrent.CompletableFuture<Pair<String, String>>()
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 4000
            thread(isDaemon = true) {
                try {
                    server.accept().use { socket ->
                        socket.soTimeout = 4000
                        val output = socket.getOutputStream()
                        val (domain, request) = negotiate(socket)
                        val firstLine = request.readLine()
                        while (request.readLine().orEmpty().isNotEmpty()) Unit
                        output.write(response.toByteArray(Charsets.US_ASCII))
                        transcript.complete(domain to firstLine)
                    }
                } catch (issue: Throwable) {
                    transcript.completeExceptionally(issue)
                }
            }
            val client = ResearchProbeClient(server.localPort) { System.nanoTime() / 1_000_000L }
            val host = if (expected == null) "example.org" else "127.0.0.1"
            val result = if (expected == null) {
                val resource = ResearchResource("http://$host/maps?q=1", kind)
                if (content == null) client.measure(listOf(resource), ResearchProfile.quick).single()
                else client.measureWithContent(listOf(resource), ResearchProfile.quick, null,
                    mapOf(resource to content)).single()
            } else {
                client.measureControl("http://$host/maps?q=1", expected, 3000)
            }
            assertEquals(host to "GET /maps?q=1 HTTP/1.1", transcript.get(5, TimeUnit.SECONDS))
            return result
        }
    }

    private fun negotiate(socket: java.net.Socket): Pair<String, java.io.BufferedReader> {
        val input = DataInputStream(socket.getInputStream())
        val output = socket.getOutputStream()
        val greeting = ByteArray(3).also(input::readFully)
        check(greeting.contentEquals(byteArrayOf(5, 1, 0)))
        output.write(byteArrayOf(5, 0))
        val connect = ByteArray(4).also(input::readFully)
        check(connect.contentEquals(byteArrayOf(5, 1, 0, 3)))
        val domain = ByteArray(input.readUnsignedByte()).also(input::readFully).toString(Charsets.US_ASCII)
        check(input.readUnsignedShort() == 80)
        output.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0, 0))
        return domain to input.bufferedReader()
    }

    @Test(timeout = 20000) fun nonHttpNonceControlOverActualSocksRelayRejectsWrongRequestAndReply() = runBlocking {
        suspend fun sample(mode: String): LocalNonceSocksResult {
            val served = java.util.concurrent.CompletableFuture<Unit>()
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
                server.soTimeout = 4000
                thread(isDaemon = true) {
                    try {
                        server.accept().use { proxy ->
                            proxy.soTimeout = 4000
                            val input = DataInputStream(proxy.getInputStream())
                            val output = proxy.getOutputStream()
                            check(ByteArray(3).also(input::readFully).contentEquals(byteArrayOf(5, 1, 0)))
                            output.write(byteArrayOf(5, 0))
                            check(ByteArray(4).also(input::readFully).contentEquals(byteArrayOf(5, 1, 0, 1)))
                            check(ByteArray(4).also(input::readFully).contentEquals(byteArrayOf(127, 0, 0, 1)))
                            val endpointPort = input.readUnsignedShort()
                            output.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0, 0))
                            val request = input.readLine() + "\n"
                            check(request.startsWith("NE2Q:") && !request.startsWith("GET"))
                            java.net.Socket("127.0.0.1", endpointPort).use { endpoint ->
                                endpoint.soTimeout = 4000
                                val payload = if (mode == "wrong-request")
                                    request.replaceRange(5, 6, if (request[5] == '0') "1" else "0") else request
                                endpoint.getOutputStream().write(payload.toByteArray(Charsets.US_ASCII))
                                val response = endpoint.getInputStream().readBytes()
                                if (mode == "wrong-request") check(response.isEmpty())
                                else {
                                    check(response.isNotEmpty())
                                    when (mode) {
                                        "wrong-reply" -> output.write(response.copyOf().apply { this[5] = if (this[5] == 48.toByte()) 49.toByte() else 48.toByte() })
                                        "truncated-reply" -> output.write(response.copyOf(response.size - 1))
                                        else -> output.write(response)
                                    }
                                }
                            }
                        }
                        served.complete(Unit)
                    } catch (issue: Throwable) { served.completeExceptionally(issue) }
                }
                val result = localNonceSocksProbeWithClock(server.localPort) { System.nanoTime() / 1_000_000L }
                served.get(5, TimeUnit.SECONDS)
                return result
            }
        }
        val good = sample("valid")
        assertTrue(good.verified)
        assertTrue(good.probe.success)
        assertNull(good.probe.statusCode)
        assertEquals(ResearchPathStage.CONTEXT, good.probe.pathStage)
        assertEquals("LOCAL_NONCE_EXCHANGE_VERIFIED", good.probe.transportDetail)
        val badRequest = sample("wrong-request")
        assertFalse(badRequest.verified)
        assertEquals(LocalControlEndpointState.REQUEST_MISMATCH, badRequest.endpointState)
        assertEquals(LocalControlRequestShape.NONCE_CHALLENGE_MISMATCH, badRequest.requestShape)
        for (mode in listOf("wrong-reply", "truncated-reply")) {
            val bad = sample(mode)
            assertFalse(bad.verified)
            assertFalse(bad.probe.success)
            assertEquals(LocalControlEndpointState.RESPONSE_SENT, bad.endpointState)
            assertNull(bad.probe.statusCode)
        }
    }
}
