package io.github.romanvht.byedpi.lab

import android.content.Context
import android.text.InputType
import android.view.Gravity
import androidx.appcompat.widget.AppCompatEditText
import io.github.romanvht.byedpi.data.DomainList
import java.net.URI
import java.util.Locale

internal enum class ResourceKind { HOST, HTTP }

internal data class ParsedResourceList(val entries: List<String>, val invalidLines: List<Int>)

internal object ResourceList {
    fun parse(text: String, kind: ResourceKind, legacyCommaSeparated: Boolean = false): ParsedResourceList {
        val lines = if (legacyCommaSeparated) text.split(',', '\r', '\n') else text.lineSequence().toList()
        val entries = linkedSetOf<String>()
        val invalidLines = mutableListOf<Int>()
        lines.forEachIndexed { index, raw ->
            val value = raw.trim()
            if (value.isEmpty()) return@forEachIndexed
            val normalized = when (kind) {
                ResourceKind.HOST -> dnsBenchmarkDomain(value)?.lowercase(Locale.ROOT)
                ResourceKind.HTTP -> httpResource(value)
            }
            if (normalized == null) invalidLines.add(index + 1) else entries.add(normalized)
        }
        return ParsedResourceList(entries.toList(), invalidLines)
    }

    private fun httpResource(input: String): String? {
        val hasScheme = "://" in input.substringBefore('?')
        val supportedScheme = input.startsWith("http://", true) || input.startsWith("https://", true)
        if (hasScheme && !supportedScheme) return null
        val uri = runCatching { URI(if (supportedScheme) input else "https://$input") }.getOrNull()
            ?: return null
        val authority = uri.rawAuthority ?: return null
        if ('@' in authority || uri.rawFragment != null) return null
        val host = dnsBenchmarkDomain(authority.substringBefore(':'))?.lowercase(Locale.ROOT) ?: return null
        val port = authority.substringAfter(':', "")
        if (':' in authority && port.toIntOrNull() !in 1..65535) return null
        val resource = buildString {
            if (supportedScheme) append(uri.scheme.lowercase(Locale.ROOT)).append("://")
            append(host)
            if (port.isNotEmpty()) append(':').append(port)
            append(uri.rawPath.orEmpty())
            uri.rawQuery?.let { append('?').append(it) }
        }
        return URI(resource).toASCIIString()
    }
}

/** Mirrors the request target and default port used by the strategy probe. */
internal fun List<ResearchResource>.uniqueGetTargets(): List<ResearchResource> {
    data class Target(val scheme: String, val host: String, val port: Int, val path: String, val query: String?)
    val targets = linkedMapOf<Target, ResearchResource>()
    val typedCategories = setOf("core", "images", "video", "morphe-extra", "morphe-support")
    for (resource in this) {
        val uri = URI(resource.url)
        val port = if (uri.port >= 0) uri.port else if (uri.scheme == "https") 443 else 80
        val key = Target(uri.scheme, uri.host, port, uri.rawPath.ifEmpty { "/" }, uri.rawQuery)
        val previous = targets[key]
        if (previous == null || previous.category !in typedCategories && resource.category in typedCategories) {
            targets[key] = resource
        }
    }
    return targets.values.toList()
}

internal const val YOUTUBE_CATALOG_VERSION = 2
private val youtubeImages = setOf("i.ytimg.com", "i9.ytimg.com", "yt3.ggpht.com", "yt3.googleusercontent.com", "yt4.ggpht.com")
private val morpheExtras = setOf("oauth2.googleapis.com", "returnyoutubedislikeapi.com", "sponsor.ajay.app", "dearrow-thumb.ajay.app")
private val morpheSupport = setOf("raw.githubusercontent.com", "api.aisloplist.com")

internal fun String.isOptionalResearchCategory(): Boolean = this == "morphe-extra" || this == "morphe-support"

internal fun DomainList.researchResources(): List<ResearchResource> {
    val unsupported = unsupportedHttpControls(this)
    val factoryYoutube = id == "youtube_universal" && isBuiltIn && !isModified
    return domains.filterNot(unsupported::contains).mapNotNull { value ->
        val entry = ResourceList.parse(value, ResourceKind.HTTP).entries.singleOrNull() ?: return@mapNotNull null
        val url = if (entry.startsWith("http://") || entry.startsWith("https://")) entry else "https://$entry"
        val host = URI(url).host
        val category = when {
            !factoryYoutube -> id
            host in youtubeImages -> "images"
            host in morpheExtras -> "morphe-extra"
            host in morpheSupport -> "morphe-support"
            host.endsWith(".googlevideo.com") -> "video"
            else -> "core"
        }
        ResearchResource(url, category)
    }
}

/** A renamed/copied/edited list with the exact same complete GET targets as
 * the shipped YouTube catalog has the same roles. Do not infer optionality
 * from a hostname, a list name, or a partial/custom catalog. Preserve order,
 * actual URLs, and all existing frozen ResearchPlans. */
internal fun DomainList.researchResourcesWithFactoryYoutube(factory: List<ResearchResource>): List<ResearchResource> {
    val actual = researchResources()
    if (actual.size != domains.size || factory.isEmpty() || actual.size != factory.size) return actual
    fun key(resource: ResearchResource): URI {
        val uri = URI(resource.url)
        val port = if (uri.port >= 0) uri.port else if (uri.scheme == "https") 443 else 80
        // Preserve the raw path/query rather than decoding or broadening a URL.
        return URI("${uri.scheme}://${uri.host}:$port${uri.rawPath.ifEmpty { "/" }}${uri.rawQuery?.let { "?$it" }.orEmpty()}")
    }
    val expected = factory.associateBy(::key)
    if (expected.size != factory.size || actual.map(::key).toSet() != expected.keys) return actual
    return actual.map { resource -> resource.copy(category = expected.getValue(key(resource)).category) }
}

/** These factory endpoints need DNS or QUIC measurements of their own. */
internal fun unsupportedHttpControls(list: io.github.romanvht.byedpi.data.DomainList): Set<String> =
    if (list.id == "cloudflare_universal" && list.isBuiltIn && !list.isModified) {
        setOf("cloudflare-dns.com", "one.one.one.one", "h3.speed.cloudflare.com", "cloudflare-quic.com")
            .intersect(list.domains.toSet())
    } else emptySet()

internal fun resourceListEditor(context: Context, initial: String): AppCompatEditText =
    AppCompatEditText(context).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        gravity = Gravity.TOP or Gravity.START
        minLines = 4
        maxLines = 9
        setHorizontallyScrolling(false)
        setText(initial)
    }
