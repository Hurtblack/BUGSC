package com.euedrc.bugsc.client

import androidx.compose.runtime.staticCompositionLocalOf
import com.euedrc.bugsc.shipfit.ShipFitImportPreview
import com.euedrc.bugsc.shipfit.ShipFitSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal val LocalShipFitEditors = staticCompositionLocalOf<ShipFitEditorOwner?> { null }

internal data class ShipFitEditorState(
    val draft: Map<String, String>,
    val savedRaw: String?,
    val saved: Boolean,
    val canRestore: Boolean,
    val damaged: Boolean,
    val preview: ShipFitImportPreview?,
    val message: String,
    val busy: Boolean = false,
)

/** Each application window owns its ship editors. Navigating away only detaches the page observer. */
internal class ShipFitEditorOwner(private val appScope: CoroutineScope) {
    private val editors = mutableMapOf<String, ShipFitEditor>()
    private val directory = Mutex()

    suspend fun open(ship: String, create: () -> ShipFitSession): ShipFitEditor {
        val existing = directory.withLock {
            editors[ship] ?: run {
                // Initial reads belong to the opening page and remain cancellable.
                val session = withContext(Dispatchers.Default) { create() }
                return ShipFitEditor(appScope, session).also { editors[ship] = it }
            }
        }
        existing.checkBaseline()
        return existing
    }
}

internal class ShipFitEditor(private val appScope: CoroutineScope, private val session: ShipFitSession) {
    private val access = Mutex()
    private val updates = MutableStateFlow(snapshot())
    val state: StateFlow<ShipFitEditorState> get() = updates

    private fun snapshot() = ShipFitEditorState(session.draft, session.savedRaw, session.isDraftSaved,
        session.canRestore, session.requiresReplacementConfirmation, session.preview, session.message)

    suspend fun checkBaseline() = access.withLock {
        // Wait behind this ship's writes before checking for changes from another editor or process.
        try { withContext(Dispatchers.Default) { session.checkBaseline() } }
        finally { updates.value = snapshot() }
    }

    fun edit(draft: Map<String, String>) = onUi { session.edit(draft) }
    fun copy(toClipboard: (String) -> Boolean) = onUi { session.copyDraft(toClipboard) }
    fun cancelImport() = onUi { session.cancelImport() }

    private inline fun onUi(action: () -> Unit) {
        if (!access.tryLock()) return
        try { action(); updates.value = snapshot() }
        finally { access.unlock() }
    }

    fun perform(action: (ShipFitSession) -> Unit): Job = appScope.launch(start = CoroutineStart.UNDISPATCHED) {
        if (!access.tryLock()) return@launch
        updates.value = updates.value.copy(busy = true)
        try {
            withContext(Dispatchers.Default) { action(session) }
        } finally {
            updates.value = snapshot()
            access.unlock()
        }
    }
}
