package com.euedrc.bugsc.news

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

class NewsClient(
    private val postBody: (String, String) -> String = Companion::httpPostJson,
) {

    data class PageInfo(
        val total: Int,
        val totalPages: Int,
    )

    fun fetchNewsPage(pageNumber: Int, searchText: String = "", messageType: String = DEFAULT_MESSAGE_TYPE): List<NewsItem> {
        val payload = JSONObject().apply {
            put("message_type", messageType)
            put("page_number", pageNumber)
            put("search_text", searchText)
        }
        return parseNewsList(postBody(NEWS_API_URL, payload.toString()))
    }

    fun fetchPageInfo(searchText: String = "", messageType: String = DEFAULT_MESSAGE_TYPE): PageInfo {
        val payload = JSONObject().apply {
            put("message_type", messageType)
            put("search_text", searchText)
        }
        return parsePageInfo(postBody(PAGE_INFO_API_URL, payload.toString()))
    }

    companion object {
        private const val USER_AGENT = "SCMobiGlas-Android-App"
        private const val NEWS_API_URL = "https://news.citizenwiki.cn/v2/api/news"
        private const val PAGE_INFO_API_URL = "https://news.citizenwiki.cn/v2/api/page_size"
        private const val DEFAULT_MESSAGE_TYPE = "新闻"

        fun parseNewsList(json: String): List<NewsItem> = NewsProtocol.parsePage(json)

        fun parsePageInfo(json: String): PageInfo {
            val obj = JSONObject(json)
            return PageInfo(
                total = obj.optInt("total", 0),
                totalPages = obj.optInt("totalPages", 0),
            )
        }

        fun summaryFromHtml(html: String): String = NewsProtocol.summaryFromHtml(html)

        fun extractImageUrls(description: String, detailedDescription: List<String>): List<String> =
            NewsProtocol.extractImageUrls(description, detailedDescription)

        private fun httpPostJson(url: String, body: String): String {
            val conn = URL(url).openConnection() as HttpURLConnection
            return try {
                conn.connectTimeout = 15_000
                conn.readTimeout = 15_000
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("User-Agent", USER_AGENT)
                OutputStreamWriter(conn.outputStream).use { it.write(body) }
                if (conn.responseCode !in 200..299) {
                    throw IllegalStateException("资讯源返回 ${conn.responseCode}")
                }
                BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }

    }
}
