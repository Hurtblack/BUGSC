package com.euedrc.bugsc.data

import org.json.JSONObject

/** Validates the host-only value returned by SCM region discovery without exposing network configuration. */
object ScmRegionHostParser {
    private val validHost = Regex("^[A-Za-z0-9.-]+$")

    fun parse(responseBody: String): String? = runCatching {
        JSONObject(responseBody).optString("apiHost").trim().takeIf {
            it.isNotBlank() && it.length <= 253 && validHost.matches(it) && !it.startsWith('.') && !it.endsWith('.')
        }
    }.getOrNull()
}
