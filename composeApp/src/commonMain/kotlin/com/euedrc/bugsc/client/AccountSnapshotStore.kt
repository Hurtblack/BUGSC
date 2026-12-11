package com.euedrc.bugsc.client

import com.euedrc.bugsc.auth.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal interface AccountSnapshotStore {
    suspend fun read(): String?
    suspend fun replace(value: String?)
}
internal object NoAccountSnapshots : AccountSnapshotStore {
    override suspend fun read(): String? = null
    override suspend fun replace(value: String?) = Unit
}
internal expect fun platformAccountSnapshotStore(): AccountSnapshotStore

@Serializable
internal data class AccountSnapshot(
    val account: String,
    val profile: RsiCitizenProfile? = null,
    val inventory: List<RsiHangarItem> = emptyList(),
    val inventoryComplete: Boolean = false,
)
internal object AccountSnapshotCodec {
    private val json = Json { ignoreUnknownKeys = true }
    fun decode(raw: String): AccountSnapshot {
        require(raw.encodeToByteArray().size <= 4 * 1024 * 1024)
        return json.decodeFromString<AccountSnapshot>(raw).also {
            require(it.account.isNotBlank())
            require(it.inventory.size <= 10_000 && it.inventory.all { item -> item.id.isNotBlank() })
            require(it.inventory.map(RsiHangarItem::id).distinct().size == it.inventory.size)
        }
    }
    fun encode(value: AccountSnapshot): String = json.encodeToString(value).also {
        require(it.encodeToByteArray().size <= 4 * 1024 * 1024)
    }
}
