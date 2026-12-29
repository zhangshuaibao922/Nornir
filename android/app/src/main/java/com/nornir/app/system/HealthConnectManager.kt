package com.nornir.app.system

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.MealType as HcMealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import com.nornir.app.data.local.MealRecordEntity
import com.nornir.app.data.local.MealType
import com.nornir.app.data.prefs.ConfigStore
import com.nornir.app.ui.theme.NornirTheme
import java.time.Instant
import java.time.ZoneId

/**
 * 1:1 Android counterpart to iOS HealthKitSyncService.swift using Health Connect.
 * Minimal scope: WRITE_NUTRITION only.
 */
class HealthConnectManager(
    private val context: Context,
    private val configStore: ConfigStore
) {
    val writeNutritionPermissions: Set<String> = setOf(
        HealthPermission.getWritePermission(NutritionRecord::class)
    )

    fun isAvailable(): Boolean {
        return runCatching {
            HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
        }.getOrDefault(false)
    }

    suspend fun hasWritePermission(): Boolean {
        if (!isAvailable()) return false
        return runCatching {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            granted.containsAll(writeNutritionPermissions)
        }.getOrDefault(false)
    }

    suspend fun syncMeal(meal: MealRecordEntity, requireSettingEnabled: Boolean = true): Boolean {
        if (!isAvailable()) return false
        if (requireSettingEnabled && !configStore.currentConfig().syncHealthConnect) return false
        if (meal.effectiveCalories <= 0.0) return false
        if (!hasWritePermission()) return false

        return runCatching {
            val client = HealthConnectClient.getOrCreate(context)
            val start = Instant.ofEpochMilli(meal.occurredAt)
            val end = start.plusSeconds(60)
            val offset = ZoneId.systemDefault().rules.getOffset(start)

            val hcMealType = when (meal.mealType) {
                MealType.BREAKFAST -> HcMealType.MEAL_TYPE_BREAKFAST
                MealType.LUNCH -> HcMealType.MEAL_TYPE_LUNCH
                MealType.DINNER -> HcMealType.MEAL_TYPE_DINNER
                MealType.SNACK -> HcMealType.MEAL_TYPE_SNACK
            }

            val record = NutritionRecord(
                startTime = start,
                startZoneOffset = offset,
                endTime = end,
                endZoneOffset = offset,
                metadata = Metadata.manualEntry(),
                name = meal.title.ifBlank { meal.mealType.title },
                mealType = hcMealType,
                energy = Energy.kilocalories(meal.effectiveCalories),
                protein = meal.effectiveProtein.takeIf { it > 0.0 }?.let { Mass.grams(it) },
                totalCarbohydrate = meal.effectiveCarbs.takeIf { it > 0.0 }?.let { Mass.grams(it) },
                totalFat = meal.effectiveFat.takeIf { it > 0.0 }?.let { Mass.grams(it) }
            )

            client.insertRecords(listOf(record))
            true
        }.getOrDefault(false)
    }
}

/**
 * Mandatory Google Play Health Connect permission rationale screen.
 */
class PermissionsRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NornirTheme {
                Scaffold { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = "Nornir · Health Connect 数据使用说明",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "当你在设置中主动开启「餐食热量同步到 Health Connect」后，Nornir 仅申请写入营养记录（热量、蛋白质、碳水化合物、脂肪）的权限，不会读取你的其他健康指标。",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "所有数据仅保存在你的设备本地及系统 Health Connect 中，Nornir 不设开发者服务器，不会收集、分析或向任何第三方出售你的健康数据。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { finish() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("我知道了")
                        }
                    }
                }
            }
        }
    }
}
