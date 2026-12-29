package com.nornir.app.ui.train

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.nornir.app.ui.theme.NornirModalSheet
import com.nornir.app.ui.theme.rememberSheetBodyScrollBlocker
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nornir.app.NornirApplication
import com.nornir.app.data.local.EquipmentCatalogSeeder
import com.nornir.app.data.local.EquipmentCategoryEntity
import com.nornir.app.data.local.GymEquipmentEntity
import com.nornir.app.data.local.WorkoutPhase
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.NornirIcons
import com.nornir.app.ui.theme.tabular
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EquipmentCatalogSheet(
    categories: List<EquipmentCategoryEntity>,
    equipments: List<GymEquipmentEntity>,
    allLogs: List<WorkoutSetLogEntity> = emptyList(),
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var showArchived by remember { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }
    var showAddEquipment by remember { mutableStateOf(false) }
    var showAddCategory by remember { mutableStateOf(false) }
    var historyTarget by remember { mutableStateOf<Triple<String, String, Color>?>(null) }

    val visibleCategories = remember(categories, showArchived) {
        categories.filter { showArchived || !it.isArchived }
    }

    val scrollBlocker = rememberSheetBodyScrollBlocker()

    NornirModalSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("完成") }
                Text(
                    "器械分类管理",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center
                )
                Box {
                    IconButton(onClick = { showAddMenu = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = "添加器械或分类")
                    }
                    DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("添加训练项目") },
                            leadingIcon = { Icon(Icons.Rounded.FitnessCenter, contentDescription = null) },
                            onClick = {
                                showAddMenu = false
                                showAddEquipment = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("添加分类") },
                            leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null) },
                            onClick = {
                                showAddMenu = false
                                showAddCategory = true
                            }
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .nestedScroll(scrollBlocker),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    NornirCard(contentPadding = PaddingValues(14.dp)) {
                        Text(
                            "内置器械与动作库 · 本地离线运行",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "覆盖热身、力量 6 大部位、有氧与拉伸共 9 大分类；后续 App 更新会自动增量补充新项目，绝不影响你的自定义项目和历史记录。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                items(visibleCategories, key = { it.id }) { cat ->
                    val itemsInCat = equipments.filter {
                        it.categoryKey == cat.remoteKey && (showArchived || !it.isArchived)
                    }
                    val tint = NornirColors.categoryColor(cat.colorToken)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 4.dp)
                        ) {
                            Icon(
                                NornirIcons.equipment(cat.symbolName),
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                cat.name,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        NornirCard(contentPadding = PaddingValues(0.dp)) {
                            if (itemsInCat.isEmpty()) {
                                Text(
                                    "该分类下暂无项目",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(14.dp)
                                )
                            } else {
                                itemsInCat.forEachIndexed { idx, eq ->
                                    val eqLogs = allLogs.filter { it.matchesEquipment(eq.remoteKey, eq.name) }
                                    val latestLog = eqLogs.firstOrNull()
                                    val isTimedItem = eq.defaultUnit == "min" || (latestLog != null && (latestLog.unit == "min" || latestLog.phase != WorkoutPhase.STRENGTH))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { historyTarget = Triple(eq.remoteKey, eq.name, tint) }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    eq.name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = if (eq.isArchived) MaterialTheme.colorScheme.onSurfaceVariant
                                                    else MaterialTheme.colorScheme.onSurface
                                                )
                                                if (eq.isCustom) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.surfaceVariant
                                                    ) {
                                                        Text(
                                                            "自定义",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                }
                                                if (eq.isArchived) {
                                                    Text(
                                                        "已停用",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = NornirColors.Amber
                                                    )
                                                }
                                            }
                                            if (latestLog != null) {
                                                val unitText = if (isTimedItem) "次" else "组"
                                                Text(
                                                    "最近 ${latestLog.formattedSummary} · 共 ${eqLogs.size} $unitText",
                                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                                    color = NornirColors.TrainAccent
                                                )
                                            } else {
                                                Text(
                                                    "默认步进 ${WorkoutSetLogEntity.cleanNumber(eq.defaultIncrement)} ${eq.defaultUnit}",
                                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { historyTarget = Triple(eq.remoteKey, eq.name, tint) },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Rounded.ShowChart,
                                                contentDescription = "查看历史进度",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                scope.launch {
                                                    app.database.equipmentDao().setEquipmentArchived(eq.id, !eq.isArchived)
                                                }
                                            }
                                        ) {
                                            Text(
                                                if (eq.isArchived) "恢复" else "停用",
                                                color = if (eq.isArchived) NornirColors.TrainAccent else NornirColors.Amber
                                            )
                                        }
                                    }
                                    if (idx < itemsInCat.lastIndex) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    NornirCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("显示已停用器械", style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.weight(1f))
                            Switch(checked = showArchived, onCheckedChange = { showArchived = it })
                        }
                    }
                }
            }
        }
    }

    if (showAddEquipment) {
        AddEquipmentDialog(
            categories = categories.filter { !it.isArchived },
            onDismiss = { showAddEquipment = false }
        )
    }

    if (showAddCategory) {
        AddCategoryDialog(onDismiss = { showAddCategory = false })
    }

    historyTarget?.let { (eqKey, eqName, color) ->
        ExerciseHistorySheet(
            equipmentKey = eqKey,
            equipmentName = eqName,
            accentColor = color,
            allLogs = allLogs,
            onDismiss = { historyTarget = null }
        )
    }
}

