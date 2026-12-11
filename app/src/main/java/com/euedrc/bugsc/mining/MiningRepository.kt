package com.euedrc.bugsc.mining

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * 采矿数据仓库 —— 一次性从 assets / filesDir 缓存加载 5 个 JSON, 内建多套索引,
 * 提供面向 UI 的查询 API。
 *
 * 数据来源: sm.scmdb.net (英文主体) + SCM 中文翻译 + 手工地名表,
 * 由 tools/export_mining 系列脚本生成。
 *
 * 读取优先级 (仿 BlueprintDataRepository):
 *     filesDir/mining/<name>.json  (热更新缓存, 若 _version 更高)
 *     assets/mining/<name>.json    (内置快照, 兜底)
 *
 * 热更新:
 *   1. 维护者重跑 tools/export_mining_*.py → 5 个 JSON 都带新 _version
 *   2. 上传到 [RemoteConfig.baseUrl] 指向的目录
 *   3. App 调 [refreshFromRemote] 时下载 _version 更高的文件到缓存
 *   4. 下次 [get] 创建实例时自动读取新缓存 (重启或 [invalidate] 后生效)
 *
 * 单例: [Companion.get] —— 首次加载会扫一遍 ~400KB JSON (主线程 < 100ms, 建议放 IO)。
 *
 * 主要查询:
 *   - [getElementByName] / [searchElements] —— 找矿
 *   - [findElementOccurrences] —— "这个矿能在哪挖到, 概率如何"
 *   - [getLocationYields] —— "这个地点能挖到啥"
 *   - [elementsByRarity] —— 按稀有度过滤
 */
class MiningRepository private constructor(private val context: Context) {

    /** 一份可热更新的数据集。 */
    enum class Dataset(val fileName: String) {
        MINING_DATA("mining_data.json"),
        MINING_EQUIPMENT("mining_equipment.json"),
        ELEMENT_TRANSLATIONS("element_translations.json"),
        LOCATION_TRANSLATIONS("location_translations.json"),
        MANIFEST("manifest.json"),
    }

    /** 全部矿物, 按 GUID 索引。 */
    val elements: Map<String, MiningElement>
    /** 全部组合, 按 GUID 索引。 */
    val compositions: Map<String, MiningComposition>
    val locations: List<MiningLocation>

    val lasers: List<MiningLaser>
    val modules: List<MiningModule>
    val gadgets: List<MiningGadget>

    private val catalog: MiningCatalog

    val gameVersion: String?
    val build: String?

    init {
        catalog = MiningCatalog.parse(
            bestJson(Dataset.MINING_DATA).toString(),
            bestJson(Dataset.ELEMENT_TRANSLATIONS).toString(),
            bestJson(Dataset.LOCATION_TRANSLATIONS).toString(),
            bestJson(Dataset.MANIFEST).toString(),
        )
        gameVersion = catalog.gameVersion
        build = catalog.build
        elements = catalog.elements
        compositions = catalog.compositions
        locations = catalog.locations

        val eq = bestJson(Dataset.MINING_EQUIPMENT)
        lasers = parseLasers(eq.optJSONArray("lasers") ?: JSONArray())
        modules = parseModules(eq.optJSONArray("modules") ?: JSONArray())
        gadgets = parseGadgets(eq.optJSONArray("gadgets") ?: JSONArray())

        Log.i(TAG, "loaded: ${elements.size} elements, ${compositions.size} compositions, " +
                "${locations.size} locations, ${lasers.size} lasers (SC $gameVersion-$build)")
    }

    // ──────────── 查询 API ────────────

    val minerals: List<MiningElement> get() = catalog.minerals
    fun searchMinerals(query: String, rarity: String) = catalog.search(query, rarity)
    fun mergedOccurrences(guid: String) = catalog.occurrences(guid)
    fun getElement(guid: String) = catalog.getElement(guid)
    fun getElementByName(name: String) = catalog.getElementByName(name)
    fun searchElements(keyword: String) = catalog.searchElements(keyword)
    fun elementsByRarity(rarity: String?) = catalog.elementsByRarity(rarity)
    fun findElementOccurrences(elementGuid: String) = catalog.findElementOccurrences(elementGuid)
    fun findElementOccurrencesByName(name: String) = catalog.findElementOccurrencesByName(name)
    fun getLocationYields(locationName: String) = catalog.getLocationYields(locationName)
    fun locationsInSystem(system: String) = catalog.locationsInSystem(system)
    fun allSystems() = catalog.allSystems()

    private fun parseLasers(arr: JSONArray): List<MiningLaser> = List(arr.length()) { i ->
        val o = arr.getJSONObject(i)
        MiningLaser(
            name = o.optString("name"),
            size = o.optIntOrNull("size"),
            grade = o.optIntOrNull("grade"),
            manufacturer = o.optString("manufacturer").takeIf { it.isNotBlank() },
            raw = o,
        )
    }

