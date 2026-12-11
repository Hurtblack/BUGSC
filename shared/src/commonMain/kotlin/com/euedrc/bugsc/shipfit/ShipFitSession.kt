package com.euedrc.bugsc.shipfit

import kotlinx.coroutines.CancellationException

/** A mismatch returns false. An I/O failure throws and leaves the previous record intact. */
interface ShipFitStore {
    fun read(ship: String): String?
    fun conditionalReplace(ship: String, expectedRaw: String?, nextRaw: String?): Boolean
}

data class ShipFitImportPreview(
    val payload: ShipFitPayload,
    val unknownSlotKeys: Set<String>,
    val unknownComponentIds: Set<String>,
    val incompatibleSlotKeys: Set<String>,
    val rejection: String?,
    val replacingDamaged: Boolean,
    internal val draftRevision: Long,
    internal val expectedRaw: String?,
) {
    val canApply get() = rejection == null
    fun headerLines(): List<String> = buildList {
        add("目标飞船：${payload.ship}")
        add("槽位数量：${payload.slots.size}")
        if (replacingDamaged) add("将覆盖无法恢复的旧存档")
        if (unknownSlotKeys.isNotEmpty()) add("未知槽位（保留）：${unknownSlotKeys.joinToString()}")
        if (unknownComponentIds.isNotEmpty()) add("不可用组件（保留 ID）：${unknownComponentIds.joinToString()}")
        if (incompatibleSlotKeys.isNotEmpty()) add("组件不兼容（保留）：${incompatibleSlotKeys.joinToString()}")
        rejection?.let(::add)
    }
    fun slotTable(): String = payload.slots.entries.joinToString("\n") { (key, id) -> "$key = $id" }
    fun description(): String = (headerLines() + listOfNotNull(slotTable().takeIf(String::isNotEmpty))).joinToString("\n")
}

