package com.euedrc.bugsc.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import com.euedrc.bugsc.blueprint.DroppedBlueprint
import com.euedrc.bugsc.blueprint.ScCraftIndexEntry
import com.euedrc.bugsc.shipfit.FitComponent
import com.euedrc.bugsc.shipfit.ShipCard
import com.euedrc.bugsc.shipfit.ShipSlot
import org.json.JSONArray
import org.json.JSONObject

@Entity(tableName = "catalog_metadata")
internal data class CatalogMetadataEntity(@PrimaryKey val key: String, val value: String)

@Entity(tableName = "ships")
internal data class ShipEntity(
    @PrimaryKey val id: String,
    val position: Int,
    val name: String,
    val uexId: Int?,
    val imageUrl: String?,
    val backupImageUrl: String?,
    val size: String?,
    val crew: String?,
    val cargo: String?,
    val salePriceCents: Int?,
    val officialUrl: String?,
    val enginePortCount: Int,
    val engineSizeScore: Int,
    val slotPatched: Boolean,
    val zhName: String?,
    val manufacturer: String? = null,
    val sizeClass: Int? = null,
    val length: Double? = null,
    val beam: Double? = null,
    val height: Double? = null,
)

@Entity(tableName = "ship_slots", primaryKeys = ["shipId", "position"])
internal data class ShipSlotEntity(
    val shipId: String,
    val position: Int,
    val key: String,
    val minSize: Int?,
    val maxSize: Int?,
    val typesJson: String,
)

@Entity(tableName = "components")
internal data class ComponentEntity(
    @PrimaryKey val id: String,
    val position: Int,
    val name: String,
    val type: String,
    val size: Int?,
    val zhName: String?,
    val powerValue: Double?,
)

@Entity(tableName = "blueprints")
internal data class BlueprintEntity(
    @PrimaryKey val nameEn: String,
    val position: Int,
    val blueprintId: String,
    val category: String,
    val craftTimeSeconds: Int,
    val missionCount: Int,
    val materialsJson: String,
    val payloadJson: String,
)

internal data class BlueprintIndexRow(
    val nameEn: String,
    val blueprintId: String,
    val category: String,
    val craftTimeSeconds: Int,
    val missionCount: Int,
    val materialsJson: String,
)

@Entity(tableName = "missions")
internal data class MissionEntity(
    @PrimaryKey val guid: String,
    val position: Int,
    val debugName: String?,
    val missionType: String?,
    val missionTypeCn: String?,
    val title: String?,
    val titleCn: String?,
    val factionName: String?,
    val factionNameCn: String?,
    val canBeShared: Boolean?,
    val illegal: Boolean?,
    val onceOnly: Boolean?,
    val isCombat: Boolean,
    val rewardUec: Long?,
    val availableSystemsJson: String,
    val blueprintsJson: String,
    val searchTokens: String,
    val payloadJson: String,
)

internal data class MissionSummaryRow(
    val guid: String,
    val debugName: String?,
    val missionType: String?,
    val missionTypeCn: String?,
    val title: String?,
    val titleCn: String?,
    val factionName: String?,
    val factionNameCn: String?,
    val canBeShared: Boolean?,
    val illegal: Boolean?,
    val onceOnly: Boolean?,
    val isCombat: Boolean,
    val rewardUec: Long?,
    val availableSystemsJson: String,
    val blueprintsJson: String,
    val searchTokens: String,
)

@Entity(tableName = "mission_blueprints", primaryKeys = ["missionGuid", "blueprintName", "position"])
internal data class MissionBlueprintEntity(
    val missionGuid: String,
    val blueprintName: String,
    val position: Int,
    val dropChance: Double?,
)

/** Latest successful online ship detail. Kept separate from the packaged ship catalog. */
@Entity(tableName = "online_ship_records")
internal data class OnlineShipRecordEntity(
    @PrimaryKey val id: String,
    val name: String,
    val nameCn: String?,
    val searchTokens: String,
    val payloadJson: String,
    val savedAt: Long,
    val gameVersion: String?,
)

