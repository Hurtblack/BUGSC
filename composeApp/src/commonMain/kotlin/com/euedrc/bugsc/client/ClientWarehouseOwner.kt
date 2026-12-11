package com.euedrc.bugsc.client

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import com.euedrc.bugsc.scm.ScmClientSession
import kotlinx.coroutines.*

internal data class ClientWarehouseState(
    val spaces: List<ClientWarehouseSpace> = emptyList(), val locations: List<ClientWarehouseLocation> = emptyList(),
    val itemOptions: List<ClientWarehouseItemOption> = emptyList(), val inventory: List<ClientWarehouseInventoryItem> = emptyList(),
    val total: Long = 0, val pageNo: Int = 1, val spaceId: Long? = null, val keyword: String = "",
    val selectedId: Long? = null, val busy: Boolean = false, val message: String? = null, val inventoryStale: Boolean = false,
    val loaded: Boolean = false, val itemQuery: String = "",
)
internal class ClientWarehouseWriteGate {
    var needsVerification by mutableStateOf(false)
    var inFlight by mutableStateOf(false)
    var revision = 0L
}
internal class ClientWarehouseReview internal constructor(
    val mutation: ClientWarehouseMutation, internal val revision: Long, internal val idempotencyKey: String?,
)
internal class ClientWarehousePageLease

