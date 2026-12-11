package com.euedrc.bugsc.shipfit

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.euedrc.bugsc.data.ShipRecord
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class AndroidShipFitting(
    val requestedId: String,
    val record: ShipRecord,
    val ship: ShipCard,
    val components: List<FitComponent>,
    val byId: Map<String, FitComponent>,
    val locked: Set<String>,
    val template: Map<String, String>,
    val session: ShipFitSession,
) {
    companion object {
        suspend fun load(application: Context, id: String): AndroidShipFitting? {
            val record = ShipQueryRepositoryProvider.get(application).findById(id) ?: return null
            val local = ShipFitDataRepository(application).loadComponents()
            val ship = record.toShipCard()
            val components = (local + record.loadout.components.map { it.toFitComponent() }).distinctBy { it.id }
            val byId = components.associateBy { it.id }
            val locked = record.loadout.slots.flattenSlots().filter { it.locked }.mapTo(mutableSetOf()) { it.key }
            val template = record.loadout.defaultComponents.ifEmpty { ShipLoadoutRules.localTemplate(ship.slots, components) }
            val session = ShipFitSession(ship.id, template, ship.slots, byId, locked, AndroidShipFitStore.open(application))
            session.restore()
            return AndroidShipFitting(id, record, ship, components, byId, locked, template, session)
        }
    }
}

/** Configuration changes retain the editor. A new view waits for any previously confirmed write to finish. */
internal class ShipLoadoutViewModel : ViewModel() {
    private val access = Mutex()
    private var fitting: AndroidShipFitting? = null
    var category: String? = null

    suspend fun open(id: String, load: suspend () -> AndroidShipFitting?): AndroidShipFitting? = withContext(Dispatchers.IO) {
        access.withLock {
            fitting?.takeIf { it.requestedId == id } ?: load()?.also {
                category = null
                fitting = it
            }
        }
    }

    fun perform(operation: (ShipFitSession) -> Unit) = viewModelScope.async(start = CoroutineStart.UNDISPATCHED) {
        access.withLock { withContext(Dispatchers.IO) { operation(checkNotNull(fitting).session) } }
    }
}
