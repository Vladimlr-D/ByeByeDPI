package io.github.romanvht.byedpi.data

data class AppSettings(
    val app: String,
    val version: String,
    val history: List<Command>?,
    val apps: List<String>?,
    val domainLists: List<DomainList>?,
    val settings: Map<String, Any?>?,
    // Missing in legacy backups; explicit empty list means no folders.
    val folders: List<StrategyFolder>? = null,
)
