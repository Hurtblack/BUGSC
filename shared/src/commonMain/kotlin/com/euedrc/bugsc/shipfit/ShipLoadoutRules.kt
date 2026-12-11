package com.euedrc.bugsc.shipfit

data class InstalledShipComponent(
    val slotKey: String,
    val label: String,
    val componentId: String,
    val name: String,
    val available: Boolean,
    val compatible: Boolean,
    val knownSlot: Boolean = true,
)

/** Pure, shared rules. Reading restored history never normalizes or discards its IDs. */
object ShipLoadoutRules {
    fun componentDisplayName(component: FitComponent): String =
        component.zhName?.trim()?.takeIf(String::isNotBlank)?.let { "$it (${component.name})" } ?: component.name

    private fun compatible(slot: ShipSlot, component: FitComponent): Boolean =
        slot.types.any { ShipFitDisplay.mapErkulTypeToUexType(it) == component.type } &&
            ShipFitDisplay.isSizeCompatible(slot.minSize, slot.maxSize, component.size)

    fun candidates(slot: ShipSlot, components: List<FitComponent>): List<FitComponent> =
        components.filter { compatible(slot, it) }.sortedWith(
            compareBy<FitComponent> { it.zhName?.trim()?.takeIf(String::isNotBlank) ?: it.name }
                .thenBy { it.name.lowercase() },
        )

    /** A compatible local starting point, never a claim about original factory equipment. */
    fun localTemplate(baseSlots: List<ShipSlot>, components: List<FitComponent>): Map<String, String> {
        val byType = components.groupBy { it.type }
        return buildMap {
            baseSlots.filterNot { "/module_" in it.key }.forEach { slot ->
                val best = slot.types.mapNotNull(ShipFitDisplay::mapErkulTypeToUexType).distinct()
                    .flatMap { byType[it].orEmpty().filter { component -> compatible(slot, component) } }
                    .distinctBy { it.id }
                    .sortedWith(compareBy<FitComponent> { it.size ?: 999 }.thenBy { it.name.lowercase() })
                    .firstOrNull()
                if (best != null) put(slot.key, best.id)
            }
        }
    }

    fun miningModuleSlotCount(name: String): Int {
        val key = name.lowercase()
        return when {
            "arbor mhv" in key -> 0
            "arbor mh1" in key -> 1
            "arbor mh2" in key -> 2
            "helix ii" in key -> 3
            "helix i" in key -> 2
            "hofstede-s1" in key -> 1
            "hofstede-s2" in key -> 2
            "impact ii" in key -> 3
            "impact i" in key -> 2
            "klein-s1" in key -> 0
            "klein-s2" in key -> 1
            "lancet mh1" in key -> 1
            "lancet mh2" in key -> 2
            "lawson" in key -> 0
            "pitman" in key -> 2
            "s0 helix" in key -> 0
            "s00 hofstede" in key -> 0
            else -> 0
        }
    }

    fun effectiveSlots(baseSlots: List<ShipSlot>, selected: Map<String, String>, componentsById: Map<String, FitComponent>): List<ShipSlot> =
        buildList {
            baseSlots.forEach { slot ->
                add(slot)
                val component = componentsById[selected[slot.key]]
                moduleKeys(slot.key, component).forEach { key ->
                    add(ShipSlot(key, null, null, listOf("MiningModule")))
                }
            }
        }

    private fun moduleKeys(parentKey: String, component: FitComponent?): List<String> =
        if (component?.type == "mining_laser") List(miningModuleSlotCount(component.name)) { "$parentKey/module_${it + 1}" }
        else emptyList()

    internal fun removedModules(parent: String, before: FitComponent?, after: FitComponent?): List<String> =
        moduleKeys(parent, before) - moduleKeys(parent, after).toSet()

    /** Only an explicit edit may prune newly unavailable children, and only for that parent. */
    fun changeInstallation(
        baseSlots: List<ShipSlot>, selected: Map<String, String>, slotKey: String, componentId: String?,
        componentsById: Map<String, FitComponent>, lockedSlotKeys: Set<String> = emptySet(),
    ): Map<String, String> {
        if (slotKey in lockedSlotKeys || selected[slotKey] == componentId) return selected
        val slot = effectiveSlots(baseSlots, selected, componentsById).firstOrNull { it.key == slotKey } ?: return selected
        if (componentId != null) {
            val component = componentsById[componentId] ?: return selected
            if (!compatible(slot, component)) return selected
        }
        val removedChildren = removedModules(slotKey, componentsById[selected[slotKey]], componentsById[componentId])
        if (removedChildren.any { it in lockedSlotKeys && it in selected }) return selected
        return LinkedHashMap(selected).apply {
            if (componentId == null) remove(slotKey) else put(slotKey, componentId)
            removedChildren.forEach(::remove)
        }
    }

    fun installedSummary(baseSlots: List<ShipSlot>, selected: Map<String, String>, componentsById: Map<String, FitComponent>): List<InstalledShipComponent> {
        val slots = effectiveSlots(baseSlots, selected, componentsById)
        val slotsByKey = slots.associateBy { it.key }
        return selected.map { (key, id) ->
            val slot = slotsByKey[key]
            val component = componentsById[id]
            InstalledShipComponent(key, slot?.let { ShipFitDisplay.slotLabel(it, slots) } ?: key, id,
                component?.let(::componentDisplayName) ?: id, component != null,
                slot != null && component != null && compatible(slot, component), knownSlot = slot != null)
        }
    }
}
