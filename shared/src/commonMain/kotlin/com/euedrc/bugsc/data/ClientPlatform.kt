package com.euedrc.bugsc.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Ordinary preferences must never store account credentials. */
interface ClientSettings {
    fun read(key: String): String?
    fun write(key: String, value: String)
}
interface CredentialStore {
    fun read(account: String): String?
    fun write(account: String, value: String)
    fun clear(account: String)
}
interface PackagedResources { suspend fun read(path: String): ByteArray }
interface CatalogIndex { suspend fun invalidate(catalog: String) }
interface ExternalLinks { fun open(url: String): Boolean }
interface ClipboardAccess { fun copy(text: String): Boolean }
interface UserSharing { fun share(text: String): Boolean }
/** Export only sanitized, local diagnostics; sharing requires a separate user action. */
interface DiagnosticExport { suspend fun export(): ByteArray }

class SettingsBugStore(private val settings: ClientSettings) : BugStore {
    override fun bugs() = SAMPLE_BUGS + userBugs()
    override fun userBugs(): List<Bug> = settings.read("bug_user_submissions")?.let(BugStorageCodec::decode) ?: emptyList()
    override fun saveUserBugs(bugs: List<Bug>) = settings.write("bug_user_submissions", BugStorageCodec.encode(bugs))
    override fun favorites(): Set<String> = settings.read("bug_favorites")?.let {
        Json.decodeFromString<List<String>>(it).toSet()
    } ?: emptySet()
    override fun saveFavorites(ids: Set<String>) = settings.write("bug_favorites", Json.encodeToString(ids.sorted()))
}
