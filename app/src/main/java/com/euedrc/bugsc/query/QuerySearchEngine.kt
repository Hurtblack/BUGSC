package com.euedrc.bugsc.query

import com.euedrc.bugsc.agent.AgentEntityIndex

/** Android retains its existing index and public entry point while sharing ranking rules. */
class QuerySearchEngine(index: AgentEntityIndex) {
    private val delegate = LocalQuerySearchEngine(index.entries.map {
        QueryEntity(it.type, it.value, it.displayName, it.aliases)
    }, includeHangar = false)
    fun search(rawQuery: String, limit: Int = 12): List<QuerySearchResult> = delegate.search(rawQuery, limit)
}