/** Authenticated typed operations only. A consumed preview is never retried automatically. */
internal class ClientWarehouseOwner(
    private val scope: CoroutineScope,
    private val service: ClientWarehouseService?,
    private val session: ScmClientSession,
    private val writeGate: ClientWarehouseWriteGate = ClientWarehouseWriteGate(),
    private val onWriteResult: (ClientWarehouseWriteResult) -> Unit = {},
    private val newKey: () -> String = ::platformNewDeviceId,
) {
    var state by mutableStateOf(ClientWarehouseState()); private set
    var preview by mutableStateOf<ClientWarehouseReview?>(null); private set
    val listState = LazyListState()
    val enabled get() = alive && service?.available == true && session.isLoggedIn && session.userId > 0 && ClientBusinessOwners.isAllowed(service, session)
    val isActive get() = alive
    val needsVerification get() = writeGate.needsVerification
    val writeInFlight get() = writeGate.inFlight
    val canWrite get() = service?.supportsWrites == true && enabled && !state.busy && !writeGate.inFlight && !writeGate.needsVerification && !state.inventoryStale
    val canAcknowledge get() = enabled && !state.busy && !writeGate.inFlight && writeGate.needsVerification && verifiedReadRevision == writeGate.revision
    val selectedItem get() = state.inventory.firstOrNull { it.id == state.selectedId }
    val starMapUrl get() = service?.starMapUrl
    private var alive = true
    private var revision = 0L
    private var operation: Job? = null
    private var page: ClientWarehousePageLease? = null
    private var failedRead: (() -> Job?)? = null
    private var verifiedReadRevision: Long? = null
    private val unregisterBusiness = ClientBusinessOwners.register(service, ::retire)

    fun enterPage(): ClientWarehousePageLease {
        if (page != null) cancel()
        return ClientWarehousePageLease().also { page = it }
    }
    fun leavePage(opening: ClientWarehousePageLease) { if (page === opening) { page = null; cancel() } }
    fun retire() {
        if (!alive) return
        alive = false
        unregisterBusiness()
        page = null; cancel(); state = ClientWarehouseState(); failedRead = null
        // The account's writeGate deliberately survives: a retired in-flight write is uncertain.
    }
    private fun cancel() {
        revision++; preview = null; operation?.cancel(); operation = null
        state = state.copy(busy = false)
    }
    private fun current(generation: Long) = enabled && generation == revision
    private suspend fun checkCurrent(generation: Long) { currentCoroutineContext().ensureActive(); if (!current(generation)) throw CancellationException("Obsolete warehouse operation") }

    private fun read(retry: () -> Job?, verifiesInventory: Boolean = false, block: suspend (Long) -> Unit): Job? {
        if (!enabled || state.busy) return null
        val generation = ++revision
        val gateRevision = writeGate.revision
        preview = null; failedRead = null
        state = state.copy(busy = true, message = null)
        return scope.launch {
            try {
                block(generation)
                checkCurrent(generation)
                if (verifiesInventory && !writeGate.inFlight && gateRevision == writeGate.revision) verifiedReadRevision = gateRevision
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { if (current(generation)) { failedRead = retry; state = state.copy(message = "仓库读取失败，已保留已有数据，请重试") } }
            finally { if (current(generation)) { state = state.copy(busy = false); operation = null } }
        }.also { operation = it }
    }
    fun retryRead(): Job? = failedRead?.invoke()

    fun refresh(): Job? = read(::refresh, verifiesInventory = true) { generation ->
        val spaces = service!!.spaces(session).toList()
        require(spaces.map { it.id }.distinct().size == spaces.size && spaces.all { it.id > 0 && it.locationId > 0 && it.name.isNotBlank() })
        checkCurrent(generation)
        val selected = state.spaceId?.takeIf { id -> spaces.any { it.id == id } }
        val keyword = state.keyword
        val result = service.inventory(session, 1, 20, selected, keyword)
        validatePage(result, selected)
        checkCurrent(generation)
        state = state.copy(spaces = spaces, inventory = result.items.toList(), total = result.total, pageNo = 1, spaceId = selected,
            selectedId = state.selectedId?.takeIf { id -> result.items.any { it.id == id } }, inventoryStale = false, loaded = true,
            message = if (spaces.isEmpty()) "还没有个人仓库空间" else if (result.items.isEmpty()) "没有匹配的库存" else "已读取仓库库存")
    }
    fun searchInventory(pageNo: Int = 1, spaceId: Long? = state.spaceId, keyword: String = state.keyword): Job? {
        if (pageNo <= 0 || (spaceId != null && state.spaces.none { it.id == spaceId })) { state = state.copy(message = "请选择有效仓库和页码"); return null }
        val query = keyword.trim()
        return read({ searchInventory(pageNo, spaceId, query) }, verifiesInventory = true) { generation ->
            val result = service!!.inventory(session, pageNo, 20, spaceId, query)
            validatePage(result, spaceId)
            checkCurrent(generation)
            state = state.copy(inventory = result.items.toList(), total = result.total, pageNo = pageNo, spaceId = spaceId, keyword = query,
                selectedId = state.selectedId?.takeIf { id -> result.items.any { it.id == id } }, inventoryStale = false, loaded = true,
                message = if (result.items.isEmpty()) "没有匹配的库存" else "已读取仓库库存")
        }
    }
    fun loadLocations(keyword: String): Job? = read({ loadLocations(keyword) }) { generation ->
        val values = service!!.locations(session, keyword.trim()).toList()
        require(values.map { it.id }.distinct().size == values.size && values.all { it.id > 0 && (it.name.isNotBlank() || it.fullPath.isNotBlank()) })
        checkCurrent(generation)
        state = state.copy(locations = values.filter { it.warehouseEnabled }, message = if (values.none { it.warehouseEnabled }) "没有仓储可用地点" else "已读取仓储可用地点")
    }
    fun searchItems(keyword: String): Job? {
        val query = keyword.trim()
        if (query.isBlank()) { state = state.copy(message = "请输入物品名称"); return null }
        return read({ searchItems(query) }) { generation ->
            val values = service!!.searchItems(session, query).toList()
            require(values.all { it.id > 0 && (it.name.isNotBlank() || it.nameEn.isNotBlank()) })
            checkCurrent(generation)
            state = state.copy(itemOptions = values.distinctBy { it.id }.take(20), itemQuery = query, message = if (values.isEmpty()) "没有匹配物品" else "请选择搜索结果中的物品（最多20项）")
        }
    }
    private fun validatePage(value: ClientWarehouseInventoryPage, spaceId: Long?) {
        require(value.total >= 0 && value.items.size <= 20 && value.total >= value.items.size && value.items.map { it.id }.distinct().size == value.items.size)
        require(value.items.all { it.id > 0 && it.itemId > 0 && it.spaceId > 0 && it.quantity >= 0 && it.reservedQuantity >= 0 &&
            (it.itemName.isNotBlank() || it.itemNameEn.isNotBlank()) && (spaceId == null || it.spaceId == spaceId) })
    }
    fun selectItem(id: Long?) { if (!state.busy) { revision++; preview = null; state = state.copy(selectedId = id?.takeIf { key -> state.inventory.any { it.id == key } }) } }
    fun dismissReview() { preview = null }

    fun review(mutation: ClientWarehouseMutation): ClientWarehouseReview? {
        preview = null
        if (!canWrite) return null
        revision++
        val normalized = when (mutation) {
            is ClientWarehouseMutation.CreateSpace -> mutation.copy(draft = mutation.draft.copy(name = mutation.draft.name.trim(), description = mutation.draft.description.trim()))
            is ClientWarehouseMutation.StockIn -> mutation.copy(draft = mutation.draft.copy(note = mutation.draft.note.trim()))
            is ClientWarehouseMutation.StockOut -> mutation.copy(draft = mutation.draft.copy(note = mutation.draft.note.trim()))
            is ClientWarehouseMutation.Sell -> mutation.copy(draft = mutation.draft.copy(unitPrice = mutation.draft.unitPrice.trim()))
        }
        val errors = ClientWarehouseRules.validate(normalized).toMutableList()
        when (normalized) {
            is ClientWarehouseMutation.CreateSpace -> if (state.locations.none { it.id == normalized.draft.locationId && it.warehouseEnabled }) errors += "请从仓储可用地点中选择"
            is ClientWarehouseMutation.StockIn -> {
                if (state.spaces.none { it.id == normalized.draft.spaceId }) errors += "请从已有仓库中选择"
                if (state.itemOptions.none { it.id == normalized.draft.itemId }) errors += "请重新搜索并选择物品"
            }
            is ClientWarehouseMutation.StockOut -> if (state.inventory.none { it == normalized.item }) errors += "库存已变化，请重新读取后预览"
            is ClientWarehouseMutation.Sell -> {
                if (state.inventory.none { it == normalized.item }) errors += "库存已变化，请重新读取后预览"
                val location = normalized.item.location?.id?.takeIf { it > 0 }
                    ?: state.spaces.firstOrNull { it.id == normalized.item.spaceId }?.locationId
                if (location == null || location <= 0) errors += "该库存没有有效仓储地点"
            }
        }
        if (errors.isNotEmpty()) { state = state.copy(message = errors.distinct().joinToString("；")); return null }
        val key = when (normalized) {
            is ClientWarehouseMutation.CreateSpace -> null
            is ClientWarehouseMutation.StockIn -> "scmobiglas-${newKey()}"
            is ClientWarehouseMutation.StockOut -> "scmobiglas-stock_out-${newKey()}"
            is ClientWarehouseMutation.Sell -> "scmobiglas-sell-${newKey()}"
        }
        return ClientWarehouseReview(normalized, revision, key).also { preview = it; state = state.copy(message = null) }
    }

    fun confirm(ticket: ClientWarehouseReview): Job? {
        if (ticket !== preview || ticket.revision != revision || !canWrite) return null
        preview = null
        val generation = ++revision
        state = state.copy(busy = true, message = "正在提交仓库操作")
        return scope.launch {
            var started = false
            try {
                checkCurrent(generation)
                writeGate.inFlight = true; writeGate.needsVerification = true; writeGate.revision++; started = true
                val outcome = when (val mutation = ticket.mutation) {
                    is ClientWarehouseMutation.CreateSpace -> service!!.createSpace(session, mutation.draft)
                    is ClientWarehouseMutation.StockIn -> service!!.stockIn(session, mutation.draft, requireNotNull(ticket.idempotencyKey))
                    is ClientWarehouseMutation.StockOut -> service!!.stockOut(session, mutation.item, mutation.draft, requireNotNull(ticket.idempotencyKey))
                    is ClientWarehouseMutation.Sell -> service!!.listForSale(session, mutation.item, mutation.draft, requireNotNull(ticket.idempotencyKey))
                }
                checkCurrent(generation)
                when (outcome) {
                    is ClientWarehouseWriteResult.Confirmed -> {
                        require(outcome.receipt.orderId?.let { it > 0 } != false && outcome.receipt.space?.let { it.id > 0 && it.locationId > 0 } != false)
                        writeGate.needsVerification = false
                        state = state.copy(inventoryStale = true, message = "操作已确认，请刷新仓库核对最新库存后再继续")
                    }
                    is ClientWarehouseWriteResult.Rejected -> {
                        writeGate.needsVerification = false
                        state = state.copy(message = when (outcome.reason) {
                            ClientWarehouseRejection.AUTH_REQUIRED -> "仓库操作需要有效SCM登录，请重新登录后预览"
                            ClientWarehouseRejection.UNAVAILABLE -> "当前仓库操作不可用"
                            ClientWarehouseRejection.CONFLICT -> "库存或仓储状态已变化，请刷新后重新预览"
                            ClientWarehouseRejection.REJECTED -> "仓库操作被拒绝，请核对内容后重新预览"
                        })
                    }
                    ClientWarehouseWriteResult.Unknown -> state = state.copy(message = "操作结果未确认，请刷新并人工核对，勿重复提交")
                }
                if (current(generation)) runCatching { onWriteResult(outcome) }
            } catch (cancel: CancellationException) {
                if (started) writeGate.needsVerification = true
                if (current(generation) && started) runCatching { onWriteResult(ClientWarehouseWriteResult.Unknown) }
                throw cancel
            }
            catch (_: Exception) {
                if (started) writeGate.needsVerification = true
                if (current(generation)) state = state.copy(message = "操作结果未确认，请刷新并人工核对，勿重复提交")
                if (current(generation) && started) runCatching { onWriteResult(ClientWarehouseWriteResult.Unknown) }
            } finally {
                if (started) { writeGate.inFlight = false; writeGate.revision++ }
                if (current(generation)) { state = state.copy(busy = false); operation = null }
            }
        }.also { operation = it }
    }

    fun acknowledgeVerified(): Boolean {
        if (!canAcknowledge) return false
        writeGate.needsVerification = false; verifiedReadRevision = null; revision++; preview = null
        state = state.copy(message = "已按用户确认解除锁定；下次操作仍须重新预览并确认")
        return true
    }

    suspend fun image(url: String): ByteArray? {
        if (!enabled || url.isBlank()) return null
        val bytes = service!!.media(session, url)
        currentCoroutineContext().ensureActive()
        if (!enabled) throw CancellationException("Inactive warehouse media")
        require(bytes == null || bytes.size <= 8 * 1024 * 1024)
        return bytes
    }
}

/** Account-scoped uncertainty survives page and host recreation without retaining passwords. */
internal object ApplicationWarehouse {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private class GateEntry(val service: ClientWarehouseService?, val userId: Long, val gate: ClientWarehouseWriteGate)
    private val gates = mutableListOf<GateEntry>()
    private var activeService: ClientWarehouseService? = null
    private var activeSession: ScmClientSession? = null
    private var active: ClientWarehouseOwner? = null
    fun gateForSession(service: ClientWarehouseService?, session: ScmClientSession): ClientWarehouseWriteGate {
        if (session.userId <= 0) return ClientWarehouseWriteGate()
        return gates.firstOrNull { it.service === service && it.userId == session.userId }?.gate
            ?: ClientWarehouseWriteGate().also { gates += GateEntry(service, session.userId, it) }
    }
    fun forSession(service: ClientWarehouseService?, session: ScmClientSession): ClientWarehouseOwner {
        if (activeService === service && activeSession == session && active?.isActive == true) return requireNotNull(active)
        active?.retire()
        val gate = gateForSession(service, session)
        return ClientWarehouseOwner(scope, service, session, gate).also { activeService = service; activeSession = session; active = it }
    }
}
