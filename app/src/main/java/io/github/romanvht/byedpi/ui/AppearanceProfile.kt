package io.github.romanvht.byedpi.ui

/** Presentation only. Never used to build a ResearchPlan or modify network settings. */
internal enum class AppearancePreset { CLASSIC, MINIMAL, EXPERT, AMOLED }
internal enum class AppearanceTheme(val legacyValue: String) {
    SYSTEM("system"), LIGHT("light"), DARK("dark"), AMOLED("amoled");
    companion object {
        fun fromLegacy(value: String?): AppearanceTheme = entries.firstOrNull { it.legacyValue == value } ?: SYSTEM
    }
}
internal enum class AppearanceDensity { COMPACT, STANDARD, SPACIOUS }
internal enum class AppearanceMotion { REDUCED, STANDARD, SMOOTH }
internal enum class AppearanceNavigation { AUTO, BOTTOM, SIDE }

internal data class AppearanceProfile(
    val preset: AppearancePreset,
    val theme: AppearanceTheme,
    val density: AppearanceDensity,
    val motion: AppearanceMotion,
    val navigation: AppearanceNavigation,
    val textPercent: Int,
    val cornerDp: Int,
    val panelOpacityPercent: Int,
    val accent: String,
    val showOptionalDetails: Boolean,
    val workspaces: Map<WorkspaceSlot, WorkspacePresentation> = WorkspacePresentation.defaults(),
) {
    fun isValid(): Boolean = textPercent in 85..130 && cornerDp in 0..24 &&
        panelOpacityPercent in 90..100 && accent in ACCENTS && workspaces.keys == WorkspaceSlot.entries.toSet()

    fun workspace(widthDp: Int): WorkspacePresentation =
        workspaces.getValue(WorkspaceSlot.resolve(widthDp, preset == AppearancePreset.EXPERT))

    fun layoutFontScale(systemScale: Float): Float =
        systemScale * maxOf(1f, textPercent / 100f)

    /** Alter spacing only, never dimensions of interactive hit targets. */
    fun spacing(dp: Int): Int = when (density) {
        AppearanceDensity.COMPACT -> (dp * 3 / 4).coerceAtLeast(if (dp > 0) 1 else 0)
        AppearanceDensity.STANDARD -> dp
        AppearanceDensity.SPACIOUS -> (dp * 5 / 4).coerceAtLeast(dp)
    }

    /** Existing theme survives layout-only preset choices. */
    fun choosePreset(next: AppearancePreset): AppearanceProfile =
        builtIn(next).copy(theme = if (next == AppearancePreset.AMOLED) AppearanceTheme.AMOLED
            else theme.takeUnless { it == AppearanceTheme.AMOLED } ?: AppearanceTheme.SYSTEM,
            workspaces = workspaces)

    companion object {
        const val REVISION = 3
        val ACCENTS = setOf("classic", "blue", "violet", "amber", "rose", "green")

        /** These are deterministic starting points, not permanent locks. */
        fun builtIn(preset: AppearancePreset): AppearanceProfile {
            val classic = AppearanceProfile(AppearancePreset.CLASSIC, AppearanceTheme.SYSTEM,
                AppearanceDensity.STANDARD, AppearanceMotion.STANDARD, AppearanceNavigation.AUTO,
                100, 13, 100, "classic", true)
            return when (preset) {
                AppearancePreset.CLASSIC -> classic
                AppearancePreset.MINIMAL -> classic.copy(preset = preset,
                    density = AppearanceDensity.SPACIOUS, motion = AppearanceMotion.REDUCED,
                    cornerDp = 10, showOptionalDetails = false)
                AppearancePreset.EXPERT -> classic.copy(preset = preset,
                    density = AppearanceDensity.COMPACT, motion = AppearanceMotion.REDUCED,
                    cornerDp = 8, showOptionalDetails = true)
                AppearancePreset.AMOLED -> classic.copy(preset = preset,
                    theme = AppearanceTheme.AMOLED, motion = AppearanceMotion.REDUCED)
            }
        }
    }
}

/** Strict, bounded, data-only snapshot. An unsupported or damaged revision
 * resolves to no profile, not to an arbitrary partially applied theme. */
internal object AppearanceProfileCodec {
    private val legacyFields = setOf("revision", "preset", "theme", "density", "motion",
        "navigation", "textPercent", "cornerDp", "panelOpacityPercent", "accent", "showOptionalDetails")
    private val workspaceFields = WorkspaceSlot.entries.map { "workspace_" + it.name }.toSet()

    fun encode(value: AppearanceProfile): Map<String, String> {
        require(value.isValid())
        return mapOf("revision" to AppearanceProfile.REVISION.toString(),
            "preset" to value.preset.name, "theme" to value.theme.name, "density" to value.density.name,
            "motion" to value.motion.name, "navigation" to value.navigation.name,
            "textPercent" to value.textPercent.toString(), "cornerDp" to value.cornerDp.toString(),
            "panelOpacityPercent" to value.panelOpacityPercent.toString(), "accent" to value.accent,
            "showOptionalDetails" to value.showOptionalDetails.toString()) +
            value.workspaces.mapKeys { "workspace_" + it.key.name }.mapValues { it.value.encode() }
    }

    private inline fun <reified T : Enum<T>> enumValue(value: String?): T? =
        enumValues<T>().firstOrNull { it.name == value }

    fun decode(values: Map<String, *>): AppearanceProfile? {
        if (values.values.any { it !is String || it.length > 32 }) return null
        val revision = values["revision"]
        val legacy = revision == "1"
        val legacyWorkspaces = revision == "2"
        if (legacy && values.keys != legacyFields ||
            !legacy && ((!legacyWorkspaces && revision != AppearanceProfile.REVISION.toString()) ||
                values.keys != legacyFields + workspaceFields)) return null
        fun string(key: String) = values[key] as? String
        val workspaces = if (legacy) WorkspacePresentation.defaults() else
            WorkspaceSlot.entries.associateWith { slot ->
                WorkspacePresentation.decode(string("workspace_" + slot.name), legacyWorkspaces) ?: return null
            }
        val result = AppearanceProfile(
            enumValue<AppearancePreset>(string("preset")) ?: return null,
            enumValue<AppearanceTheme>(string("theme")) ?: return null,
            enumValue<AppearanceDensity>(string("density")) ?: return null,
            enumValue<AppearanceMotion>(string("motion")) ?: return null,
            enumValue<AppearanceNavigation>(string("navigation")) ?: return null,
            string("textPercent")?.toIntOrNull() ?: return null,
            string("cornerDp")?.toIntOrNull() ?: return null,
            string("panelOpacityPercent")?.toIntOrNull() ?: return null,
            string("accent") ?: return null,
            when (string("showOptionalDetails")) {
                "true" -> true
                "false" -> false
                else -> return null
            }, workspaces)
        return result.takeIf { it.isValid() }
    }
}
