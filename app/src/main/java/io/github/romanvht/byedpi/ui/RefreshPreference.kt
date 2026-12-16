package io.github.romanvht.byedpi.ui

/** Version-independent UI preference. Zero is delegated to the OS. */
internal object RefreshPreference {
    const val KEY = "nps_refresh_hz"
    val options = listOf(0, 30, 60, 90, 120, 144)

    fun parse(value: String?): Int = value?.toIntOrNull()?.takeIf { it in options } ?: 0

    /** Legacy Android requires a supported refresh rate. Do not select a
     * rate above the requested ceiling; delegate if none is available. */
    fun request(selection: Int, supported: List<Float>, arbitraryAllowed: Boolean): Float? {
        if (selection !in options || selection == 0) return null
        if (arbitraryAllowed) return selection.toFloat()
        return supported.filter { it.isFinite() && it > 0f && it <= selection + 0.1f }.maxOrNull()
    }
}
