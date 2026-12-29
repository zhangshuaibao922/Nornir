package com.nornir.app.domain

import com.nornir.app.data.local.MealAnalysisStatus
import com.nornir.app.data.local.MealRecordEntity
import com.nornir.app.system.NornirLogCategory
import com.nornir.app.system.NornirLogStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

enum class BarcodeLookupSource {
    LOCAL_HISTORY,
    OPEN_FOOD_FACTS
}

data class BarcodeFoodProduct(
    val barcode: String,
    val name: String,
    val calories: Double,
    val proteinGrams: Double,
    val carbsGrams: Double,
    val fatGrams: Double,
    val basisLabel: String,
    val source: BarcodeLookupSource
)

sealed class BarcodeLookupOutcome {
    data class Found(val product: BarcodeFoodProduct) : BarcodeLookupOutcome()
    data class NotFound(val barcode: String) : BarcodeLookupOutcome()
    data class NetworkError(val barcode: String, val message: String) : BarcodeLookupOutcome()
}

/**
 * Honest, zero-hallucination barcode nutrition lookup:
 * 1. Local saved meal history matching the exact barcode.
 * 2. Open Food Facts public v2 API (free, no API key, no developer server).
 * 3. Returns NotFound when absent — NEVER fabricates placeholder calories or macros.
 */
