package io.github.romanvht.byedpi.data

data class Command(
    var text: String,
    var pinned: Boolean = false,
    var name: String? = null,
    var folderId: String? = null,
    val id: String? = null,
    val description: String? = null,
    val tags: List<String>? = null,
    val createdAtMillis: Long? = null,
    val modifiedAtMillis: Long? = null,
    val lastSelectedAtMillis: Long? = null,
    val selectionCount: Int = 0,
    val saved: Boolean = false,
    val revisions: List<CommandRevision>? = null,
) {
    val isPermanent: Boolean get() = saved || folderId != null
}

data class CommandRevision(val text: String, val savedAtMillis: Long)

data class StrategyFolder(
    val id: String,
    val name: String,
    val description: String? = null,
    val pinned: Boolean = false,
    val modifiedAtMillis: Long? = null,
    val targetPackage: String? = null,
    // Missing in legacy backups; a linked folder defaults to routing enabled.
    val routeResearchSaves: Boolean? = null,
)
