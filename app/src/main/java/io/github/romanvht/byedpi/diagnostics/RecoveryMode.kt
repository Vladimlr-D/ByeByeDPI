package io.github.romanvht.byedpi.diagnostics

import android.content.Context
import io.github.romanvht.byedpi.utility.getPreferences

internal object RecoveryMode {
    private const val KEY = "r9_safe_startup"

    fun enabled(context: Context): Boolean = context.getPreferences().getBoolean(KEY, false)

    fun set(context: Context, enabled: Boolean): Boolean =
        context.getPreferences().edit().putBoolean(KEY, enabled).commit()

    /** A recommendation requires matching evidence from different app processes in this build. */
    fun hasRecentLoop(capsules: List<CrashCapsule>, build: Int, now: Long): Boolean = capsules.asSequence()
        .filter { it.build.versionCode == build && it.role == "APP" && it.mainThread && now - it.timestampMs in 0..15 * 60_000L }
        .mapNotNull { capsule ->
            val error = capsule.errors.firstOrNull() ?: return@mapNotNull null
            val mark = capsule.breadcrumbs.lastOrNull()?.takeUnless { it.stage == EntryMilestone.EXIT } ?: return@mapNotNull null
            val site = error.frames.firstOrNull { it.symbol.startsWith("io.github.romanvht.byedpi.") } ?: return@mapNotNull null
            listOf(error.type, error.messageCode, mark.route.name, site.symbol) to capsule.processSegment
        }.groupBy({ it.first }, { it.second }).values.any { it.distinct().size >= 2 }
}
