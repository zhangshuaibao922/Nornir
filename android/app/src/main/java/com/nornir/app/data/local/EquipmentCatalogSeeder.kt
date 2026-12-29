package com.nornir.app.data.local

import android.content.Context
import com.nornir.app.data.prefs.ConfigStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
data class EquipmentSeedFile(
    val version: Int,
    val categories: List<CategoryDto>,
    val equipments: List<EquipmentDto>
) {
    @Serializable
    data class CategoryDto(
        val id: String,
        val name: String,
        val englishName: String = "",
        val symbolName: String = "dumbbell.fill",
        val colorToken: String = "mint",
        val sortOrder: Int = 0
    )

    @Serializable
    data class EquipmentDto(
        val id: String,
        val categoryId: String,
        val name: String,
        val aliases: String = "",
        val symbolName: String = "dumbbell.fill",
        val defaultUnit: String = "kg",
        val defaultIncrement: Double = 2.5,
        val isBodyweight: Boolean = false,
        val sortOrder: Int = 0
    )
}

object EquipmentCatalogSeeder {
    private val json = Json { ignoreUnknownKeys = true }

    fun parseSeedJson(rawJson: String): EquipmentSeedFile =
        json.decodeFromString(rawJson)

    /**
     * Idempotently seeds and upgrades the built-in equipment catalog from the shared
     * `GymEquipmentSeed.json` asset (v2: 9 categories / 51 items including warm-up & stretch).
     * Never overwrites user custom items or archived flags.
     */
    suspend fun seedOrUpgradeIfNeeded(
        context: Context,
        equipmentDao: EquipmentDao,
        configStore: ConfigStore
    ): Pair<Int, Int> {
        val raw = runCatching {
            context.assets.open("GymEquipmentSeed.json").bufferedReader().use { it.readText() }
        }.getOrNull() ?: return 0 to 0

        val seed = runCatching { parseSeedJson(raw) }.getOrNull() ?: return 0 to 0
        val existingCats = equipmentDao.getAllCategories()
        val existingEqs = equipmentDao.getAllEquipments()
        val lastVersion = configStore.getLastSeededCatalogVersion()

        val existingCatKeys = existingCats.map { it.remoteKey }.toSet()
        val existingEqKeys = existingEqs.map { it.remoteKey }.toSet()

        val missingCats = seed.categories.filter { it.id !in existingCatKeys }
        val missingEqs = seed.equipments.filter { it.id !in existingEqKeys }

        if (missingCats.isEmpty() && missingEqs.isEmpty() && seed.version <= lastVersion) {
            return 0 to 0
        }

        val newCats = missingCats.map { dto ->
            EquipmentCategoryEntity(
                remoteKey = dto.id,
                name = dto.name,
                englishName = dto.englishName,
                symbolName = dto.symbolName,
                colorToken = dto.colorToken,
                sortOrder = dto.sortOrder,
                isCustom = false
            )
        }

        val newEqs = missingEqs.map { dto ->
            GymEquipmentEntity(
                remoteKey = dto.id,
                categoryKey = dto.categoryId,
                name = dto.name,
                aliases = dto.aliases,
                symbolName = dto.symbolName,
                defaultUnit = dto.defaultUnit,
                defaultIncrement = dto.defaultIncrement,
                isBodyweight = dto.isBodyweight,
                sortOrder = dto.sortOrder,
                isCustom = false
            )
        }

        if (newCats.isNotEmpty()) equipmentDao.insertCategoriesIgnore(newCats)
        if (newEqs.isNotEmpty()) equipmentDao.insertEquipmentsIgnore(newEqs)
        configStore.setLastSeededCatalogVersion(seed.version)
        return newCats.size to newEqs.size
    }

    fun defaultSymbolForCategory(categoryKey: String): String = when (categoryKey) {
        "cat-warmup" -> "flame.fill"
        "cat-cardio" -> "figure.run"
        "cat-stretch" -> "figure.cooldown"
        else -> "dumbbell.fill"
    }

    suspend fun addCustomEquipment(
        name: String,
        categoryKey: String,
        unit: String,
        increment: Double,
        isBodyweight: Boolean,
        equipmentDao: EquipmentDao
    ) {
        val key = "custom-eq-${UUID.randomUUID().toString().take(8).lowercase()}"
        equipmentDao.upsertEquipment(
            GymEquipmentEntity(
                remoteKey = key,
                categoryKey = categoryKey,
                name = name.trim(),
                aliases = "",
                symbolName = defaultSymbolForCategory(categoryKey),
                defaultUnit = unit,
                defaultIncrement = increment,
                isBodyweight = isBodyweight,
                sortOrder = 500,
                isCustom = true
            )
        )
    }

    suspend fun addCustomCategory(
        name: String,
        colorToken: String,
        symbolName: String,
        equipmentDao: EquipmentDao
    ) {
        val key = "custom-cat-${UUID.randomUUID().toString().take(8).lowercase()}"
        equipmentDao.upsertCategory(
            EquipmentCategoryEntity(
                remoteKey = key,
                name = name.trim(),
                symbolName = symbolName,
                colorToken = colorToken,
                sortOrder = 500,
                isCustom = true
            )
        )
    }
}