@Dao
internal interface LocalCatalogDao {
    @Query("SELECT value FROM catalog_metadata WHERE `key` = :key")
    fun metadata(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertMetadata(row: CatalogMetadataEntity)

    @Query("DELETE FROM catalog_metadata WHERE `key` = :key")
    fun deleteMetadata(key: String)

    @Query("SELECT * FROM ships ORDER BY position")
    fun ships(): List<ShipEntity>

    @Query("SELECT * FROM ships WHERE id = :id COLLATE NOCASE LIMIT 1")
    fun shipById(id: String): ShipEntity?

    @Query(
        """
        SELECT * FROM ships
        WHERE id LIKE '%' || :query || '%' COLLATE NOCASE
           OR name LIKE '%' || :query || '%' COLLATE NOCASE
           OR zhName LIKE '%' || :query || '%'
        ORDER BY CASE
            WHEN id = :query COLLATE NOCASE OR name = :query COLLATE NOCASE OR zhName = :query THEN 0
            WHEN name LIKE :query || '%' COLLATE NOCASE OR zhName LIKE :query || '%' THEN 1
            ELSE 2
        END, position
        LIMIT :limit
        """,
    )
    fun searchShips(query: String, limit: Int): List<ShipEntity>

    @Query("SELECT * FROM ship_slots ORDER BY shipId, position")
    fun slots(): List<ShipSlotEntity>

    @Query("SELECT * FROM ship_slots WHERE shipId = :shipId ORDER BY position")
    fun slotsForShip(shipId: String): List<ShipSlotEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertShips(rows: List<ShipEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertSlots(rows: List<ShipSlotEntity>)

    @Query("DELETE FROM ship_slots")
    fun deleteSlots()

    @Query("DELETE FROM ships")
    fun deleteShips()

    @Transaction
    fun replaceShips(sourceVersion: String, ships: List<ShipEntity>, slots: List<ShipSlotEntity>) {
        deleteSlots()
        deleteShips()
        deleteMetadata(META_SHIPS)
        insertShips(ships)
        if (slots.isNotEmpty()) insertSlots(slots)
        insertMetadata(CatalogMetadataEntity(META_SHIPS, sourceVersion))
    }

    @Query("SELECT * FROM components ORDER BY position")
    fun components(): List<ComponentEntity>

    @Query("SELECT * FROM components WHERE id = :id COLLATE NOCASE LIMIT 1")
    fun componentById(id: String): ComponentEntity?

    @Query(
        """
        SELECT * FROM components
        WHERE id LIKE '%' || :query || '%' COLLATE NOCASE
           OR name LIKE '%' || :query || '%' COLLATE NOCASE
           OR zhName LIKE '%' || :query || '%'
           OR type LIKE '%' || :query || '%' COLLATE NOCASE
        ORDER BY CASE
            WHEN id = :query COLLATE NOCASE OR name = :query COLLATE NOCASE OR zhName = :query THEN 0
            WHEN name LIKE :query || '%' COLLATE NOCASE OR zhName LIKE :query || '%' THEN 1
            ELSE 2
        END, position
        LIMIT :limit
        """,
    )
    fun searchComponents(query: String, limit: Int): List<ComponentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertComponents(rows: List<ComponentEntity>)

    @Query("DELETE FROM components")
    fun deleteComponents()

    @Transaction
    fun replaceComponents(sourceVersion: String, rows: List<ComponentEntity>) {
        deleteComponents()
        deleteMetadata(META_COMPONENTS)
        insertComponents(rows)
        insertMetadata(CatalogMetadataEntity(META_COMPONENTS, sourceVersion))
    }

    @Query(
        """
        SELECT nameEn, blueprintId, category, craftTimeSeconds, missionCount, materialsJson
        FROM blueprints ORDER BY position
        """,
    )
    fun blueprints(): List<BlueprintIndexRow>

    @Query("SELECT * FROM blueprints WHERE nameEn = :nameEn LIMIT 1")
    fun blueprint(nameEn: String): BlueprintEntity?

    @Query(
        """
        SELECT nameEn, blueprintId, category, craftTimeSeconds, missionCount, materialsJson
        FROM blueprints
        WHERE nameEn LIKE '%' || :query || '%' COLLATE NOCASE
           OR category LIKE '%' || :query || '%' COLLATE NOCASE
           OR materialsJson LIKE '%' || :query || '%' COLLATE NOCASE
        ORDER BY CASE WHEN nameEn = :query COLLATE NOCASE THEN 0 WHEN nameEn LIKE :query || '%' COLLATE NOCASE THEN 1 ELSE 2 END,
                 position
        LIMIT :limit
        """,
    )
    fun searchBlueprints(query: String, limit: Int): List<BlueprintIndexRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertBlueprints(rows: List<BlueprintEntity>)

    @Query("DELETE FROM blueprints")
    fun deleteBlueprints()

    @Transaction
    fun replaceBlueprints(sourceVersion: String, rows: List<BlueprintEntity>) {
        deleteBlueprints()
        deleteMetadata(META_BLUEPRINTS)
        insertBlueprints(rows)
        insertMetadata(CatalogMetadataEntity(META_BLUEPRINTS, sourceVersion))
    }

    @Query(
        """
        SELECT guid, debugName, missionType, missionTypeCn, title, titleCn, factionName, factionNameCn,
               canBeShared, illegal, onceOnly, isCombat, rewardUec, availableSystemsJson,
               blueprintsJson, searchTokens
        FROM missions ORDER BY position
        """,
    )
    fun missions(): List<MissionSummaryRow>

    @Query("SELECT * FROM missions WHERE guid = :guid LIMIT 1")
    fun mission(guid: String): MissionEntity?

    @Query(
        """
        SELECT missions.* FROM missions
        INNER JOIN mission_blueprints ON missions.guid = mission_blueprints.missionGuid
        WHERE mission_blueprints.blueprintName = :blueprintName
        ORDER BY mission_blueprints.position
        """,
    )
    fun missionsForBlueprint(blueprintName: String): List<MissionEntity>

    @Query(
        """
        SELECT guid, debugName, missionType, missionTypeCn, title, titleCn, factionName, factionNameCn,
               canBeShared, illegal, onceOnly, isCombat, rewardUec, availableSystemsJson,
               blueprintsJson, searchTokens
        FROM missions
        WHERE searchTokens LIKE '%' || :query || '%' COLLATE NOCASE
        ORDER BY rewardUec DESC, position
        LIMIT :limit
        """,
    )
    fun searchMissions(query: String, limit: Int): List<MissionSummaryRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertMissions(rows: List<MissionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertMissionBlueprints(rows: List<MissionBlueprintEntity>)

    @Query("DELETE FROM mission_blueprints")
    fun deleteMissionBlueprints()

    @Query("DELETE FROM missions")
    fun deleteMissions()

    @Transaction
    fun replaceMissions(
        sourceVersion: String,
        rows: List<MissionEntity>,
        links: List<MissionBlueprintEntity>,
    ) {
        deleteMissionBlueprints()
        deleteMissions()
        deleteMetadata(META_MISSIONS)
        insertMissions(rows)
        if (links.isNotEmpty()) insertMissionBlueprints(links)
        insertMetadata(CatalogMetadataEntity(META_MISSIONS, sourceVersion))
    }

    @Query("SELECT * FROM online_ship_records WHERE id = :id COLLATE NOCASE LIMIT 1")
    fun onlineShip(id: String): OnlineShipRecordEntity?

    @Query("SELECT payloadJson FROM online_ship_records WHERE name = :name COLLATE NOCASE LIMIT 2")
    fun onlineShipPayloadsNamed(name: String): List<String>

    @Query(
        """
        SELECT * FROM online_ship_records
        WHERE searchTokens LIKE '%' || :normalizedQuery || '%'
        ORDER BY savedAt DESC
        LIMIT 1
        """,
    )
    fun findOnlineShip(normalizedQuery: String): OnlineShipRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertOnlineShip(row: OnlineShipRecordEntity)

    companion object {
        const val META_SHIPS = "ships_source"
        const val META_COMPONENTS = "components_source"
        const val META_BLUEPRINTS = "blueprints_source"
        const val META_MISSIONS = "missions_source"
    }
}

@Database(
    entities = [
        CatalogMetadataEntity::class,
        ShipEntity::class,
        ShipSlotEntity::class,
        ComponentEntity::class,
        BlueprintEntity::class,
        MissionEntity::class,
        MissionBlueprintEntity::class,
        OnlineShipRecordEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
internal abstract class LocalCatalogRoomDatabase : RoomDatabase() {
    abstract fun catalogDao(): LocalCatalogDao

    companion object {
        val SHIP_METADATA_MIGRATION_SQL = listOf(
            "ALTER TABLE ships ADD COLUMN manufacturer TEXT",
            "ALTER TABLE ships ADD COLUMN sizeClass INTEGER",
            "ALTER TABLE ships ADD COLUMN length REAL",
            "ALTER TABLE ships ADD COLUMN beam REAL",
            "ALTER TABLE ships ADD COLUMN height REAL",
        )
        val SHIP_METADATA_MIGRATION = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                SHIP_METADATA_MIGRATION_SQL.forEach(db::execSQL)
            }
        }
        @Volatile private var instance: LocalCatalogRoomDatabase? = null

        fun get(context: Context): LocalCatalogRoomDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                LocalCatalogRoomDatabase::class.java,
                "local_catalog.db",
            ).addMigrations(SHIP_METADATA_MIGRATION).fallbackToDestructiveMigration(dropAllTables = true).build().also { instance = it }
        }
    }
}

internal class LocalCatalogDatabase(context: Context) {
    private val dao = LocalCatalogRoomDatabase.get(context).catalogDao()