    private fun parseModules(arr: JSONArray): List<MiningModule> = List(arr.length()) { i ->
        val o = arr.getJSONObject(i); MiningModule(o.optString("name"), o)
    }

    private fun parseGadgets(arr: JSONArray): List<MiningGadget> = List(arr.length()) { i ->
        val o = arr.getJSONObject(i); MiningGadget(o.optString("name"), o)
    }

    // ──────────── 文件读取: filesDir 缓存 vs assets 内置, 取 _version 较高者 ────────────

    private fun bestJson(ds: Dataset): JSONObject {
        val cached = readCache(ds)
        val asset = readAsset(ds)
        return when {
            cached == null -> asset ?: JSONObject()
            asset == null -> cached
            versionOf(cached) >= versionOf(asset) -> cached
            else -> asset
        }
    }

    private fun versionOf(json: JSONObject): Long = json.optLong("_version", 0L)

    private fun cacheFile(ds: Dataset): File =
        File(context.filesDir, "mining/${ds.fileName}").apply { parentFile?.mkdirs() }

    private fun readCache(ds: Dataset): JSONObject? = runCatching {
        val f = cacheFile(ds)
        if (!f.exists()) null else JSONObject(f.readText())
    }.getOrNull()

    private fun readAsset(ds: Dataset): JSONObject? = runCatching {
        context.assets.open("mining/${ds.fileName}")
            .bufferedReader().use { it.readText() }
            .let { JSONObject(it) }
    }.getOrNull()

    /** 当前生效数据集的版本号 (用于 UI 角标 / 调试)。 */
    fun currentVersion(ds: Dataset): Long = versionOf(bestJson(ds))

    // ──────────── 远程热更新 ────────────

    /**
     * 阻塞式从远程逐个数据集检查更新: 远程 _version 更高才下载并原子写入缓存。
     * 必须在 [Dispatchers.IO] 中调用。
     *
     * @return 实际更新的数据集列表; 未配置远程 / 全部已是最新返回空, 不抛异常。
     *         调用方拿到非空结果后, 建议提示用户重启 App 或调 [invalidate] 后重建仓库。
     */
    fun refreshFromRemote(): List<Dataset> {
        if (RemoteConfig.baseUrl.isBlank()) {
            Log.d(TAG, "远程地址未配置, 跳过热更新")
            return emptyList()
        }
        val updated = mutableListOf<Dataset>()
        for (ds in Dataset.entries) {
            runCatching { refreshOne(ds) }
                .onSuccess { if (it) updated += ds }
                .onFailure { Log.d(TAG, "更新 ${ds.fileName} 失败: ${it.message}") }
        }
        return updated
    }

    private fun refreshOne(ds: Dataset): Boolean {
        val localVersion = versionOf(bestJson(ds))
        val url = RemoteConfig.baseUrl.trimEnd('/') + "/" + ds.fileName
        val text = httpGet(url)
        val remote = JSONObject(text)
        val remoteVersion = versionOf(remote)
        if (remoteVersion <= localVersion) {
            Log.d(TAG, "${ds.fileName} 远程 $remoteVersion <= 本地 $localVersion, 跳过")
            return false
        }
        // 原子写: 临时文件 + rename
        val target = cacheFile(ds)
        val tmp = File(target.parentFile, ds.fileName + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.writeText(text); tmp.delete()
        }
        Log.i(TAG, "${ds.fileName} 热更新 -> _version=$remoteVersion")
        return true
    }

    private fun httpGet(urlStr: String): String {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 20_000
            conn.readTimeout = 20_000
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { BufferedReader(InputStreamReader(it)).readText() } ?: ""
            if (code !in 200..299) throw Exception("HTTP $code")
            body
        } finally {
            conn.disconnect()
        }
    }

    /** 远程数据托管配置 —— TODO: 部署后填入你自己的 CDN / GitHub raw 地址。 */
    object RemoteConfig {
        /**
         * 数据文件所在目录的基址, 文件名与 assets 一致。例如:
         *   "https://raw.githubusercontent.com/<you>/<repo>/main/mining"
         * 留空则完全使用本地数据, 不发起网络请求。
         */
        var baseUrl: String = ""
    }

    companion object {
        private const val TAG = "MiningRepository"

        @Volatile private var instance: MiningRepository? = null

        /** 线程安全单例。首次调用执行解析 (~50-100ms, 建议放 IO scope)。 */
        fun get(context: Context): MiningRepository =
            instance ?: synchronized(this) {
                instance ?: MiningRepository(context.applicationContext).also { instance = it }
            }

        /** 让下次 [get] 重新构建实例 (热更新后调用)。 */
        fun invalidate() { synchronized(this) { instance = null } }
    }
}

// ──────────── JSONObject 小辅助 ────────────

private fun JSONObject.optIntOrNull(key: String): Int? =
    if (has(key) && !isNull(key)) optInt(key) else null

private fun JSONObject.optStringOrNull(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotBlank() } else null
