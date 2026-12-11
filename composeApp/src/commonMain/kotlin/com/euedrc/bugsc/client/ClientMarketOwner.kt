package com.euedrc.bugsc.client

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.euedrc.bugsc.scm.ScmClientSession
import kotlinx.coroutines.*

internal enum class ClientMarketScreen { PUBLIC, OWN, DETAIL, CREATE, EDIT }
internal data class ClientMarketImageApproval(val readId: Long, val uploadRevision: Long)
internal class ClientMarketReview internal constructor(val mutation: ClientMarketMutation, internal val generation: Long, internal val ledgerRevision: Long,
    internal val imageApproval: ClientMarketImageApproval? = null)

/** One host-owned market session. Provider completion is checked against account and channel generations. */
internal class ClientMarketOwner(
    private val scope: CoroutineScope,
    val service: ClientMarketService?,
    initialSession: ScmClientSession?,
    private val onWriteResult: (ClientMarketResult<ClientMarketReceipt>) -> Unit = {},
) {
    private var session = initialSession
    var generation by mutableStateOf(0L); private set
    val available get() = service?.available == true && ClientBusinessOwners.isAllowed(service, session)
    val signedIn get() = session?.isLoggedIn == true && ClientBusinessOwners.isAllowed(service, session)
    var screen by mutableStateOf(ClientMarketScreen.PUBLIC); private set
    var keyword by mutableStateOf("")
    var publicType by mutableStateOf(ClientMarketType.SELL)
    var ownType by mutableStateOf<ClientMarketType?>(null)
    var publicOrders by mutableStateOf<List<ClientMarketOrder>>(emptyList()); private set
    var ownOrders by mutableStateOf<List<ClientMarketOrder>>(emptyList()); private set
    var publicPage by mutableStateOf(0); private set
    var ownPage by mutableStateOf(0); private set
    var publicTotal by mutableStateOf(0L); private set
    var ownTotal by mutableStateOf(0L); private set
    var publicRequest by mutableStateOf<ClientMarketListRequest?>(null); private set
    var ownRequest by mutableStateOf<ClientMarketListRequest?>(null); private set
    var selectedOrder by mutableStateOf<ClientMarketOrder?>(null); private set
    private var detailReturn = ClientMarketScreen.PUBLIC
    var draft by mutableStateOf(ClientMarketPublishDraft())
    var itemKeyword by mutableStateOf("")
    var itemResults by mutableStateOf<List<ClientMarketItem>>(emptyList()); private set
    var locations by mutableStateOf<List<ClientMarketLocation>>(emptyList()); private set
    var imageStatuses by mutableStateOf<Map<Long, ClientMarketImageStatus?>>(emptyMap()); private set
    var editPrice by mutableStateOf("")
    var editQuantity by mutableStateOf("")
    var editQuality by mutableStateOf("")
    var editExpiry by mutableStateOf(ClientMarketExpiry.SEVEN_DAYS)
    var pending by mutableStateOf<ClientMarketReview?>(null); private set
    private var localWriting by mutableStateOf(false)
    private var reconciledTicket by mutableStateOf<ClientMarketWriteTicket?>(null)
    private val writeSlot get() = ClientMarketLedger.current(service, marketAccountKey(session))
    val writing get() = localWriting || writeSlot?.physicalInFlight == true
    val unknownResult get() = writeSlot?.phase == ClientMarketWritePhase.UNKNOWN
    val reconciledRead get() = unknownResult && !writing && reconciledTicket != null && writeSlot?.ticket === reconciledTicket
    val unknownImageItemId get() = writeSlot?.takeIf { it.phase == ClientMarketWritePhase.UNKNOWN }?.ticket?.imageItemId
    val unknownPrompt get() = if (unknownImageItemId != null) "图片上传结果未确认，请刷新对应物品审核状态核对；不要重复上传" else "操作结果未确认，请先刷新我的挂单核对；不要重复提交"
    var mutationMessage by mutableStateOf<String?>(null); private set
    var readMessage by mutableStateOf<String?>(null); private set
    var validationMessage by mutableStateOf<String?>(null); private set
    var loadingChannels by mutableStateOf<Set<String>>(emptySet()); private set
    val publicListState = LazyListState()
    val ownListState = LazyListState()
    private val reads = mutableMapOf<String, Job>()
    private val readIds = mutableMapOf<String, Long>()
    private val imageApprovals = mutableMapOf<Long, ClientMarketImageApproval>()
    private var write: Job? = null
    private var activeMutation: ClientMarketMutation? = null
    private var activeTicket: ClientMarketWriteTicket? = null
    private var failedRead: ReadTarget? = null
    private var unregister: (() -> Unit)? = null
    private sealed interface ReadTarget {
        data class ListPage(val own: Boolean, val request: ClientMarketListRequest, val append: Boolean) : ReadTarget
        data class Detail(val number: String) : ReadTarget
        data class Items(val keyword: String) : ReadTarget
        data object Locations : ReadTarget
        data class ImageStatus(val itemId: Long) : ReadTarget
    }
    init {
        unregister = ClientBusinessOwners.register(service) { replaceSession(null, force = true); leave() }
    }
    val hasReadFailure get() = failedRead != null
    fun loading(channel: String) = channel in loadingChannels
    fun owns(order: ClientMarketOrder): Boolean = signedIn &&
        ((session!!.userId > 0 && order.creatorId == session!!.userId) || ownOrders.any { it.orderNumber == order.orderNumber })

    fun replaceSession(next: ScmClientSession?, force: Boolean = false) {
        if (!force && session == next) return
        if (localWriting) activeTicket?.let(ClientMarketLedger::unknown)
        generation++
        reads.values.toList().forEach(Job::cancel)
        reads.clear(); write?.cancel(); write = null; activeMutation = null; activeTicket = null
        session = next
        pending = null; localWriting = false; reconciledTicket = null
        publicOrders = emptyList(); ownOrders = emptyList(); publicPage = 0; ownPage = 0
        publicTotal = 0; ownTotal = 0; publicRequest = null; ownRequest = null
        selectedOrder = null; draft = ClientMarketPublishDraft(); itemResults = emptyList(); locations = emptyList(); imageStatuses = emptyMap(); imageApprovals.clear()
        editPrice = ""; editQuantity = ""; editQuality = ""
        loadingChannels = emptySet(); failedRead = null; readMessage = null; mutationMessage = null; validationMessage = null
        screen = ClientMarketScreen.PUBLIC
    }

    fun leave() {
        if (localWriting && activeMutation != null) markUnknown()
        generation++
        pending = null
        reads.values.toList().forEach(Job::cancel); reads.clear()
        write?.cancel(); write = null; activeMutation = null; activeTicket = null; localWriting = false; loadingChannels = emptySet()
    }
    fun close() { leave(); unregister?.invoke(); unregister = null }

    fun showPublic() { if (!writing) { pending = null; screen = ClientMarketScreen.PUBLIC } }
    fun showOwn(): Job? {
        if (!requireLogin() || writing) return null
        pending = null; screen = ClientMarketScreen.OWN
        return if (ownRequest == null) refreshOwn() else null
    }
    fun startCreate() {
        if (!requireLogin() || writing) return
        pending = null; screen = ClientMarketScreen.CREATE
        if (locations.isEmpty()) loadLocations()
    }
    fun openOrder(order: ClientMarketOrder) {
        if (writing) return
        detailReturn = if (screen == ClientMarketScreen.OWN) ClientMarketScreen.OWN else ClientMarketScreen.PUBLIC
        selectedOrder = order; pending = null; screen = ClientMarketScreen.DETAIL
    }
    fun openDetail(order: ClientMarketOrder): Job? { openOrder(order); return requestDetail(order.orderNumber) }
    fun backFromDetail() { if (!writing) { pending = null; screen = detailReturn } }
    fun startEdit(order: ClientMarketOrder) {
        if (!requireLogin() || !owns(order) || writing) { validationMessage = "只能编辑自己的挂单"; return }
        selectedOrder = order; editPrice = order.unitPrice; editQuantity = order.remainingQuantity.toString()
        editQuality = ""; editExpiry = ClientMarketExpiry.SEVEN_DAYS; pending = null; screen = ClientMarketScreen.EDIT
    }

    fun searchPublic(): Job? = listPage(ReadTarget.ListPage(false, ClientMarketListRequest(publicType, 1, 10, keyword.trim()), false))
    fun loadMorePublic(): Job? = publicRequest?.takeIf { publicOrders.size < publicTotal }
        ?.let { listPage(ReadTarget.ListPage(false, it.copy(page = publicPage + 1), true)) }
    fun refreshOwn(): Job? = if (!requireLogin()) null else
        listPage(ReadTarget.ListPage(true, ClientMarketListRequest(ownType, 1, 20), false))
    fun loadMoreOwn(): Job? = ownRequest?.takeIf { ownOrders.size < ownTotal }
        ?.let { listPage(ReadTarget.ListPage(true, it.copy(page = ownPage + 1), true)) }
    private fun listPage(target: ReadTarget.ListPage): Job? {
        val verification = if (target.own && !target.append && unknownResult && !writing && unknownImageItemId == null) writeSlot?.ticket else null
        return read(
            if (target.own) "own" else "public", target, target.own,
            { api, account -> if (target.own) api.ownOrders(account, target.request) else api.page(account, target.request) },
        ) { page ->
            require(page.total >= 0 && page.items.all { it.orderNumber.isNotBlank() })
            val old = if (target.own) ownOrders else publicOrders
            val next = ((if (target.append) old else emptyList()) + page.items).distinctBy { it.orderNumber }
                .map { it.copy(items = it.items.toList()) }
            require(!(target.append && next.size == old.size && next.size < page.total))
            require(!(page.items.isEmpty() && !target.append && page.total > 0))
            if (target.own) {
                ownOrders = next; ownPage = target.request.page; ownTotal = page.total; ownRequest = target.request
                if (verification != null && unknownResult && !writing && writeSlot?.ticket === verification) reconciledTicket = verification
            } else {
                publicOrders = next; publicPage = target.request.page; publicTotal = page.total; publicRequest = target.request
            }
        }
    }
    private fun requestDetail(number: String) = read("detail", ReadTarget.Detail(number), false,
        { api, account -> api.detail(account, number) }) { order ->
        require(order.orderNumber == number)
        selectedOrder = order.copy(items = order.items.toList())
    }
    fun searchItems(): Job? {
        val text = itemKeyword.trim()
        if (text.isEmpty()) { validationMessage = "请输入物品名称"; return null }
        return read("items", ReadTarget.Items(text), true, { api, account -> api.searchItems(account, text) }) {
            require(it.all { item -> item.id > 0 })
            itemResults = it.distinctBy(ClientMarketItem::id).take(10)
        }
    }
    fun loadLocations(): Job? = read("locations", ReadTarget.Locations, true, { api, account -> api.locations(account) }) {
        require(it.all { location -> location.id > 0 } && it.map(ClientMarketLocation::id).distinct().size == it.size)
        locations = it.toList()
    }
    fun refreshImageStatus(itemId: Long): Job? {
        val verification = if (unknownResult && !writing && unknownImageItemId == itemId) writeSlot?.ticket else null
        val channel = "image:$itemId"
        val approval = ClientMarketImageApproval((readIds[channel] ?: 0) + 1, ClientMarketLedger.imageRevision(service, marketAccountKey(session), itemId))
        imageStatuses = imageStatuses - itemId
        imageApprovals.remove(itemId)
        return read(channel, ReadTarget.ImageStatus(itemId), true,
            { api, account -> api.imageStatus(account, itemId) }) {
            require(it == null || it.itemId == itemId)
            require(approval.uploadRevision == ClientMarketLedger.imageRevision(service, marketAccountKey(session), itemId))
            imageStatuses = imageStatuses + (itemId to it)
            imageApprovals[itemId] = approval
            if (verification != null && unknownResult && !writing && writeSlot?.ticket === verification) reconciledTicket = verification
        }
    }
    fun hasCurrentImageStatus(itemId: Long): Boolean = !loading("image:$itemId") && imageStatuses.containsKey(itemId) &&
        imageApprovals[itemId]?.let { it.readId == readIds["image:$itemId"] && it.uploadRevision == ClientMarketLedger.imageRevision(service, marketAccountKey(session), itemId) } == true
    fun canUploadImage(itemId: Long): Boolean = available && signedIn && !writing && !unknownResult &&
        draft.items.any { it.item.id == itemId } && hasCurrentImageStatus(itemId) && imageStatuses[itemId]?.status != 0
    fun addItem(item: ClientMarketItem) {
        if (writing) return
        if (draft.items.any { it.item.id == item.id }) { validationMessage = "已添加该物品"; return }
        draft = draft.copy(items = draft.items + ClientMarketItemDraft(item))
        refreshImageStatus(item.id)
    }
    fun changeItem(index: Int, item: ClientMarketItemDraft) { if (!writing && index in draft.items.indices) draft = draft.copy(items = draft.items.toMutableList().also { it[index] = item }) }
    fun removeItem(index: Int) { if (!writing) draft = draft.copy(items = draft.items.filterIndexed { i, _ -> i != index }) }

    fun retryRead(): Job? = when (val target = failedRead) {
        is ReadTarget.ListPage -> listPage(target)
        is ReadTarget.Detail -> requestDetail(target.number)
        is ReadTarget.Items -> read("items", target, true, { api, account -> api.searchItems(account, target.keyword) }) { itemResults = it.distinctBy(ClientMarketItem::id).take(10) }
        ReadTarget.Locations -> loadLocations()
        is ReadTarget.ImageStatus -> refreshImageStatus(target.itemId)
        null -> null
    }

    private fun <T> read(
        channel: String, target: ReadTarget, authenticated: Boolean,
        fetch: suspend (ClientMarketService, ScmClientSession?) -> ClientMarketResult<T>, publish: (T) -> Unit,
    ): Job? {
        val api = service?.takeIf { it.available && ClientBusinessOwners.isAllowed(it, session) }
            ?: run { readMessage = "当前市场服务或会话不可用"; return null }
        if (authenticated && !requireLogin()) return null
        reads[channel]?.cancel()
        val requestId = (readIds[channel] ?: 0) + 1
        readIds[channel] = requestId
        val epoch = generation
        val account = session
        fun current() = epoch == generation && readIds[channel] == requestId && ClientBusinessOwners.isAllowed(api, account)
        loadingChannels = loadingChannels + channel
        val work = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val response = fetch(api, account)
                currentCoroutineContext().ensureActive()
                if (!current()) return@launch
                when (response) {
                    is ClientMarketResult.Success -> {
                        try { publish(response.value); failedRead = null; readMessage = null }
                        catch (_: IllegalArgumentException) { failedRead = target; readMessage = marketFailureMessage(ClientMarketFailure.INVALID_RESPONSE) }
                    }
                    is ClientMarketResult.Failure -> { failedRead = target; readMessage = marketFailureMessage(response.reason) }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (current()) { failedRead = target; readMessage = marketFailureMessage(ClientMarketFailure.UNAVAILABLE) } }
            finally { if (current()) { loadingChannels = loadingChannels - channel; reads.remove(channel) } }
        }
        reads[channel] = work
        work.start()
        return work
    }

    fun preparePublish(): Boolean {
        val validation = ClientMarketRules.validatePublish(draft)
        val value = validation.value ?: run { validationMessage = validation.errors.joinToString("；"); return false }
        if (!ClientMarketRules.isLeaf(value.locationId, locations)) { validationMessage = "请选择有效的交易地点"; return false }
        return prepare(ClientMarketMutation.Create(value))
    }
    fun prepareEdit(): Boolean {
        val order = selectedOrder ?: return false
        val qualityText = editQuality.trim()
        val quality = qualityText.takeIf(String::isNotEmpty)?.toIntOrNull()
        if (qualityText.isNotEmpty() && quality == null) { validationMessage = "请输入有效品质"; return false }
        val count = editQuantity.trim().toIntOrNull() ?: run { validationMessage = "请输入有效数量"; return false }
        return prepare(ClientMarketMutation.Update(order.orderNumber, editPrice.trim(), count, order.visibility, editExpiry, quality))
    }
    fun prepare(mutation: ClientMarketMutation): Boolean {
        if (!available || !requireLogin() || writing || unknownResult) {
            if (unknownResult) validationMessage = "上次操作结果未确认，请先刷新并核对我的挂单"
            return false
        }
        val errors = ClientMarketRules.validateMutation(mutation)
        if (errors.isNotEmpty()) { validationMessage = errors.joinToString("；"); return false }
        val number = when (mutation) {
            is ClientMarketMutation.Update -> mutation.orderNumber
            is ClientMarketMutation.SetStatus -> mutation.orderNumber
            is ClientMarketMutation.QuantityAdd -> mutation.orderNumber
            is ClientMarketMutation.Delete -> mutation.orderNumber
            else -> null
        }
        if (number != null && ownOrders.none { it.orderNumber == number } && selectedOrder?.takeIf { it.orderNumber == number }?.let(::owns) != true) {
            validationMessage = "只能操作自己的挂单"; return false
        }
        if (mutation is ClientMarketMutation.Upload) {
            if (!canUploadImage(mutation.itemId) || mutation.image.mimeType !in service!!.allowedImageMimeTypes) {
                validationMessage = "请先确认物品图片审核状态，审核中不可重复上传"; return false
            }
        }
        if (mutation is ClientMarketMutation.Create && !ClientMarketRules.isLeaf(mutation.value.locationId, locations)) {
            validationMessage = "请选择有效的交易地点"; return false
        }
        val frozen = when (mutation) {
            is ClientMarketMutation.Create -> mutation.copy(value = mutation.value.copy(items = mutation.value.items.toList()))
            is ClientMarketMutation.Upload -> mutation.copy(image = mutation.image.copy(bytes = mutation.image.bytes.copyOf(), fileName = marketImageFileName(mutation.image)))
            else -> mutation
        }
        if (marketAccountKey(session) == null) { validationMessage = "请重新登录以确认SCM账号身份"; return false }
        pending = ClientMarketReview(frozen, generation, writeSlot?.revision ?: 0, (mutation as? ClientMarketMutation.Upload)?.let { imageApprovals[it.itemId] })
        validationMessage = null
        return true
    }
    fun cancelPreview() { pending = null }
    fun confirm(review: ClientMarketReview): Job? {
        val api = service?.takeIf { it.available && ClientBusinessOwners.isAllowed(it, session) } ?: return null
        if (pending !== review || review.generation != generation || !signedIn || writing || unknownResult) return null
        val upload = review.mutation as? ClientMarketMutation.Upload
        if (upload != null && (!canUploadImage(upload.itemId) || review.imageApproval != imageApprovals[upload.itemId])) {
            pending = null; validationMessage = "图片审核状态已变化，请刷新核对并重新准备上传"; return null
        }
        val accountKey = marketAccountKey(session) ?: return null
        val ticket = ClientMarketLedger.claim(api, accountKey, review.ledgerRevision, (review.mutation as? ClientMarketMutation.Upload)?.itemId)
            ?: run { pending = null; validationMessage = "挂单操作状态已变化，请重新核对并准备操作"; return null }
        val account = session
        val epoch = generation
        pending = null; localWriting = true; activeMutation = review.mutation; activeTicket = ticket; validationMessage = null
        val work = scope.launch(start = CoroutineStart.LAZY) {
            try {
                currentCoroutineContext().ensureActive()
                if (epoch != generation || !ClientBusinessOwners.isAllowed(api, account)) { ClientMarketLedger.unknown(ticket); return@launch }
                val result = api.mutate(account, review.mutation)
                currentCoroutineContext().ensureActive()
                if (epoch != generation || !ClientBusinessOwners.isAllowed(api, account)) { ClientMarketLedger.unknown(ticket); return@launch }
                when (result) {
                    is ClientMarketResult.Success -> {
                        ClientMarketLedger.known(ticket)
                        mutationMessage = result.value.orderNumber?.takeIf(String::isNotBlank)?.let { "操作成功 · 挂单 $it" } ?: "操作成功，请刷新我的挂单查看"
                        if (review.mutation is ClientMarketMutation.Create) draft = ClientMarketPublishDraft()
                        if (review.mutation is ClientMarketMutation.Upload) refreshImageStatus(review.mutation.itemId)
                    }
                    is ClientMarketResult.Failure -> if (result.reason == ClientMarketFailure.UNKNOWN_RESULT) markUnknown() else {
                        ClientMarketLedger.known(ticket)
                        mutationMessage = marketFailureMessage(result.reason)
                    }
                }
                if (epoch == generation && ClientBusinessOwners.isAllowed(api, account)) runCatching { onWriteResult(result) }
            } catch (cancelled: CancellationException) {
                if (epoch == generation && ClientBusinessOwners.isAllowed(api, account)) { markUnknown(); runCatching { onWriteResult(ClientMarketResult.Failure(ClientMarketFailure.UNKNOWN_RESULT)) } }
                throw cancelled
            }
            catch (_: Exception) { if (epoch == generation && ClientBusinessOwners.isAllowed(api, account)) { markUnknown(); runCatching { onWriteResult(ClientMarketResult.Failure(ClientMarketFailure.UNKNOWN_RESULT)) } } }
            finally { if (epoch == generation) { localWriting = false; activeMutation = null; activeTicket = null; write = null } }
        }
        // A cancelled owner can finish before NonCancellable provider I/O does. Only the actual
        // job completion releases the physical guard; leaving merely marks its result unknown.
        work.invokeOnCompletion { ClientMarketLedger.finished(ticket) }
        write = work; work.start()
        return work
    }
    private fun markUnknown() {
        activeTicket?.let(ClientMarketLedger::unknown)
        reconciledTicket = null
        mutationMessage = unknownPrompt
    }
    fun acknowledgeUnknown(): Boolean {
        if (!unknownResult || !reconciledRead || !signedIn) return false
        val ticket = reconciledTicket ?: return false
        val cleared = ClientMarketLedger.acknowledge(ticket)
        if (cleared) { reconciledTicket = null; mutationMessage = "已核对结果；再次操作仍需重新确认" }
        return cleared
    }
    fun refreshUnknown(): Job? = unknownImageItemId?.let(::refreshImageStatus) ?: run {
        if (!requireLogin()) return null
        ownType = null; screen = ClientMarketScreen.OWN
        refreshOwn()
    }
    private fun requireLogin(): Boolean = signedIn.also { if (!it) validationMessage = "请先登录SCM账号" }
    suspend fun media(url: String, expectedGeneration: Long): ByteArray {
        val api = service?.takeIf { it.available && ClientBusinessOwners.isAllowed(it, session) } ?: error("图片来源不可用")
        val account = session
        if (expectedGeneration != generation) throw CancellationException("Market media entry changed")
        return when (val result = api.media(account, url)) {
            is ClientMarketResult.Success -> { currentCoroutineContext().ensureActive(); if (expectedGeneration != generation || !ClientBusinessOwners.isAllowed(api, account)) throw CancellationException("Market media entry changed"); result.value }
            is ClientMarketResult.Failure -> error("图片暂不可用")
        }
    }
}

internal fun marketFailureMessage(failure: ClientMarketFailure): String = when (failure) {
    ClientMarketFailure.UNAVAILABLE -> "市场服务暂不可用，请稍后重试"
    ClientMarketFailure.AUTH_REQUIRED -> "请先登录SCM账号"
    ClientMarketFailure.NOT_FOUND -> "该挂单或物品已不可用"
    ClientMarketFailure.REJECTED -> "服务拒绝了本次操作，请刷新资料后核对"
    ClientMarketFailure.INVALID_RESPONSE -> "市场响应不完整，已保留此前数据"
    ClientMarketFailure.UNKNOWN_RESULT -> "操作结果未确认，请先刷新我的挂单核对"
}

private fun marketImageFileName(image: ClientMarketImage): String {
    val base = image.fileName.substringBeforeLast('.', image.fileName).take(24).ifBlank { "item-image" }
    val suffix = when (image.mimeType) { "image/png" -> ".png"; "image/webp" -> ".webp"; else -> ".jpg" }
    return base + suffix
}