private fun isTimedCategoryKey(key: String): Boolean =
    key == "cat-warmup" || key == "cat-cardio" || key == "cat-stretch"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddEquipmentDialog(
    categories: List<EquipmentCategoryEntity>,
    defaultCategoryKey: String? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()

    val preferredStrengthUnit = remember(app) {
        val u = app.configStore.configFlow.value.defaultWeightUnit
        if (u == "lb") "lb" else "kg"
    }
    val preferredStrengthInc = if (preferredStrengthUnit == "lb") 5.0 else 2.5

    val initialCat = remember(categories, defaultCategoryKey) {
        defaultCategoryKey ?: categories.firstOrNull()?.remoteKey ?: "cat-chest"
    }
    var name by remember { mutableStateOf("") }
    var categoryKey by remember { mutableStateOf(initialCat) }
    var unit by remember { mutableStateOf(if (isTimedCategoryKey(initialCat)) "min" else preferredStrengthUnit) }
    var increment by remember { mutableDoubleStateOf(if (isTimedCategoryKey(initialCat)) 5.0 else preferredStrengthInc) }
    var isBodyweight by remember { mutableStateOf(isTimedCategoryKey(initialCat)) }

    fun applyCategoryDefaults(newKey: String) {
        categoryKey = newKey
        if (isTimedCategoryKey(newKey)) {
            unit = "min"
            increment = 5.0
            isBodyweight = true
        } else if (unit == "min") {
            unit = preferredStrengthUnit
            increment = preferredStrengthInc
            isBodyweight = false
        }
    }

    val scrollBlocker = rememberSheetBodyScrollBlocker()

    NornirModalSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Text(
                    "新增训练项目",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    enabled = name.trim().isNotEmpty() && categoryKey.isNotEmpty(),
                    onClick = {
                        scope.launch {
                            EquipmentCatalogSeeder.addCustomEquipment(
                                name = name,
                                categoryKey = categoryKey,
                                unit = unit,
                                increment = increment,
                                isBodyweight = isBodyweight,
                                equipmentDao = app.database.equipmentDao()
                            )
                        }
                        onDismiss()
                    }
                ) { Text("保存", fontWeight = FontWeight.Bold) }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .nestedScroll(scrollBlocker)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                NornirCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("名称（如：悍马斜推胸机 / 爬坡机 / 泡沫轴）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(
                            "所属分类",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            categories.forEach { cat ->
                                val active = categoryKey == cat.remoteKey
                                Surface(
                                    shape = CircleShape,
                                    color = if (active) NornirColors.categoryColor(cat.colorToken)
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { applyCategoryDefaults(cat.remoteKey) }
                                ) {
                                    Text(
                                        cat.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            "默认单位",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val units = listOf("kg" to "kg", "lb" to "lb", "片" to "片", "min" to "分钟")
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            units.forEachIndexed { idx, (code, label) ->
                                SegmentedButton(
                                    selected = unit == code,
                                    onClick = { unit = code },
                                    shape = SegmentedButtonDefaults.itemShape(idx, units.size),
                                    icon = {},
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }

                        if (unit != "min") {
                            Text(
                                "默认步长",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val incs = listOf(1.0, 2.5, 5.0, 10.0)
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                incs.forEachIndexed { idx, v ->
                                    SegmentedButton(
                                        selected = increment == v,
                                        onClick = { increment = v },
                                        shape = SegmentedButtonDefaults.itemShape(idx, incs.size),
                                        icon = {},
                                        label = { Text(WorkoutSetLogEntity.cleanNumber(v), style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("默认自重训练", style = MaterialTheme.typography.bodyMedium)
                                Spacer(Modifier.weight(1f))
                                Switch(checked = isBodyweight, onCheckedChange = { isBodyweight = it })
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddCategoryDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val scrollBlocker = rememberSheetBodyScrollBlocker()

    var name by remember { mutableStateOf("") }
    var colorToken by remember { mutableStateOf("mint") }
    var symbolName by remember { mutableStateOf("dumbbell.fill") }

    val colorOptions = listOf("coral", "teal", "indigo", "amber", "purple", "mint", "sky")
    val symbolOptions = listOf(
        "flame.fill",
        "dumbbell.fill",
        "figure.rowing",
        "figure.arms.open",
        "figure.core.training",
        "figure.run",
        "figure.cooldown"
    )

    NornirModalSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Text(
                    "新增器械分类",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    enabled = name.trim().isNotEmpty(),
                    onClick = {
                        scope.launch {
                            EquipmentCatalogSeeder.addCustomCategory(
                                name = name,
                                colorToken = colorToken,
                                symbolName = symbolName,
                                equipmentDao = app.database.equipmentDao()
                            )
                        }
                        onDismiss()
                    }
                ) { Text("保存", fontWeight = FontWeight.Bold) }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nestedScroll(scrollBlocker)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                NornirCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("分类名称（如：臀部 / 专项拉伸）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("标签颜色", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            colorOptions.forEach { token ->
                                val color = NornirColors.categoryColor(token)
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(color)
                                        .clickable { colorToken = token },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (colorToken == token) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                        Text("图标", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            symbolOptions.forEach { sym ->
                                val active = symbolName == sym
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (active) NornirColors.TrainAccent.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                        .clickable { symbolName = sym },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(NornirIcons.equipment(sym), contentDescription = null, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}