    fun readShips(expectedSourceVersion: String): List<ShipCard>? {
        if (dao.metadata(LocalCatalogDao.META_SHIPS) != expectedSourceVersion) return null
        val slotsByShip = dao.slots().groupBy(ShipSlotEntity::shipId)
        return dao.ships().map { it.toShipCard(slotsByShip[it.id].orEmpty()) }.takeIf { it.isNotEmpty() }
    }

    fun findShipById(id: String): ShipCard? =
        dao.shipById(id)?.let { it.toShipCard(dao.slotsForShip(it.id)) }

    fun searchShips(query: String, limit: Int): List<ShipCard> =
        dao.searchShips(query.trim(), limit).map { it.toShipCard(dao.slotsForShip(it.id)) }

    fun replaceShips(sourceVersion: String, ships: List<ShipCard>) {
        dao.replaceShips(
            sourceVersion,
            ships.mapIndexed { position, ship -> ship.toEntity(position) },
            ships.flatMap { ship -> ship.slots.mapIndexed { position, slot -> slot.toEntity(ship.id, position) } },
        )
    }

    fun readComponents(expectedSourceVersion: String): List<FitComponent>? {
        if (dao.metadata(LocalCatalogDao.META_COMPONENTS) != expectedSourceVersion) return null
        return dao.components().map { it.toFitComponent() }.takeIf { it.isNotEmpty() }
    }

