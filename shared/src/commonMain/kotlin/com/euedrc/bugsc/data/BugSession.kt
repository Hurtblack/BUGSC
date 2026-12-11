package com.euedrc.bugsc.data

/** User data is separate from rebuildable catalogs and secure account credentials. */
interface BugStore {
    /** Catalog prefix followed by the exact userBugs() list, in stored order. */
    fun bugs(): List<Bug>
    fun userBugs(): List<Bug>
    fun saveUserBugs(bugs: List<Bug>)
    fun favorites(): Set<String>
    /** Must report failures; callers only publish the new state after this succeeds. */
    fun saveFavorites(ids: Set<String>)
}

class BugSession(private val store: BugStore) {
    var bugs: List<Bug> = emptyList()
        private set
    var favorites: Set<String> = emptySet()
        private set
    init { reload() }
    fun reload() {
        val loadedBugs = store.bugs()
        val loadedFavorites = store.favorites()
        bugs = loadedBugs
        favorites = loadedFavorites
    }
    private fun uniqueId(prefix: String, now: Long, current: List<Bug>): String {
        val base = "${prefix}_$now"
        var id = base
        var suffix = 1
        while (current.any { it.id == id }) id = "${base}_${suffix++}"
        return id
    }
    fun createLocalBug(input: Bug, now: Long): Bug {
        BugSubmission.validate(input, false)
        val current = store.userBugs()
        val all = store.bugs()
        val bug = input.copy(id = uniqueId("bug_local", now, all), source = "user", author = Author(), createdAt = now, updatedAt = now)
        val next = listOf(bug) + current
        val catalog = all.dropLast(current.size)
        store.saveUserBugs(next)
        bugs = catalog + next
        return bug
    }
    fun previewImport(code: String): BugImportPreview {
        val incoming = BugShareCodec.decode(code)
        return BugImportPreview(incoming, store.userBugs().firstOrNull { it.id == incoming.id })
    }
    fun importBug(preview: BugImportPreview, now: Long, overwriteConfirmed: Boolean = false): BugImportResult {
        BugSubmission.validate(preview.incoming)
        val current = store.userBugs()
        val existing = current.firstOrNull { it.id == preview.incoming.id }
        require(existing == preview.existing) { "本地条目已变化，请重新预览" }
        require(existing == null || overwriteConfirmed) { "覆盖本地条目前须确认" }
        val all = store.bugs()
        val catalog = all.dropLast(current.size)
        val builtInConflict = catalog.any { it.id == preview.incoming.id }
        val id = if (builtInConflict) uniqueId("bug_import", now, all) else preview.incoming.id
        val normalized = preview.incoming.copy(id = id, source = "user", updatedAt = now)
        val index = current.indexOfFirst { it.id == id }
        val next = current.toMutableList()
        if (index >= 0) next[index] = normalized else next.add(0, normalized)
        store.saveUserBugs(next)
        bugs = catalog + next
        return BugImportResult(normalized, index < 0)
    }
    fun exportBugShareCode(id: String, now: Long): String = BugShareCodec.encode(
        bugs.firstOrNull { it.id == id } ?: throw IllegalArgumentException("条目不存在"), now)
    fun results(query: BugQuery): List<Bug> = BugQueryEngine.filter(bugs, query, favorites)
    fun toggleFavorite(id: String) {
        val next = if (id in favorites) favorites - id else favorites + id
        store.saveFavorites(next)
        favorites = next
    }
}

data class BugImportPreview(val incoming: Bug, val existing: Bug?)
data class BugImportResult(val bug: Bug, val created: Boolean) { val id: String get() = bug.id }
