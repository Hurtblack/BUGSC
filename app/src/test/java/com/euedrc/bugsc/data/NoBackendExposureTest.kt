package com.euedrc.bugsc.data

import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class NoBackendExposureTest {
    @Test
    fun publicMainSourceDoesNotContainBackendClientImplementations() {
        val roots = publicSourceRoots() + listOf(
            File("../shared/src/commonMain"),
            File("../composeApp/src/commonMain"),
            File("../composeApp/src/iosMain"),
            File("../composeApp/src/iosPublic"),
        )
        val forbiddenFileNames = setOf(
            "ScmAuthGateway.kt",
            "ScmAuthProtocol.kt",
            "ScmApi.kt",
            "ScmClient.kt",
            "ScmMarketClient.kt",
            "MarketPublishClient.kt",
            "TransactionClient.kt",
            "ScApiClient.kt",
            "ScApiOnlineDataSource.kt",
        )
        val forbiddenTypeNames = listOf(
            "class ScmApi",
            "object ScmClient",
            "class ScmMarketClient",
            "class MarketPublishClient",
            "class TransactionClient",
            "class ScApiClient",
            "class ScApiOnlineDataSource",
        )
        val files = roots.flatMap { root ->
            root.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "java") }.toList()
        }
        val fileHits = files.filter { it.name in forbiddenFileNames }.map { it.path }
        val typeHits = files.flatMap { file ->
            val text = file.readText()
            forbiddenTypeNames.filter { needle -> text.contains(needle) }.map { needle -> "${file.path}: $needle" }
        }
        assertFalse(
            "Public source contains backend client implementations: ${fileHits + typeHits}",
            (fileHits + typeHits).isNotEmpty(),
        )
    }

    @Test
    fun publicMainSourceDoesNotContainGenericBackendSecurityFlowNames() {
        val roots = publicSourceRoots()
        val forbiddenTerms = listOf(
            "x-scapi-nonce",
            "x-scapi-sequence",
            "ScApiTicket",
            "ScApiSession",
            "flowcld",
            "app-api",
            "/system/captcha",
            "/member/",
            "ws-ticket",
        )
        val hits = roots.asSequence()
            .flatMap { root -> root.walkTopDown() }
            .filter { it.isFile && it.extension in setOf("kt", "java") }
            .flatMap { file ->
                val text = file.readText()
                forbiddenTerms.filter { term -> text.contains(term) }.map { term -> "${file.path}: $term" }
            }
            .toList()
        assertFalse("Public source exposes protected backend security flow names: $hits", hits.isNotEmpty())
    }

    /**
     * 合作商 API Key 与 identity token 不进入任何客户端源码集。
     *
     * 匿名客户端只允许使用 SCAPI 的短期 session/ticket。合作商 Key、identity 管理端点或
     * identity 凭据都不能写入 APK；未来若启用 identity，必须另设受信任的服务端边界。
     */
    @Test
    fun noSourceSetCarriesScapiCredentials() {
        val roots = publicSourceRoots() + File("../.private/full/java").takeIf(File::exists).let(::listOfNotNull)
        val forbiddenTerms = listOf(
            "SCAPI_API_KEY",
            "scapi_api_key",
            "x-scapi-api-key",
            "x-scapi-identity",
            "x-scapi-identity-token",
            "X-API-Key",
            "identity_token",
            "SCAPI_IDENTITY",
        )
        // 合作商 Key 是 40+ 位的无分隔大小写字母数字串；扫描长字面量而不是把样例写进仓库。
        // RSA 公钥（DER/Base64，以 MIG/MII 开头）按定义就是公开的，不算凭据。
        val longSecretLiteral = Regex("\"[A-Za-z0-9]{40,}\"")
        val hits = roots.asSequence()
            .flatMap { root -> root.walkTopDown() }
            .filter { it.isFile && it.extension in setOf("kt", "java") }
            .flatMap { file ->
                val text = file.readText()
                val termHits = forbiddenTerms.filter { text.contains(it) }.map { "${file.path}: $it" }
                val literalHits = longSecretLiteral.findAll(text)
                    .map { it.value.trim('"') }
                    .filterNot { it.startsWith("MIG") || it.startsWith("MII") }
                    .map { "${file.path}: suspicious long literal" }
                termHits + literalHits
            }
            .toList()
        assertFalse("Source may not carry SCAPI credentials: $hits", hits.isNotEmpty())
    }

    private fun publicSourceRoots(): List<File> =
        listOf("src/main/java", "src/oss/java", "src/full/java")
            .map(::File)
            .filter(File::exists)
}
