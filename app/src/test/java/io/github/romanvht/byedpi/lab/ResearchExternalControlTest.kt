package io.github.romanvht.byedpi.lab

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import kotlin.concurrent.thread

class ResearchExternalControlTest {
    private val password = "netevolve-fixture".toCharArray()
    private val keyStore = KeyStore.getInstance("PKCS12").apply {
        checkNotNull(ResearchExternalControlTest::class.java.getResourceAsStream("/research-control-fixture.p12")).use { load(it, password) }
    }
    private val goodRoute = knowledgeDigest("fixture route A")
    private val otherRoute = knowledgeDigest("fixture route B")
    private val bodyHash = knowledgeDigest("body")
    private val task = ResearchWorkerTask(id(), id(), id(), id())
    private val origin = ResearchMeasurementOrigin(1838, "a".repeat(40), id())

    @Test fun signedWitnessesBracketASeriesOnOneRoute() = runBlocking {
        val contract = contract()
        var batchStarted = 0L
        var batchFinished = 0L
        val ids = mutableListOf<String>()
        val witnesses = exchange(contract, 2, reply = { query ->
            ids.add(query.getValue("challenge"))
            reply(header(contract, ids.last(), goodRoute))
        }) { client ->
            val before = witness(contract, client, "BEFORE").first!!
            batchStarted = now()
            batchFinished = now()
            before to witness(contract, client, "AFTER").first!!
        }
        val trail = ResearchControlTrail(contract.fingerprint, 4, bodyHash, batchStarted, batchFinished,
            witnesses.first, witnesses.second)
        assertEquals(goodRoute, trail.verifiedRoute(task.workerInstanceId))
        assertEquals(2, ids.distinct().size)
        assertNull(trail.copy(after = trail.after.copy(routeFingerprint = otherRoute)).verifiedRoute(task.workerInstanceId))
        assertNull(trail.copy(after = trail.after.copy(elapsedMs = batchFinished + 5001)).verifiedRoute(task.workerInstanceId))
        assertNull(trail.verifiedRoute(witnesses.first.observerId))
        val resource = ResearchResource("https://target.fixture.test/", "core")
        val plan = ResearchPlan(false, "", 42L, listOf(resource), emptyList(), ResearchProfile.quick, 90, 60, 200,
            "fixture", 22L, emptyList(), emptyMap(), "fixture.test")
        val report = ResearchReport(task.runId, 0, plan)
        val probe = ResearchProbe(resource.url, "core", 3000L, false, failure = ProbeFailure.TIMEOUT,
            socksReplyCode = 0, plannedOrdinal = 1, repeatOrdinal = 1, deadlineMs = 3000)
        val row = ResearchMeasurement("configuration", null, 1, ResearchPhase.SCREENING,
            ResearchProfile.quick, listOf(probe), "native argv", 321, listOf(resource),
            ADAPTIVE_SCORING_VERSION, task, origin)
        val accepted = row.copy(routeReceipt = ResearchRouteReceipt(task, origin, 22L, id(), row.appliedStrategyHash(), trail))
        assertEquals(listOf(EvidenceOutcome.VALID_FAILURE), accepted.evidenceOutcomes(report))
        assertEquals(listOf(EvidenceOutcome.INVALID), accepted.copy(engine = "changed").evidenceOutcomes(report))
        assertEquals(listOf(EvidenceOutcome.INVALID), row.evidenceOutcomes(report))
    }

    @Test fun trustedTlsAloneCannotIssueWitnessForReplayWrongRouteOrWrongBody() = runBlocking {
        val contract = contract()
        val failureCases = listOf(
            "CONTROL_WITNESS_MISSING" to { _: Map<String, String> -> reply(null) },
            "CONTROL_WITNESS_REJECTED" to { _ -> reply(header(contract, knowledgeDigest("old"), goodRoute)) },
            "CONTROL_WITNESS_REJECTED" to { query -> reply(header(contract, query.getValue("challenge"), "0".repeat(64))) },
            "CONTROL_BODY_HASH" to { query -> reply(header(contract, query.getValue("challenge"), goodRoute), "fake") },
        )
        for ((reason, failure) in failureCases) {
            val (witness, probe) = exchange(contract, 1, failure) { witness(contract, it, "BEFORE") }
            assertNull(witness)
            assertFalse(probe.success)
            assertEquals(reason, probe.transportDetail)
        }
    }

