package com.euedrc.bugsc.data

import kotlin.test.*

class BugSessionTest {
    private class Settings : ClientSettings {
        val values = mutableMapOf<String, String>()
        var fail = false
        override fun read(key: String) = values[key]
        override fun write(key: String, value: String) {
            check(!fail)
            values[key] = value
        }
    }
    @Test fun favoritesSurviveRecreationAndFilterUsesSameRules() {
        val settings = Settings()
        val first = BugSession(SettingsBugStore(settings))
        val id = first.bugs.first().id
        first.toggleFavorite(id)
        val restarted = BugSession(SettingsBugStore(settings))
        assertEquals(setOf(id), restarted.favorites)
        assertEquals(listOf(id), restarted.results(BugQuery(onlyFavorites = true)).map { it.id })
        val query = BugQuery(text = "NVIDIA", ramCapGB = 32, sort = BugSort.SEVERITY)
        assertEquals(BugQueryEngine.filter(SAMPLE_BUGS, query, setOf(id)), restarted.results(query))
        restarted.toggleFavorite(id)
        assertTrue(BugSession(SettingsBugStore(settings)).favorites.isEmpty())
    }
    @Test fun failureDoesNotPublishOrEraseFavorites() {
        val settings = Settings()
        val session = BugSession(SettingsBugStore(settings))
        val id = session.bugs.first().id
        session.toggleFavorite(id)
        settings.fail = true
        assertFails { session.toggleFavorite(id) }
        assertEquals(setOf(id), session.favorites)
        assertEquals(setOf(id), BugSession(SettingsBugStore(settings)).favorites)
    }
    @Test fun invalidSavedDataIsReportedAndNotOverwritten() {
        val settings = Settings()
        settings.values["bug_favorites"] = "broken"
        assertFails { BugSession(SettingsBugStore(settings)) }
        assertEquals("broken", settings.values["bug_favorites"])
    }
}
