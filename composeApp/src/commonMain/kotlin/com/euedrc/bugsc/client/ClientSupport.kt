package com.euedrc.bugsc.client

import com.euedrc.bugsc.news.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

internal enum class LegalDocument(val fileName: String, val title: String, val documentHeading: String) {
    PRIVACY("privacy_policy.html", "隐私政策", "SCMobiGlas 隐私政策"), AGREEMENT("user_agreement.html", "用户协议", "SCMobiGlas 用户协议"), DISCLAIMER("disclaimer.html", "免责声明", "免责声明");
    companion object { fun fromFile(file: String) = entries.firstOrNull { it.fileName == file } }
}

internal suspend fun LegalDocument.bodyBlocks(html: String): List<NewsContentBlock> {
    val item = NewsItem("", "", "", "", emptyList(), "", "", "", NewsSourceContent(html, emptyList()))
    return NewsContentProjector.project(item).blocks.filterIndexed { index, block ->
        block !is NewsContentBlock.Image &&
            !(index == 0 && block is NewsContentBlock.Heading && block.level == 1 && block.text == documentHeading)
    }
}

internal enum class DiagnosticOutcome { SUCCESS, FAILURE, CANCELLED }
internal enum class DiagnosticCode { HTTP, NETWORK, TIMEOUT, INVALID_REQUEST, TOO_LARGE, CANCELLED }
internal enum class DiagnosticStage { TRANSPORT, LOGIN, CAPTCHA, INVENTORY, PROFILE, ASSET_ACTION }
internal data class DiagnosticEvent(
    val scope: ServiceScope, val outcome: DiagnosticOutcome, val code: DiagnosticCode,
    val stage: DiagnosticStage = DiagnosticStage.TRANSPORT, val httpStatus: Int? = null,
) { init { require(httpStatus == null || httpStatus in 100..599) } }
internal interface DiagnosticStorage {
    suspend fun read(day: String): String?
    suspend fun replace(day: String, text: String)
    suspend fun prune(day: String)
}

/** Only closed fields enter diagnostics. Request objects, inputs and response bodies are never accepted. */
internal class DiagnosticJournal(
    private val storage: DiagnosticStorage,
    private val day: () -> String,
    private val limit: Int = 256,
) {
    private val mutex = Mutex()
    init { require(limit in 1..256) }
    private fun today() = day().also { require(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}").matches(it)) }
    private suspend fun entries(date: String): List<DiagnosticEvent> {
        storage.prune(date)
        val raw = storage.read(date) ?: return emptyList()
        require(raw.encodeToByteArray().size <= 128 * 1024) { "Diagnostic log is too large" }
        val root = Json.parseToJsonElement(raw) as? JsonArray ?: error("Invalid diagnostic log")
        return root.takeLast(limit).mapNotNull { row ->
            val obj = row as? JsonObject ?: return@mapNotNull null
            fun field(key: String) = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val scope = ServiceScope.entries.firstOrNull { it.name == field("scope") } ?: return@mapNotNull null
            val outcome = DiagnosticOutcome.entries.firstOrNull { it.name == field("outcome") } ?: return@mapNotNull null
            val code = DiagnosticCode.entries.firstOrNull { it.name == field("code") } ?: return@mapNotNull null
            val stage = DiagnosticStage.entries.firstOrNull { it.name == field("stage") } ?: DiagnosticStage.TRANSPORT
            val status = (obj["httpStatus"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
            DiagnosticEvent(scope, outcome, code, stage, status?.takeIf { it in 100..599 })
        }
    }
    suspend fun record(event: DiagnosticEvent) = mutex.withLock {
        val date = today()
        val rows = (entries(date) + event).takeLast(limit)
        storage.replace(date, buildJsonArray { rows.forEach { row -> add(buildJsonObject {
            put("scope", row.scope.name); put("outcome", row.outcome.name); put("code", row.code.name)
            put("stage", row.stage.name)
            row.httpStatus?.let { put("httpStatus", it) }
        }) } }.toString())
    }
    suspend fun export(platform: String, version: String, distribution: String): String = mutex.withLock {
        val date = today()
        fun safe(value: String) = value.takeIf { Regex("[A-Za-z0-9._-]{1,40}").matches(it) } ?: "unknown"
        val rows = entries(date)
        buildString {
            append("SCMobiGlas\nPlatform: ${safe(platform)}\nVersion: ${safe(version)}\nDistribution: ${safe(distribution)}\nDate: $date\nNetwork: unknown\n")
            append("scope\toutcome\tcode\tstage\thttpStatus\n")
            rows.forEach { append("${it.scope.name}\t${it.outcome.name}\t${it.code.name}\t${it.stage.name}\t${it.httpStatus ?: "--"}\n") }
        }
    }
}

internal data class ClientBuildInfo(val platform: String, val version: String, val build: String)
internal expect fun clientBuildInfo(): ClientBuildInfo
internal expect fun localDiagnosticDay(): String
internal expect fun platformDiagnosticStorage(): DiagnosticStorage
internal expect fun platformShareSupportText(text: String): Boolean

internal object ClientDiagnostics {
    @kotlin.concurrent.Volatile private var enabled = false
    @kotlin.concurrent.Volatile private var distribution = "public"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val journal by lazy { DiagnosticJournal(platformDiagnosticStorage(), ::localDiagnosticDay) }
    private sealed interface Work {
        class Record(val event: DiagnosticEvent) : Work
        class Export(val result: CompletableDeferred<String>) : Work
        data object Prune : Work
    }
    private val queue = Channel<Work>(256)
    init {
        scope.launch {
            for (work in queue) {
                try {
                    when (work) {
                        is Work.Record -> journal.record(work.event)
                        is Work.Export -> {
                            val info = clientBuildInfo()
                            work.result.complete(journal.export(info.platform, info.version, distribution))
                        }
                        Work.Prune -> journal.export("unknown", "unknown", "public")
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { if (work is Work.Export) work.result.completeExceptionally(IllegalStateException("无法读取当日日志")) }
            }
        }
    }
    fun start(full: Boolean = false) {
        distribution = if (full) "full" else "public"
        enabled = true
        queue.trySend(Work.Prune)
    }
    fun record(event: DiagnosticEvent) { if (enabled) queue.trySend(Work.Record(event)) }
    suspend fun export(): String {
        val result = CompletableDeferred<String>()
        queue.send(Work.Export(result))
        return result.await()
    }
}
