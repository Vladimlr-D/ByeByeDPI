package io.github.romanvht.byedpi.lab

import android.content.Context
import com.google.gson.JsonParser
import java.io.InputStream
import java.net.URI
import java.security.KeyFactory
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.UUID

/** A control contract explicitly authorized by the operator of an independent HTTPS stand. */
internal class ResearchExternalControl private constructor(
    val endpoint: URI,
    val response: ResearchControlResponse,
    private val verifier: RSAPublicKey,
    private val routes: Set<String>,
) {
    private val keySha256 = knowledgeDigest(verifier.encoded.toHex())
    val fingerprint = knowledgeDigest(
        listOf("NetEvolve-control-v1", endpoint.toASCIIString(), keySha256, response.bytes.toString(), response.sha256)
            .joinToString("\n")
    )
    private val observerId = UUID.nameUUIDFromBytes(keySha256.toByteArray(Charsets.US_ASCII)).toString()

    suspend fun witness(
        boundary: String,
        task: ResearchWorkerTask,
        origin: ResearchMeasurementOrigin,
        network: Long,
        appliedHash: String,
        deadlineMs: Int,
        client: ResearchProbeClient,
        now: () -> Long,
    ): Pair<ResearchControlWitness?, ResearchProbe> {
        val id = UUID.randomUUID().toString()
        val challenge = knowledgeDigest(listOf(id, boundary, fingerprint, task.runId, task.taskId, task.attemptId,
            task.workerInstanceId, origin.contextId, origin.commit, origin.buildCode.toString(), network.toString(), appliedHash)
            .joinToString("\n"))
        val url = "$endpoint?challenge=$challenge&contract=$fingerprint"
        var signedRoute: String? = null
        val probe = client.measureExternalControl(url, response, deadlineMs) { header ->
            signedRoute = verifiedRoute(challenge, header)
            signedRoute != null
        }
        val route = signedRoute
        val witness = if (probe.success && route != null) {
            ResearchControlWitness(id, observerId, now(), route, 200, response.bytes, response.sha256)
        } else null
        return witness to probe
    }

    internal fun verifiedRoute(challenge: String, header: String): String? {
        val route = header.substringBefore('.')
        val signature = header.substringAfter('.', "")
        if (route !in routes || signature.length != (verifier.modulus.bitLength() + 7) / 8 * 2 ||
            !signature.matches(hex)) return null
        val signedMessage = "NetEvolve-witness-v1\n$fingerprint\n$challenge\n$route\n"
        val valid = runCatching {
            Signature.getInstance("SHA256withRSA").run {
                initVerify(verifier)
                update(signedMessage.toByteArray(Charsets.US_ASCII))
                verify(signature.fromHex())
            }
        }.getOrDefault(false)
        return route.takeIf { valid }
    }

    companion object {
        const val MAX_DOCUMENT_BYTES = 8192
        private val hex = Regex("[0-9a-f]+")
        private val sha = Regex("[0-9a-f]{64}")

        fun parse(source: String): ResearchExternalControl {
            require(source.toByteArray(Charsets.UTF_8).size <= MAX_DOCUMENT_BYTES)
            val root = JsonParser.parseString(source).asJsonObject
            require(root.keySet() == setOf("version", "endpoint", "bytes", "sha256", "rsaSpkiHex", "routes"))
            require(root["version"].asJsonPrimitive.isNumber && root["version"].asString == "1")
            val bodySize = root["bytes"].asJsonPrimitive
            require(bodySize.isNumber && bodySize.asString.toIntOrNull()?.let { it in 1..4096 } == true)
            val endpoint = URI(root["endpoint"].asString)
            require(endpoint.scheme == "https" && endpoint.host != null && endpoint.rawUserInfo == null &&
                endpoint.rawQuery == null && endpoint.rawFragment == null &&
                (endpoint.port == -1 || endpoint.port in 1..65535) && endpoint.rawPath.isNotEmpty())
            val keyHex = root["rsaSpkiHex"].asString
            require(keyHex.length in 500..2200 && keyHex.length % 2 == 0 && keyHex.matches(hex))
            val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyHex.fromHex())) as RSAPublicKey
            require(key.modulus.bitLength() in 2048..4096)
            val routes = root["routes"].asJsonArray.map { it.asString }
            require(routes.size in 1..8 && routes.all { it.matches(sha) } && routes.distinct().size == routes.size)
            val response = ResearchControlResponse(root["bytes"].asInt, root["sha256"].asString)
            // Leave room for TLS-independent HTTP header/framing accounting in the existing probe budget.
            return ResearchExternalControl(endpoint, response, key, routes.toSet())
        }

        fun readDocument(stream: InputStream): String {
            val data = ByteArray(MAX_DOCUMENT_BYTES + 1)
            var size = 0
            while (size < data.size) {
                val count = stream.read(data, size, data.size - size)
                if (count < 0) break
                check(count > 0) { "Control document stream returned no data" }
                size += count
            }
            require(size <= MAX_DOCUMENT_BYTES)
            return data.decodeToString(0, size, throwOnInvalidSequence = true)
        }

        private fun String.fromHex(): ByteArray =
            ByteArray(length / 2) { index -> substring(index * 2, index * 2 + 2).toInt(16).toByte() }

        private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
    }
}

internal class ResearchExternalControlSettings(context: Context) {
    private val prefs = context.getSharedPreferences("research_external_control", Context.MODE_PRIVATE)

    fun load(): ResearchExternalControl? = prefs.getString("authorized_contract", null)?.let(ResearchExternalControl::parse)

    fun mode(): ResearchControlMode = when (prefs.getString("control_mode", null)) {
        ResearchControlMode.STANDARD.name -> ResearchControlMode.STANDARD
        ResearchControlMode.STRICT.name -> ResearchControlMode.STRICT
        else -> if (prefs.contains("authorized_contract")) ResearchControlMode.STRICT else ResearchControlMode.STANDARD
    }

    fun selectMode(mode: ResearchControlMode): Boolean {
        if (mode == ResearchControlMode.STRICT && load() == null) return false
        return prefs.edit().putString("control_mode", mode.name).commit()
    }

    fun authorize(document: String?): Boolean {
        document?.let(ResearchExternalControl::parse)
        val mode = if (document == null) ResearchControlMode.STANDARD else ResearchControlMode.STRICT
        return prefs.edit().putString("authorized_contract", document).putString("control_mode", mode.name).commit()
    }
}