    @Test fun checksCertificateHostnameInsideSocksTunnel() = runBlocking {
        val wrongName = contract("wrong.fixture.test")
        val (witness, probe) = exchange(wrongName, 1, reply = { error("No request expected") },
            allowTlsRejection = true) { witness(wrongName, it, "BEFORE") }
        assertNull(witness)
        assertEquals(ProbeFailure.CERTIFICATE, probe.failure)
        assertEquals(ResearchPathStage.DESTINATION_TLS, probe.pathStage)
    }

    @Test fun publicControlRequiresAuthenticatedEmpty204OnBothPaths() = runBlocking {
        val contract = contract()
        val accepted = exchange(contract, 2, reply = { "HTTP/1.1 204 No Content\r\n\r\n" },
            checkContract = false, socketsThroughProxy = listOf(false, true)) { client ->
            val direct = ResearchDirectConnection { socket, _, _, remaining ->
                socket.connect(java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), directFixturePort), remaining())
            }
            val url = "${contract.endpoint}?probe=fixture"
            client.measureConnectivityControl(url, 3000, direct) to client.measureConnectivityControl(url, 3000)
        }
        assertNotNull(ResearchStandardObservation.from(accepted.first, now(), false))
        assertNotNull(ResearchStandardObservation.from(accepted.second, now(), true))
        assertNull(ResearchStandardObservation.from(accepted.first, now(), true))
        val badResponses = listOf(
            "HTTP/1.1 302 Found\r\nLocation: https://elsewhere.test/\r\n\r\n" to "HTTP_STATUS_OUTSIDE_CONTRACT",
            "HTTP/1.1 204 No Content\r\nContent-Length: 4\r\n\r\nbody" to "CONTROL_CONTENT_LENGTH",
            "HTTP/1.1 204 No Content\r\n\r\nbody" to "CONTROL_TRAILING_BYTES",
            "HTTP/1.1 204 No Content\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n" to "CONTROL_BODY_FRAMING",
        )
        for ((response, reason) in badResponses) {
            val probe = exchange(contract, 1, { response }, checkContract = false) { client ->
                client.measureConnectivityControl("${contract.endpoint}?probe=fixture", 3000)
            }
            assertEquals(reason, probe.transportDetail)
            assertNull(ResearchStandardObservation.from(probe, now(), true))
        }
    }

    @Test fun directAuditSampleKeepsBoundedBodyAndNeverCapturesRejectedHttp() = runBlocking {
        val contract = contract()
        val body = """{"id":"kxOuG8jMIgI","likes":20,"dislikes":1,"viewCount":100,"deleted":false}"""
        val pieces = listOf(body.substring(0, 15), body.substring(15))
        val chunked = pieces.joinToString("") { it.length.toString(16) + "\r\n" + it + "\r\n" } + "0\r\n\r\n"
        val headers = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
        val responses = listOf(
            headers + "Content-Length: " + body.length + "\r\n\r\n" + body,
            headers + "Transfer-Encoding: chunked\r\n\r\n" + chunked,
            headers + "Connection: close\r\n\r\n" + body,
            headers + "Content-Length: 3000\r\n\r\n" + "x".repeat(3000),
            headers + "Content-Type: text/html\r\nContent-Length: " + body.length + "\r\n\r\n" + body,
            "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n",
            "HTTP/1.1 206 Partial Content\r\nContent-Type: image/jpeg\r\nContent-Range: bytes 0-3/10\r\nContent-Length: 4\r\n\r\nabcd"
        )
        for ((index, response) in responses.withIndex()) {
            var captured: ResearchDirectHttpSample? = null
            val result = exchange(contract, 1, { response }, checkContract = false,
                socketsThroughProxy = listOf(false)) { client ->
                val direct = ResearchDirectConnection { socket, _, _, remaining ->
                    socket.connect(java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), directFixturePort), remaining())
                }
                client.measureDirectResource(ResearchResource("${contract.endpoint}?probe=fixture", "core"),
                    3000, direct) { captured = it }
            }
            if (index == 5) {
                assertFalse(result.success)
                assertNull(captured)
                continue
            }
            assertTrue(result.toString(), result.success)
            assertNull(result.socksReplyCode)
            val sample = checkNotNull(captured)
            assertEquals(result.statusCode, sample.status)
            when (index) {
                0, 1, 2 -> {
                    assertTrue(sample.complete)
                    assertArrayEquals(body.toByteArray(), sample.body)
                    assertEquals("application/json", sample.contentType)
                }
                3 -> {
                    assertFalse(sample.complete)
                    assertEquals(2048, sample.body.size)
                }
                4 -> {
                    assertTrue(sample.complete)
                    assertNull(sample.contentType)
                }
                6 -> {
                    assertFalse(sample.complete)
                    assertArrayEquals("abcd".toByteArray(), sample.body)
                }
            }
        }
    }

    private var directFixturePort = 0

    private fun contract(host: String = "control.fixture.test") = ResearchExternalControl.parse(
        """{"version":1,"endpoint":"https://$host/control","bytes":4,"sha256":"$bodyHash",
        "rsaSpkiHex":"${keyStore.getCertificate("fixture").publicKey.encoded.hex()}","routes":["$goodRoute","$otherRoute"]}"""
    )

    private suspend fun witness(contract: ResearchExternalControl, client: ResearchProbeClient, boundary: String) =
        contract.witness(boundary, task, origin, 22L, appliedStrategyHash("configuration", "native argv"), 3000, client, ::now)

    private fun header(contract: ResearchExternalControl, challenge: String, route: String): String {
        val payload = "NetEvolve-witness-v1\n${contract.fingerprint}\n$challenge\n$route\n"
        val signature = Signature.getInstance("SHA256withRSA").apply {
            initSign(keyStore.getKey("fixture", password) as PrivateKey)
            update(payload.toByteArray(Charsets.US_ASCII))
        }
        return "$route.${signature.sign().hex()}"
    }

    private fun reply(witness: String?, body: String = "body") =
        "HTTP/1.1 200 OK\r\nContent-Length: 4\r\n" +
            (witness?.let { "X-NetEvolve-Witness: $it\r\n" } ?: "") + "\r\n" + body

    private suspend fun <T> exchange(
        contract: ResearchExternalControl,
        count: Int,
        reply: (Map<String, String>) -> String,
        allowTlsRejection: Boolean = false,
        checkContract: Boolean = true,
        socketsThroughProxy: List<Boolean> = List(count) { true },
        block: suspend (ResearchProbeClient) -> T,
    ): T {
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keyStore, password) }
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(keyStore) }
        val serverTls = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }.socketFactory
        val clientTls = SSLContext.getInstance("TLS").apply { init(null, trust.trustManagers, null) }.socketFactory
        val handled = CompletableFuture<Unit>()
        return ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            directFixturePort = server.localPort
            thread(isDaemon = true) {
                try {
                    repeat(count) { index ->
                        server.accept().use { socket ->
                            socket.soTimeout = 4_000
                            if (socketsThroughProxy[index]) {
                                val input = DataInputStream(socket.getInputStream())
                                val out = socket.getOutputStream()
                                check(ByteArray(3).also(input::readFully).contentEquals(byteArrayOf(5, 1, 0)))
                                out.write(byteArrayOf(5, 0))
                                check(ByteArray(4).also(input::readFully).contentEquals(byteArrayOf(5, 1, 0, 3)))
                                val host = ByteArray(input.readUnsignedByte()).also(input::readFully)
                                check(String(host, Charsets.US_ASCII) == contract.endpoint.host)
                                check(input.readUnsignedShort() == 443)
                                out.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0, 0))
                            }
                            (serverTls.createSocket(socket, contract.endpoint.host, 443, true) as SSLSocket).use { tls ->
                                tls.useClientMode = false
                                try {
                                    tls.startHandshake()
                                } catch (issue: java.io.IOException) {
                                    if (!allowTlsRejection || (issue !is SSLHandshakeException && issue !is SocketException))
                                        throw issue
                                    handled.complete(Unit)
                                    return@thread
                                }
                                val request = tls.inputStream.bufferedReader(Charsets.US_ASCII)
                                val line = checkNotNull(request.readLine())
                                val query = line.split(' ')[1].substringAfter('?').split('&').associate {
                                    it.substringBefore('=') to it.substringAfter('=')
                                }
                                if (checkContract) check(query.getValue("contract") == contract.fingerprint)
                                while (request.readLine().orEmpty().isNotEmpty()) Unit
                                tls.outputStream.write(reply(query).toByteArray(Charsets.US_ASCII))
                            }
                        }
                    }
                    handled.complete(Unit)
                } catch (issue: Throwable) {
                    handled.completeExceptionally(issue)
                }
            }
            val result = block(ResearchProbeClient(server.localPort, tlsFactory = clientTls, now = ::now))
            handled.get(7, TimeUnit.SECONDS)
            result
        }
    }

    private fun now(): Long = System.nanoTime() / 1_000_000L
    private fun id(): String = UUID.randomUUID().toString()
    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
}
