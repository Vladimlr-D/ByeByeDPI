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
            readStandardBoundary(endpoint, name, 4, 4, { 200L }, { if (it) direct else worker }) { label, _, _ ->
                calls.add(label)
            }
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
        val directDeadline = valid.copy(success = false, statusCode = null, failure = ProbeFailure.TIMEOUT,
            pathStage = ResearchPathStage.CONTEXT, transportDetail = "PROBE_DEADLINE")
        val transient = runCatching { boundary(android, "BEFORE", directDeadline, valid.copy(socksReplyCode = 0)) }
            .exceptionOrNull() as ResearchBatchFault
        assertTrue(transient.issue.retryable)
        assertFalse(transient.issue.localBatchFailure)
        val certificate = runCatching { boundary(android, "BEFORE", valid, tls.copy(failure = ProbeFailure.CERTIFICATE, socksReplyCode = 0)) }
            .exceptionOrNull() as ResearchBatchFault
        assertFalse(certificate.issue.retryable)
    }

    @Test fun blockingDirectResolverCannotExtendCoroutineDeadline() = runBlocking {
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val finished = java.util.concurrent.CountDownLatch(1)
        val client = ResearchProbeClient(1) { System.nanoTime() / 1_000_000L }
        try {
            val started = System.nanoTime()
            val result = client.measureConnectivityControl("https://fixture.invalid/", 250,
                ResearchDirectConnection { _, _, _, remaining ->
                    entered.countDown()
                    try {
                        // Model DNS that does not honor interruption or socket close.
                        while (release.count > 0) {
                            try { release.await() } catch (_: InterruptedException) { }
                        }
                        remaining()
                    } finally { finished.countDown() }
                })
            assertEquals(0L, entered.count)
            assertFalse(result.success)
            assertEquals("PROBE_DEADLINE", result.transportDetail)
            assertEquals(ResearchPathStage.CONTEXT, result.pathStage)
            assertTrue("Deadline must not wait for resolver", System.nanoTime() - started < 2_000_000_000L)
            assertEquals(1L, finished.count)
        } finally {
            release.countDown()
            assertTrue(finished.await(3, TimeUnit.SECONDS))
        }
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
        val allTimedOut = bound.copy(probes = listOf(timeout, timeout.copy(url = working.url, plannedOrdinal = 2)))
        assertTrue(allTimedOut.batchTransportIssue(report, targets)!!.localBatchFailure)
        assertTrue(allTimedOut.batchTransportIssue(report, targets)!!.retryable)
        assertEquals(List(2) { EvidenceOutcome.INVALID }, allTimedOut.evidenceOutcomes(report))
        assertNull(report.assessment(allTimedOut).networkRating)
        assertFalse(allTimedOut.copy(routeReceipt = null).batchTransportIssue(report, targets)!!.localBatchFailure)
        assertFalse(allTimedOut.copy(probes = allTimedOut.probes.take(1)).batchTransportIssue(report, targets)!!.localBatchFailure)
        assertFalse(allTimedOut.copy(probes = listOf(timeout.copy(transportDetail = "UNEXPECTED_EOF"),
            timeout.copy(url = working.url, plannedOrdinal = 2))).batchTransportIssue(report, targets)!!.localBatchFailure)
        assertFalse(bound.copy(engine = "stale").batchTransportIssue(report, targets)!!.isolatedConnectTimeout)
    }

    @Test fun exactObjectAdapterBindsContractAndDoesNotAcceptWrongBodyOrStatus() = runBlocking {
        val contract = ExactHttpObjectContract("fixture-object", 1, "object-transfer",
            ResearchResource("http://127.0.0.1/maps?q=1", "fixture"), 4,
            "230d8358dc8e8890b4c58deeb62912ee2f20357ae92a5cc861b98e68fe31acb5", 1, 1000)
        val header = "HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\n"
        val good = exchange("fixture", header + "body", exact = contract)
        assertTrue(good.success)
        assertEquals(contract.fingerprint(), good.objectContractFingerprint)
        assertEquals(contract.sha256, good.verifiedBodySha256)
        assertEquals(4, good.verifiedBodyBytes)
        val wrongBody = exchange("fixture", header + "fake", exact = contract)
        assertFalse(wrongBody.success)
        assertEquals("CONTROL_BODY_HASH", wrongBody.transportDetail)
        assertEquals(contract.fingerprint(), wrongBody.objectContractFingerprint)
        assertNull(wrongBody.verifiedBodySha256)
        val missing = exchange("fixture", "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n", exact = contract)
        assertFalse(missing.success)
        assertEquals(404, missing.statusCode)
        assertNull(missing.verifiedBodySha256)
        assertFalse(contract.copy(resource = ResearchResource("http://example.org/maps", "fixture")).isValidAt(50))
        assertFalse(contract.isValidAt(1000))
    }

    private suspend fun exchange(kind: String, response: String, expected: ResearchControlResponse? = null,
                                 exact: ExactHttpObjectContract? = null): ResearchProbe {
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
            val host = if (expected == null && exact == null) "example.org" else "127.0.0.1"
            val result = if (exact != null) {
                client.measureExactObject(exact, 3000, wallMs = 50)
            } else if (expected == null) {
                client.measure(listOf(ResearchResource("http://$host/maps?q=1", kind)), ResearchProfile.quick).single()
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
}