/** The page serializes its actions. Storage calls run off the UI thread, copying uses the platform UI thread. */
class ShipFitSession(
    val ship: String,
    private val template: Map<String, String>,
    private val slots: List<ShipSlot>,
    private val components: Map<String, FitComponent>,
    private val locked: Set<String>,
    private val store: ShipFitStore,
) {
    var draft: Map<String, String> = emptyMap()
        private set
    var savedRaw: String? = null
        private set
    private var savedSlots: Map<String, String>? = null
    private var readable = false
    private var revision = 0L
    var preview: ShipFitImportPreview? = null
        private set
    var message = ""
        private set
    val canRestore get() = !readable || savedRaw != null
    val isDraftSaved get() = readable && savedSlots == draft
    val requiresReplacementConfirmation get() = readable && savedRaw != null && savedSlots == null

    fun restore(): Boolean {
        cancelImport()
        val raw = try { store.read(ship) }
        catch (e: Exception) {
            e.propagateCancellation()
            readable = false
            return fail("读取配装存档失败，请重试恢复")
        }
        readable = true
        savedRaw = raw
        savedSlots = raw?.let(::slotsForCurrentShip)
        if (requiresReplacementConfirmation) return fail("旧配装存档无法恢复，原记录已保留，可重试恢复或明确覆盖")
        edit(savedSlots ?: template)
        message = if (raw == null) "当前配装尚未保存" else "已恢复已保存配装"
        return true
    }

    /** Reopening an active editor verifies its baseline without replacing the user's draft or save result. */
    fun checkBaseline() {
        val observed = try { store.read(ship) }
        catch (e: Exception) {
            e.propagateCancellation()
            cancelImport()
            readable = false
            fail("读取配装存档失败，请重试恢复")
            return
        }
        val activeChanged = observed != savedRaw
        if (activeChanged) readable = false
        val pending = preview
        if (pending != null && observed != pending.expectedRaw) {
            cancelImport()
            fail("存档已变化，已保留当前草稿，请重新预览配船码")
        } else if (pending == null && activeChanged) {
            fail("存档已变化，已保留当前草稿，请重新恢复或预览导入")
        }
    }

    /** Restore the in-session draft after navigation; a concurrently replaced record needs an explicit reload. */
    fun resumeDraft(previous: Map<String, String>, previousRaw: String?) {
        val changed = savedRaw != previousRaw
        setDraft(previous)
        if (!readable) {
            savedRaw = previousRaw
            savedSlots = null
        } else if (changed) {
            readable = false
            savedRaw = previousRaw
            savedSlots = null
            message = "存档已变化，已保留当前草稿，请重新恢复或预览导入"
        } else if (!requiresReplacementConfirmation && !isDraftSaved) message = "当前配装尚未保存"
    }

    fun edit(next: Map<String, String>) {
        if (next == draft) return
        setDraft(next)
        if (readable && !requiresReplacementConfirmation)
            message = if (isDraftSaved) "当前配装与存档一致" else "当前配装尚未保存"
    }

    private fun setDraft(next: Map<String, String>) {
        if (next == draft) return
        revision++
        cancelImport()
        draft = next.toMap()
    }

    fun save(replaceDamaged: Boolean = false): Boolean {
        if (!readable) return fail("请先重试恢复配装存档，当前草稿尚未保存")
        if (requiresReplacementConfirmation && !replaceDamaged) return fail("旧存档无法恢复，请确认覆盖；当前草稿尚未保存")
        val raw = encodeDraft(draft) ?: return false
        if (!replace(savedRaw, raw)) return false
        publish(raw, draft)
        message = "配装已保存"
        return true
    }

    /** Invoked only after the user explicitly confirms deletion. */
    fun clearSaved(): Boolean {
        if (!readable) return fail("无法确认当前存档，请先重试恢复")
        if (!replace(savedRaw, null)) return false
        publish(null, null)
        message = "已清除已保存配装"
        return true
    }

    fun prepareImport(raw: String): ShipFitImportPreview? {
        cancelImport()
        val decoded = ShipFitCodec.decode(raw)
        if (decoded is DecodeResult.Error) {
            fail("解析失败 [${decoded.code}] ${decoded.message}")
            return null
        }
        val payload = (decoded as DecodeResult.Success).payload
        val target = payload.slots
        val effective = ShipLoadoutRules.effectiveSlots(slots, target, components).mapTo(mutableSetOf()) { it.key }
        val installedLocks = locked.intersect(draft.keys)
        // Flattened online base slots can still list a child after its head no longer provides the port.
        val removesLockedPort = installedLocks.isNotEmpty() && draft.any { (parent, before) ->
            before != target[parent] && ShipLoadoutRules.removedModules(parent, components[before], components[target[parent]])
                .any(installedLocks::contains)
        }
        val rejected = when {
            payload.ship != ship -> "请选择目标飞船后再导入"
            removesLockedPort || installedLocks.any { draft[it] != target[it] } ->
                "导入将更改或移除锁定组件，无法应用"
            else -> null
        }
        val expected = try { store.read(ship) }
        catch (e: Exception) {
            e.propagateCancellation()
            readable = false
            fail("读取配装存档失败，请重试预览")
            return null
        }
        val incompatible = ShipLoadoutRules.installedSummary(slots, target, components)
            .filter { it.slotKey in effective && it.available && !it.compatible }.mapTo(mutableSetOf()) { it.slotKey }
        return ShipFitImportPreview(payload, target.keys - effective, target.values.filterNot(components::containsKey).toSet(),
            incompatible, rejected, expected != null && slotsForCurrentShip(expected) == null, revision, expected)
            .also { preview = it; message = "配船码预览" }
    }

    fun cancelImport() { preview = null }

    fun confirmImport(): Boolean {
        val candidate = preview ?: return fail("请重新预览配船码")
        if (candidate.draftRevision != revision || !candidate.canApply) return fail(candidate.rejection ?: "草稿已变化，请重新预览")
        val next = candidate.payload.slots
        val raw = encodeDraft(next) ?: return false
        if (!replace(candidate.expectedRaw, raw)) return false
        publish(raw, next)
        edit(next)
        message = "导入配装已保存"
        return true
    }

    fun exportDraft(): String? = encodeDraft(draft)

    fun copyDraft(copy: (String) -> Boolean): Boolean {
        val raw = exportDraft() ?: return false
        val copied = try { copy(raw) } catch (e: Exception) { e.propagateCancellation(); false }
        message = if (copied) "配船码已复制" else "复制失败，请重试"
        return copied
    }

    private fun slotsForCurrentShip(raw: String) =
        (ShipFitCodec.decode(raw) as? DecodeResult.Success)?.payload?.takeIf { it.ship == ship }?.slots

    private fun encodeDraft(value: Map<String, String>) = try { ShipFitCodec.encode(ShipFitPayload(ship, value)) }
    catch (_: IllegalArgumentException) { fail("配装内容超出分享码范围"); null }

    private fun replace(expected: String?, next: String?): Boolean {
        val replaced = try { store.conditionalReplace(ship, expected, next) }
        catch (e: Exception) {
            e.propagateCancellation()
            return fail("配装保存失败，草稿和旧存档已保留，请重试")
        }
        if (!replaced) {
            cancelImport()
            readable = false
            return fail("存档已变化，当前操作未保存，请重新恢复或预览导入")
        }
        return true
    }

    private fun publish(raw: String?, value: Map<String, String>?) {
        cancelImport()
        readable = true
        savedRaw = raw
        savedSlots = value
    }

    private fun fail(reason: String): Boolean { message = reason; return false }
    private fun Exception.propagateCancellation() { if (this is CancellationException) throw this }
}
