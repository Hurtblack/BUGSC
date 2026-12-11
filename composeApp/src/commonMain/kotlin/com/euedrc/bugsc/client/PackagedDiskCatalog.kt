@file:OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)
package com.euedrc.bugsc.client

import com.euedrc.bugsc.blueprint.*
import com.euedrc.bugsc.shipfit.*
import kotlinx.serialization.encodeToString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import scmobiglas.composeapp.generated.resources.Res

internal expect fun catalogDatabasePath(): String

internal class PackagedDiskCatalog(
    path: String, manifestText: String, private val source: suspend (String) -> String,
) {
    private val manifest = parseManifest(manifestText)
    @kotlin.concurrent.Volatile
    private var blueprintVersion = BlueprintVersion(
        (manifest["gameVersion"] as? JsonPrimitive)?.contentOrNull,
        (manifest["dataVersion"] as? JsonPrimitive)?.intOrNull,
    )
    val gameVersion get() = blueprintVersion.game
    val dataVersion get() = blueprintVersion.data
    private val disk = CatalogDiskIndex(path)
    private fun signature(domain: String): String? {
        val primitive = (manifest["signatures"] as? JsonObject)?.get(domain) as? JsonPrimitive ?: return null
        if (!primitive.isString) return null
        val parts = primitive.content.split(':')
        val sourceCount = sourceCounts.getValue(domain)
        if (parts.size != sourceCount + 1) return null
        val version = parts.first().toIntOrNull() ?: return null
        if (version <= 0 || version.toString() != parts.first()) return null
        val validated = primitive.content.takeIf { parts.drop(1).all(digest::matches) } ?: return null
        // Derived formats evolve independently; public source fingerprint validation stays strict.
        return when (domain) {
            "blueprints" -> "$validated:recipe-material-labels-v1"
            "missions" -> "$validated:mission-list-terms-v2"
            "ships" -> "$validated:image-source-v1"
            else -> validated
        }
    }
    private suspend fun blueprintRows() = CatalogPayloads.blueprints(
        source("blueprint/sccraft_blueprints.json"), source("blueprint/scm_translations.json"),
        source("blueprint/item_base_stats.json"), source("blueprint/scm_blueprint_missions.json"),
    ) { blueprintVersion = it }
    private suspend fun missionRows() = CatalogPayloads.missions(source("blueprint/scmdb_missions.json"), source("blueprint/scm_blueprint_missions.json"), source("blueprint/scm_translations.json"))

    suspend fun blueprints(): List<BlueprintSummary> = withContext(Dispatchers.Default) {
        disk.summaries("blueprints", signature("blueprints"), { Json.decodeFromString<BlueprintSummary>(it) }, ::blueprintRows)
    }
    suspend fun blueprint(name: String): IndexedBlueprint? = withContext(Dispatchers.Default) {
        disk.detail("blueprints", signature("blueprints"), name, { Json.decodeFromString<IndexedBlueprint>(it) }, ::blueprintRows)
    }
    suspend fun missions(): List<MissionSummary> = withContext(Dispatchers.Default) {
        disk.summaries("missions", signature("missions"), { Json.decodeFromString<MissionSummary>(it) }, ::missionRows)
    }
    suspend fun relatedMissions(guids: List<String>): List<MissionSummary> = withContext(Dispatchers.Default) {
        disk.summariesByKey("missions", signature("missions"), guids, { Json.decodeFromString<MissionSummary>(it) }, ::missionRows)
    }
    suspend fun availableBlueprints(names: List<String>): Set<String> = withContext(Dispatchers.Default) {
        disk.existingKeys("blueprints", signature("blueprints"), names, ::blueprintRows)
    }
    suspend fun mission(guid: String): RewardMission? = missionWithLabels(guid)?.mission
    suspend fun missionWithLabels(guid: String): IndexedMission? = withContext(Dispatchers.Default) {
        disk.detail("missions", signature("missions"), guid, { Json.decodeFromString<IndexedMission>(it) }, ::missionRows)
    }
    private suspend fun shipImporter(paths: List<String>, optionalFailure: (Exception) -> Unit): ShipCatalogImporter {
        val inputs = paths.associateWith { path ->
            try {
                Result.success(source(path))
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                Result.failure(failure)
            }
        }
        return ShipCatalogImporter({ inputs.getValue(it).getOrThrow() }, validateCatalogRoots = true, optionalFailure = optionalFailure)
    }
    private suspend fun shipRows(): List<CatalogIndexRow> {
        var degraded = false
        val importer = shipImporter(listOf("shipfit/erkul_ship_slots_live.json", "shipfit/uex_shipfit_dataset.json",
            "shipfit/zh_aliases.json", "shipfit/ship_hardpoints.json", "shipfit/rsi_ship_prices.json")) { degraded = true }
        val rows = importer.ships().map { ship ->
            val header = Json.encodeToString(ship.copy(slots = emptyList()))
            CatalogIndexRow(ship.id, header, "", ship.slots.map { Json.encodeToString(it) })
        }
        if (degraded) throw UnpublishedCatalog(rows)
        return rows
    }
    private suspend fun componentRows(): List<CatalogIndexRow> {
        var degraded = false
        val importer = shipImporter(listOf("shipfit/uex_shipfit_dataset.json", "shipfit/zh_aliases.json", "shipfit/component_power.json",
            "blueprint/scm_translations.json", "blueprint/sccraft_blueprints.json")) { degraded = true }
        val rows = importer.components().map { CatalogIndexRow(it.id, Json.encodeToString(it), "") }
        if (degraded) throw UnpublishedCatalog(rows)
        return rows
    }
    suspend fun ships(): List<ShipCard> = withContext(Dispatchers.Default) {
        disk.summaries("ships", signature("ships"), { Json.decodeFromString<ShipCard>(it) }, ::shipRows)
    }
    suspend fun ship(id: String): ShipCard? = withContext(Dispatchers.Default) {
        disk.ship(id, signature("ships"), { header, slots ->
            Json.decodeFromString<ShipCard>(header).copy(slots = slots.map { Json.decodeFromString<ShipSlot>(it) })
        }, ::shipRows)
    }
    suspend fun components(): List<FitComponent> = withContext(Dispatchers.Default) {
        disk.summaries("components", signature("components"), { Json.decodeFromString<FitComponent>(it) }, ::componentRows)
    }
    suspend fun prepareShips() = disk.prepare("ships", signature("ships"), ::shipRows)
    suspend fun prepareComponents() = disk.prepare("components", signature("components"), ::componentRows)

    suspend fun prepareBlueprints() = disk.prepare("blueprints", signature("blueprints"), ::blueprintRows)
    suspend fun prepareMissions() = disk.prepare("missions", signature("missions"), ::missionRows)
    companion object {
        // Arity and order follow the generated fingerprints for these public source domains.
        private val sourceCounts = mapOf("blueprints" to 4, "missions" to 3, "ships" to 5, "components" to 5)
        private val digest = Regex("[0-9a-fA-F]{64}")

        private fun parseManifest(text: String): JsonObject =
            try {
                Json.parseToJsonElement(text) as? JsonObject ?: JsonObject(emptyMap())
            } catch (_: kotlinx.serialization.SerializationException) {
                JsonObject(emptyMap())
            }

        suspend fun open() = withContext(Dispatchers.Default) {
            suspend fun read(path: String) = Res.readBytes("files/$path").decodeToString()
            val manifest = try {
                read("catalog-manifest.json")
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                "{}"
            }
            PackagedDiskCatalog(catalogDatabasePath(), manifest, ::read)
        }
    }
}
