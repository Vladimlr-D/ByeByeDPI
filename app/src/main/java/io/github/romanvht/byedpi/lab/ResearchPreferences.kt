package io.github.romanvht.byedpi.lab

import android.content.Context
import com.google.gson.Gson
import io.github.romanvht.byedpi.utility.getPreferences

internal data class ResearchConnection(val handle: Long, val transport: String, val carrierCode: String?) {
    val label: String get() = listOfNotNull(transport, carrierCode).joinToString(" · ")

    fun matches(plan: ResearchPlan): Boolean =
        handle == plan.networkHandle && (plan.context?.carrierCode?.let { it == carrierCode } ?: true)
}

internal data class ResearchNetworkProfile(
    val id: String,
    val name: String,
    val transport: String,
    val carrierCode: String?,
    val defaultTest: ResearchProfile?,
) {
    fun matches(connection: ResearchConnection): Boolean =
        transport == connection.transport && (carrierCode == null || carrierCode == connection.carrierCode)

    companion object {
        // Only a unique carrier identity is reported as automatically selected.
        fun automatic(profiles: List<ResearchNetworkProfile>, connection: ResearchConnection) =
            profiles.singleOrNull { it.carrierCode != null && it.matches(connection) }
    }
}

internal class ResearchPreferences(context: Context) {
    private val preferences = context.getPreferences()
    private val gson = Gson()

    fun networks(): List<ResearchNetworkProfile> = runCatching {
        gson.fromJson(preferences.getString("research_operator_profiles", "[]"),
            Array<ResearchNetworkProfile>::class.java).toList()
    }.getOrDefault(emptyList())

    fun saveNetwork(profile: ResearchNetworkProfile) {
        preferences.edit().putString("research_operator_profiles",
            gson.toJson(networks().filterNot { it.id == profile.id } + profile)).apply()
    }

    fun deleteNetwork(id: String) {
        preferences.edit().putString("research_operator_profiles",
            gson.toJson(networks().filterNot { it.id == id })).apply()
    }

    fun listsFor(packageId: String): Set<String> =
        preferences.getStringSet("research_domains_$packageId", null)?.toSet() ?: when (packageId) {
            "com.google.android.youtube", "app.morphe.android.youtube" -> setOf("youtube_universal")
            "org.telegram.messenger" -> setOf("telegram_universal")
            "org.zwanoo.android.speedtest" -> setOf("speedtest_universal")
            "com.discord" -> setOf("discord_universal")
            "com.instagram.android" -> setOf("instagram_universal")
            "com.cloudflare.onedotonedotonedotone" -> setOf("cloudflare_universal")
            else -> emptySet()
        }

    fun bindLists(packageId: String, listIds: Set<String>) {
        preferences.edit().putStringSet("research_domains_$packageId", listIds.toSet()).apply()
    }

    fun retentionDays(improve: Boolean) = preferences.getInt("research_retention_$improve", 0)

    fun setRetentionDays(improve: Boolean, days: Int) {
        require(days in 0..365)
        preferences.edit().putInt("research_retention_$improve", days).apply()
    }
}
