package com.euedrc.bugsc.client

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.euedrc.bugsc.scm.ScmClientSession
import kotlinx.coroutines.flow.MutableStateFlow

internal data class ClientMarketAccountKey(val userId: Long, val email: String)
internal fun marketAccountKey(session: ScmClientSession?): ClientMarketAccountKey? = session?.takeIf { it.isLoggedIn }?.let {
    if (it.userId > 0) ClientMarketAccountKey(it.userId, "")
    else it.email.trim().takeIf(String::isNotEmpty)?.let { email -> ClientMarketAccountKey(0, email.lowercase()) }
}

internal enum class ClientMarketWritePhase { CLEAR, IN_FLIGHT, UNKNOWN }
internal class ClientMarketWriteTicket(
    val service: ClientMarketService,
    val account: ClientMarketAccountKey,
    val imageItemId: Long?,
)
internal data class ClientMarketWriteSlot(
    val service: ClientMarketService,
    val account: ClientMarketAccountKey,
    val revision: Long,
    val phase: ClientMarketWritePhase,
    val ticket: ClientMarketWriteTicket?,
    val physicalInFlight: Boolean,
    val imageRevisions: Map<Long, Long>,
)

/** Process-only mutation guard. It retains no passwords, tokens, image bytes or transport details. */
internal object ClientMarketLedger {
    private val slots = MutableStateFlow<List<ClientMarketWriteSlot>>(emptyList())
    private var repaint by mutableStateOf(0L)
    fun current(service: ClientMarketService?, account: ClientMarketAccountKey?): ClientMarketWriteSlot? {
        // Subscribe Compose readers to completed CAS changes without starting host-lifetime collectors.
        @Suppress("UNUSED_VARIABLE") val observation = repaint
        return slots.value.firstOrNull { it.service === service && it.account == account }
    }
    fun claim(service: ClientMarketService, account: ClientMarketAccountKey, expectedRevision: Long, imageItemId: Long?): ClientMarketWriteTicket? {
        while (true) {
            val before = slots.value
            val existing = before.firstOrNull { it.service === service && it.account == account }
            if ((existing?.revision ?: 0) != expectedRevision || (existing != null && (existing.phase != ClientMarketWritePhase.CLEAR || existing.physicalInFlight))) return null
            val ticket = ClientMarketWriteTicket(service, account, imageItemId)
            val images = existing?.imageRevisions.orEmpty().let { previous ->
                if (imageItemId == null) previous else previous + (imageItemId to ((previous[imageItemId] ?: 0L) + 1))
            }
            val next = ClientMarketWriteSlot(service, account, expectedRevision + 1, ClientMarketWritePhase.IN_FLIGHT, ticket, true, images)
            val after = if (existing == null) before + next else before.map { if (it === existing) next else it }
            if (slots.compareAndSet(before, after)) { repaint++; return ticket }
        }
    }
    fun unknown(ticket: ClientMarketWriteTicket) = change(ticket, ClientMarketWritePhase.UNKNOWN, only = ClientMarketWritePhase.IN_FLIGHT)
    fun known(ticket: ClientMarketWriteTicket) = change(ticket, ClientMarketWritePhase.CLEAR, only = ClientMarketWritePhase.IN_FLIGHT)
    fun acknowledge(ticket: ClientMarketWriteTicket): Boolean = change(ticket, ClientMarketWritePhase.CLEAR, only = ClientMarketWritePhase.UNKNOWN)
    fun imageRevision(service: ClientMarketService?, account: ClientMarketAccountKey?, itemId: Long): Long = current(service, account)?.imageRevisions?.get(itemId) ?: 0L

    /** Completion, including NonCancellable provider work, is independent of an unknown UI result. */
    fun finished(ticket: ClientMarketWriteTicket) {
        while (true) {
            val before = slots.value
            val existing = before.firstOrNull { it.ticket === ticket } ?: return
            if (!existing.physicalInFlight) return
            val finalPhase = if (existing.phase == ClientMarketWritePhase.IN_FLIGHT) ClientMarketWritePhase.UNKNOWN else existing.phase
            val next = existing.copy(revision = existing.revision + 1, physicalInFlight = false, phase = finalPhase,
                ticket = if (finalPhase == ClientMarketWritePhase.CLEAR) null else ticket)
            if (slots.compareAndSet(before, before.map { if (it === existing) next else it })) { repaint++; return }
        }
    }
    private fun change(ticket: ClientMarketWriteTicket, phase: ClientMarketWritePhase, only: ClientMarketWritePhase): Boolean {
        while (true) {
            val before = slots.value
            val existing = before.firstOrNull { it.ticket === ticket } ?: return false
            if (existing.phase != only) return false
            if (only == ClientMarketWritePhase.UNKNOWN && existing.physicalInFlight) return false
            val next = existing.copy(revision = existing.revision + 1, phase = phase,
                ticket = if (phase == ClientMarketWritePhase.CLEAR && !existing.physicalInFlight) null else ticket)
            if (slots.compareAndSet(before, before.map { if (it === existing) next else it })) { repaint++; return true }
        }
    }
}