    fun componentById(id: String): FitComponent? = dao.componentById(id)?.toFitComponent()

    fun searchComponents(query: String, limit: Int): List<FitComponent> =
        dao.searchComponents(query.trim(), limit).map { it.toFitComponent() }

    fun replaceComponents(sourceVersion: String, components: List<FitComponent>) =
        dao.replaceComponents(sourceVersion, components.mapIndexed { position, component -> component.toEntity(position) })

    fun readBlueprints(expectedSourceVersion: String): List<ScCraftIndexEntry>? {
        if (dao.metadata(LocalCatalogDao.META_BLUEPRINTS) != expectedSourceVersion) return null
        return dao.blueprints().map { it.toIndexEntry() }.takeIf { it.isNotEmpty() }
    }

    fun blueprintPayload(nameEn: String): String? = dao.blueprint(nameEn)?.payloadJson

    fun searchBlueprints(query: String, limit: Int): List<ScCraftIndexEntry> =
        dao.searchBlueprints(query.trim(), limit).map { it.toIndexEntry() }

    fun replaceBlueprints(sourceVersion: String, rows: List<BlueprintEntity>) =
        dao.replaceBlueprints(sourceVersion, rows)

    fun readMissions(expectedSourceVersion: String): List<MissionSummaryRow>? =
        readMatchingMissionIndex(expectedSourceVersion, { dao.metadata(LocalCatalogDao.META_MISSIONS) }) {
            dao.missions().takeIf { it.isNotEmpty() }
        }

    fun mission(guid: String, expectedSourceVersion: String): MissionEntity? =
        readMatchingMissionIndex(expectedSourceVersion, { dao.metadata(LocalCatalogDao.META_MISSIONS) }) { dao.mission(guid) }

