package com.euedrc.bugsc.wb

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*

data class WbHttpRequest(val url: String, val method: String = "GET", val body: String? = null, val headers: Map<String, String> = emptyMap())
data class WbHttpResponse(val status: Int, val body: String, val setCookies: List<String> = emptyList())
fun interface WbTransport { suspend fun execute(request: WbHttpRequest): WbHttpResponse }

/** Each fetch has its own anonymous cookie jar, independent of any signed-in account. */
class WbRemoteProtocol(private val transport: WbTransport) {
    suspend fun fetch(version: Long, generatedAt: String): WbCatalog {
        val cookies = linkedMapOf<String, String>()
        var csrf = ""
        suspend fun request(path: String, body: String? = null): String {
            currentCoroutineContext().ensureActive()
            val headers = buildMap {
                put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0 Safari/537.36")
                put("Referer", "$BASE/en/pledge")
                put("Accept", "*/*")
                if (body != null) put("Content-Type", "application/json")
                if (csrf.isNotBlank()) put("X-CSRF-TOKEN", csrf)
                if (cookies.isNotEmpty()) put("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            }
            val response = transport.execute(WbHttpRequest(BASE + path, if (body == null) "GET" else "POST", body, headers))
            currentCoroutineContext().ensureActive()
            response.setCookies.forEach {
                val pair = it.substringBefore(';').trim()
                val name = pair.substringBefore('=')
                if (name in COOKIE_NAMES) cookies[name] = pair.substringAfter('=', "")
            }
            check(response.status in 200..299) { "RSI 请求失败 (HTTP ${response.status})" }
            return response.body
        }
        suspend fun gql(path: String, query: String, variables: JsonObject? = null): JsonObject {
            val payload = buildJsonObject { put("query", query); if (variables != null) put("variables", variables) }
            val root = Json.parseToJsonElement(request(path, payload.toString())).jsonObject
            check((root["errors"] as? JsonArray).isNullOrEmpty()) { "RSI GraphQL 返回错误" }
            return root["data"] as? JsonObject ?: error("RSI GraphQL 缺少数据")
        }
        val html = request("/en/pledge")
        csrf = Regex("""csrf-token["']\s+content=["']([^"']+)""").find(html)?.groupValues?.get(1).orEmpty()
        check(csrf.isNotBlank() && !cookies["Rsi-Token"].isNullOrBlank()) { "无法建立 RSI 匿名会话" }
        request("/api/account/v2/setAuthToken", "{}")
        request("/api/ship-upgrades/setContextToken", "{}")
        val ships = gql("/pledge-store/api/upgrade/v2/graphql", UPGRADE_QUERY)["to"]?.jsonObject?.get("ships") as? JsonArray
            ?: error("RSI 升级船列表不可用")
        val items = linkedMapOf<String, WbItem>()
        ships.forEach { element ->
            val ship = element.jsonObject
            val skus = ship["skus"] as? JsonArray ?: return@forEach
            var wb: Long? = null
            var standard: Long? = null
            skus.forEach { skuElement ->
                val sku = skuElement.jsonObject
                val cents = (sku["price"] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }
                if (sku.text("title").contains("warbond", true)) {
                    if (cents != null) wb = cents
                } else if (cents != null) standard = maxOf(standard ?: 0, cents)
            }
            val id = ship.text("id")
            val name = ship.text("name")
            if (wb != null && id.isNotBlank() && name.isNotBlank()) items[id] = WbItem(name, warbondPrice = wb!! / 100.0, standardPrice = standard?.let { it / 100.0 })
        }
        check(items.isNotEmpty()) { "未找到 WB 折扣船，RSI 数据可能已变更" }
        for (page in 1..12) {
            val data = try {
                gql("/graphql", BROWSE_QUERY, buildJsonObject {
                    put("query", buildJsonObject { put("page", page); put("limit", 30); put("ships", buildJsonObject { put("all", true) }) })
                })
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { break }
            val store = data["store"] as? JsonObject ?: break
            val search = store["search"] as? JsonObject ?: break
            val resources = search["resources"] as? JsonArray ?: break
            if (resources.isEmpty()) break
            resources.forEach { element ->
                val resource = element as? JsonObject ?: return@forEach
                val id = resource.text("id")
                val item = items[id] ?: return@forEach
                val image = (resource["imageComposer"] as? JsonArray)?.mapNotNull { it as? JsonObject }
                    ?.firstOrNull { it.text("slot") == "thumbnail" }?.text("url")
                items[id] = item.copy(url = absolute(resource.text("url")), thumbnail = absolute(image))
            }
            if (items.values.all { it.url != null }) break
        }
        return WbCatalog(version, generatedAt, items.values.toList())
    }

    private fun absolute(value: String?): String? = when {
        value.isNullOrBlank() -> null
        value.startsWith("https://") -> value
        value.startsWith("/") && !value.startsWith("//") -> BASE + value
        else -> null
    }

    companion object {
        private const val BASE = "https://robertsspaceindustries.com"
        private val COOKIE_NAMES = setOf("Rsi-Token", "Rsi-Account-Auth", "Rsi-ShipUpgrades-Context")
        private const val UPGRADE_QUERY = "query{ to{ ships{ id name skus{ id title price upgradePrice } } } }"
        private const val BROWSE_QUERY = "query(\$query: SearchQuery!){ store(name:\"pledge\", browse:true){ search(query:\$query){ resources{ ... on RSIShip{ id url imageComposer{ slot url } } } } } }"
    }
}

private fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
