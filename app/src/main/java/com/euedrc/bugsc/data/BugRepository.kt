package com.euedrc.bugsc.data

import android.content.Context
import org.json.JSONArray

class BugRepository(context: Context) {

    private val prefs = context.getSharedPreferences("bug_storage", Context.MODE_PRIVATE)

    fun getFavoriteIds(): MutableList<String> {
        val json = prefs.getString(KEY_FAVORITES, null) ?: return mutableListOf()
        val arr = JSONArray(json)
        return (0 until arr.length()).map { arr.getString(it) }.toMutableList()
    }

    fun saveFavoriteIds(ids: Set<String>) = write(KEY_FAVORITES, JSONArray(ids.toList()).toString())

    fun getUserBugs(): List<Bug> = prefs.getString(KEY_USER_BUGS, null)?.let(BugStorageCodec::decode) ?: emptyList()

    fun saveUserBugs(bugs: List<Bug>) = write(KEY_USER_BUGS, BugStorageCodec.encode(bugs))

    private fun write(key: String, value: String) {
        val previous = prefs.getString(key, null)
        if (!prefs.edit().putString(key, value).commit()) {
            val rollback = prefs.edit()
            if (previous == null) rollback.remove(key) else rollback.putString(key, previous)
            rollback.commit()
            error("本地数据保存失败")
        }
    }

    private fun session() = BugSession(object : BugStore {
        override fun bugs() = getAllBugs()
        override fun userBugs() = getUserBugs()
        override fun saveUserBugs(bugs: List<Bug>) = this@BugRepository.saveUserBugs(bugs)
        override fun favorites() = getFavoriteIds().toSet()
        override fun saveFavorites(ids: Set<String>) = saveFavoriteIds(ids)
    })

    fun getAllBugs(): List<Bug> = SAMPLE_BUGS + getUserBugs()

    fun getBugList(
        query: String = "",
        gpuVendor: String = "不限",
        cpuVendor: String = "不限",
        vramCapGB: Int = 0,
        ramCapGB: Int = 0,
        typeTags: List<String> = emptyList(),
        onlyFavorites: Boolean = false,
        sort: String = "updatedAt"
    ): List<Bug> = BugQueryEngine.filter(
        bugs = getAllBugs(),
        query = BugQuery(
            text = query,
            gpuVendor = gpuVendor,
            cpuVendor = cpuVendor,
            vramCapGB = vramCapGB,
            ramCapGB = ramCapGB,
            typeTags = typeTags.toSet(),
            onlyFavorites = onlyFavorites,
            sort = if (sort == "severity") BugSort.SEVERITY else BugSort.UPDATED_AT,
        ),
        favoriteIds = getFavoriteIds().toSet(),
    )

    fun getBugById(id: String): Bug? {
        val bug = getAllBugs().find { it.id == id } ?: return null
        return bug
    }

    fun isFavorite(id: String): Boolean = id in getFavoriteIds()

    fun createLocalBug(input: Bug): Bug = session().createLocalBug(input, System.currentTimeMillis())
    fun exportBugShareCode(id: String): String? = if (getBugById(id) == null) null else session().exportBugShareCode(id, System.currentTimeMillis())
    fun previewImport(code: String): BugImportPreview = session().previewImport(code)
    fun importBug(preview: BugImportPreview, overwriteConfirmed: Boolean = false): BugImportResult =
        session().importBug(preview, System.currentTimeMillis(), overwriteConfirmed)
    fun toggleFavorite(id: String): Boolean {
        val session = session()
        session.toggleFavorite(id)
        return id in session.favorites
    }

    companion object {
        private const val KEY_FAVORITES = "bug_favorites"
        private const val KEY_USER_BUGS = "bug_user_submissions"
    }
}