    fun searchMissions(query: String, limit: Int): List<MissionSummaryRow> =
        dao.searchMissions(query.trim(), limit)

    fun missionsForBlueprint(nameEn: String, expectedSourceVersion: String): List<MissionEntity>? =
        readMatchingMissionIndex(expectedSourceVersion, { dao.metadata(LocalCatalogDao.META_MISSIONS) }) { dao.missionsForBlueprint(nameEn) }

    fun replaceMissions(
        sourceVersion: String,
        rows: List<MissionEntity>,
        links: List<MissionBlueprintEntity>,
    ) = dao.replaceMissions(sourceVersion, rows, links)

    fun onlineShipPayloadsNamed(name: String) = dao.onlineShipPayloadsNamed(name)

    fun onlineShipPayload(id: String): String? = dao.onlineShip(id)?.payloadJson

    fun findOnlineShipPayload(normalizedQuery: String): String? =
        dao.findOnlineShip(normalizedQuery)?.payloadJson

    fun upsertOnlineShip(
        id: String,
        name: String,
        nameCn: String?,
        searchTokens: String,
        payloadJson: String,
        savedAt: Long,
        gameVersion: String?,
    ) = dao.upsertOnlineShip(
        OnlineShipRecordEntity(id, name, nameCn, searchTokens, payloadJson, savedAt, gameVersion),
    )

    private fun ShipEntity.toShipCard(slots: List<ShipSlotEntity>) = ShipCard(
        id, name, uexId, imageUrl, backupImageUrl, size, crew, cargo, salePriceCents, officialUrl,
        enginePortCount, engineSizeScore, slots.map { it.toShipSlot() }, slotPatched, zhName,
        manufacturer, sizeClass, length, beam, height,
    )

    private fun ShipSlotEntity.toShipSlot() = ShipSlot(
        key, minSize, maxSize, JSONArray(typesJson).stringList(),
    )

    private fun ShipCard.toEntity(position: Int) = ShipEntity(
        id, position, name, uexId, imageUrl, backupImageUrl, size, crew, cargo, salePriceCents,
        officialUrl, enginePortCount, engineSizeScore, slotPatched, zhName,
        manufacturer, sizeClass, length, beam, height,
    )

    private fun ShipSlot.toEntity(shipId: String, position: Int) = ShipSlotEntity(
        shipId, position, key, minSize, maxSize, JSONArray(types).toString(),
    )

    private fun ComponentEntity.toFitComponent() = FitComponent(id, name, type, size, zhName, powerValue)

    private fun FitComponent.toEntity(position: Int) =
        ComponentEntity(id, position, name, type, size, zhName, powerValue)

    companion object {
        fun blueprintEntity(position: Int, entry: ScCraftIndexEntry, payload: JSONObject) = BlueprintEntity(
            nameEn = entry.nameEn,
            position = position,
            blueprintId = entry.blueprintId,
            category = entry.category,
            craftTimeSeconds = entry.craftTimeSeconds,
            missionCount = entry.missionCount,
            materialsJson = JSONArray(entry.materials).toString(),
            payloadJson = payload.toString(),
        )

        fun droppedBlueprintsJson(values: List<DroppedBlueprint>): String = JSONArray().apply {
            values.forEach { value ->
                put(JSONObject().apply {
                    put("nameEn", value.nameEn)
                    value.dropChance?.let { put("dropChance", it) }
                })
            }
        }.toString()

        fun parseDroppedBlueprints(raw: String): List<DroppedBlueprint> = JSONArray(raw).let { array ->
            (0 until array.length()).mapNotNull { index ->
                val row = array.optJSONObject(index) ?: return@mapNotNull null
                val name = row.optString("nameEn").takeIf(String::isNotBlank) ?: return@mapNotNull null
                DroppedBlueprint(
                    nameEn = name,
                    dropChance = row.optDouble("dropChance").takeIf { row.has("dropChance") && !row.isNull("dropChance") },
                )
            }
        }

        private fun BlueprintIndexRow.toIndexEntry() = ScCraftIndexEntry(
            nameEn, blueprintId, category, craftTimeSeconds, missionCount, JSONArray(materialsJson).stringList(),
        )

        private fun JSONArray.stringList(): List<String> =
            (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }
    }
}