object BarcodeFoodLookup {
    private const val KJ_PER_KCAL = 4.184

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    suspend fun lookup(
        rawBarcode: String,
        localHistoryLookup: suspend (String) -> MealRecordEntity?
    ): BarcodeLookupOutcome {
        val code = rawBarcode.trim()
        if (code.isEmpty()) return BarcodeLookupOutcome.NotFound("")

        // Tier 1: Local user history for this exact barcode
        val localMatch = runCatching { localHistoryLookup(code) }.getOrNull()
        if (localMatch != null &&
            localMatch.title.isNotBlank() &&
            !localMatch.title.startsWith("包装食品 (") &&
            (localMatch.status == MealAnalysisStatus.MANUAL || localMatch.status == MealAnalysisStatus.COMPLETED)
        ) {
            NornirLogStore.info(NornirLogCategory.APP, "条码本地历史命中 barcode=$code title=${localMatch.title}")
            return BarcodeLookupOutcome.Found(
                BarcodeFoodProduct(
                    barcode = code,
                    name = localMatch.title,
                    calories = localMatch.effectiveCalories,
                    proteinGrams = localMatch.effectiveProtein,
                    carbsGrams = localMatch.effectiveCarbs,
                    fatGrams = localMatch.effectiveFat,
                    basisLabel = "已从你上次保存的同条码记录自动填充",
                    source = BarcodeLookupSource.LOCAL_HISTORY
                )
            )
        }

        // Tier 2: Open Food Facts public API v2
        return withContext(Dispatchers.IO) {
            val url = "https://world.openfoodfacts.org/api/v2/product/$code.json" +
                "?fields=product_name,product_name_zh,brands,quantity,serving_size,nutriments"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Nornir-Android/1.0 (https://nornir.app)")
                .get()
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        if (response.code == 404) {
                            return@withContext BarcodeLookupOutcome.NotFound(code)
                        }
                        return@withContext BarcodeLookupOutcome.NetworkError(code, "公共条码库暂不可用（HTTP ${response.code}）")
                    }
                    val body = response.body?.string().orEmpty()
                    val parsed = parseOpenFoodFactsResponse(code, body)
                    if (parsed != null) {
                        NornirLogStore.info(NornirLogCategory.APP, "条码 OpenFoodFacts 命中 barcode=$code title=${parsed.name}")
                        BarcodeLookupOutcome.Found(parsed)
                    } else {
                        NornirLogStore.info(NornirLogCategory.APP, "条码 OpenFoodFacts 未收录 barcode=$code")
                        BarcodeLookupOutcome.NotFound(code)
                    }
                }
            } catch (e: Exception) {
                NornirLogStore.warn(NornirLogCategory.APP, "条码查询网络异常 barcode=$code err=${e.message}")
                BarcodeLookupOutcome.NetworkError(code, "无法连接公共条码库，请检查网络或直接对照营养成分表填写")
            }
        }
    }

    internal fun parseOpenFoodFactsResponse(barcode: String, body: String): BarcodeFoodProduct? {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val status = root["status"]?.jsonPrimitive?.intOrNull ?: 0
        if (status != 1) return null

        val product = root["product"]?.jsonObject ?: return null
        val nameZh = product.str("product_name_zh")
        val nameRaw = product.str("product_name")
        val brand = product.str("brands").split(",").firstOrNull()?.trim().orEmpty()
        val quantity = product.str("quantity")
        val servingSize = product.str("serving_size")

        val baseName = nameZh.ifBlank { nameRaw }.trim()
        if (baseName.isEmpty()) return null
        val fullName = buildString {
            if (brand.isNotEmpty() && !baseName.contains(brand, ignoreCase = true)) {
                append(brand).append(" ")
            }
            append(baseName)
            if (quantity.isNotEmpty() && !baseName.contains(quantity, ignoreCase = true)) {
                append(" (").append(quantity).append(")")
            }
        }.trim()

        val nutriments = product["nutriments"]?.jsonObject ?: return null

        // Prefer per-serving when energy is explicitly provided; otherwise fall back to per-100g/100ml
        val servingKcal = nutriments.kcalForSuffix("_serving")
        val per100Kcal = nutriments.kcalForSuffix("_100g")

        val useServing = servingKcal != null
        val suffix = if (useServing) "_serving" else "_100g"
        val kcal = (if (useServing) servingKcal else per100Kcal) ?: nutriments.kcalForSuffix("")
        val protein = nutriments.num("proteins$suffix") ?: nutriments.num("proteins")
        val carbs = nutriments.num("carbohydrates$suffix") ?: nutriments.num("carbohydrates")
        val fat = nutriments.num("fat$suffix") ?: nutriments.num("fat")

        // Require real nutrition data to exist — never return a blank shell as if it matched
        if (kcal == null && protein == null && carbs == null && fat == null) return null

        val basisLabel = if (useServing) {
            if (servingSize.isNotEmpty()) "数据来源：Open Food Facts · 按每份（$servingSize）"
            else "数据来源：Open Food Facts · 按每份"
        } else {
            "数据来源：Open Food Facts · 按每 100g/100ml（请按实际净含量核对）"
        }

        return BarcodeFoodProduct(
            barcode = barcode,
            name = fullName,
            calories = max(0.0, (kcal ?: 0.0).roundToInt().toDouble()),
            proteinGrams = max(0.0, round1(protein ?: 0.0)),
            carbsGrams = max(0.0, round1(carbs ?: 0.0)),
            fatGrams = max(0.0, round1(fat ?: 0.0)),
            basisLabel = basisLabel,
            source = BarcodeLookupSource.OPEN_FOOD_FACTS
        )
    }

    /**
     * Converts Chinese nutrition label per-100g/100ml values (supporting kJ or kcal)
     * scaled by actual net weight/volume (e.g. 500 ml).
     */
    fun computeFromNutritionLabel(
        energyPer100: Double,
        energyIsKj: Boolean,
        proteinPer100: Double,
        carbsPer100: Double,
        fatPer100: Double,
        netAmount: Double
    ): LabelNutritionTotals {
        val factor = max(0.0, netAmount) / 100.0
        val kcalPer100 = if (energyIsKj) max(0.0, energyPer100) / KJ_PER_KCAL else max(0.0, energyPer100)
        return LabelNutritionTotals(
            calories = (kcalPer100 * factor).roundToInt().toDouble(),
            proteinGrams = round1(max(0.0, proteinPer100) * factor),
            carbsGrams = round1(max(0.0, carbsPer100) * factor),
            fatGrams = round1(max(0.0, fatPer100) * factor)
        )
    }

    data class LabelNutritionTotals(
        val calories: Double,
        val proteinGrams: Double,
        val carbsGrams: Double,
        val fatGrams: Double
    )

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private fun JsonObject.num(key: String): Double? {
        val prim = this[key] as? JsonPrimitive ?: return null
        return prim.doubleOrNull ?: prim.contentOrNull?.toDoubleOrNull()
    }

    private fun JsonObject.kcalForSuffix(suffix: String): Double? {
        num("energy-kcal$suffix")?.let { return it }
        num("energy-kj$suffix")?.let { return it / KJ_PER_KCAL }
        return null
    }

    private fun round1(v: Double): Double = (v * 10.0).roundToInt() / 10.0
}
