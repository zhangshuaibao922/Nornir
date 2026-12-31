package com.nornir.app.ui.train

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.Lock
import androidx.room.withTransaction
import com.nornir.app.domain.L10n
import com.nornir.app.domain.tr
import com.nornir.app.domain.trPick
import com.nornir.app.ui.theme.NornirModalSheet
import com.nornir.app.ui.theme.rememberSheetBodyScrollBlocker
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nornir.app.NornirApplication
import com.nornir.app.data.local.EquipmentCategoryEntity
import com.nornir.app.data.local.GymEquipmentEntity
import com.nornir.app.data.local.WeeklyPlanEntryEntity
import com.nornir.app.data.local.WorkoutPhase
import com.nornir.app.data.local.WorkoutSessionEntity
import com.nornir.app.data.local.WorkoutSessionItem
import com.nornir.app.data.local.WorkoutSessionRow
import com.nornir.app.data.local.WorkoutSessionStatus
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.data.local.WorkoutTemplateEntity
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.domain.MuscleRegionLoad
import com.nornir.app.domain.WorkoutAnalytics
import com.nornir.app.domain.WorkoutPlanResolver
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.tabular
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

internal fun workoutTaskSummary(items: List<WorkoutSessionItem>): String {
    val sets = items.filterNot { it.isTimed }.sumOf { it.rows.size }
    val minutes = items.filter { it.isTimed }.sumOf { it.targetMinutes }
    return buildList {
        add("${items.size} ${L10n.pick("个动作", "個動作", if (items.size == 1) "exercise" else "exercises", "種目")}")
        if (sets > 0) add("$sets ${L10n.pick("组", "組", if (sets == 1) "set" else "sets", "セット")}")
        if (minutes > 0.0) add("${minutes.toBigDecimal().stripTrailingZeros().toPlainString()} ${L10n.pick("分钟", "分鐘", "min", "分")}")
    }.joinToString(" · ")
}

// MARK: - 1. Streamlined Workout Task Builder (Zero Nested Template / Target Sub-Modals)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutTaskBuilderSheet(
    targetDate: LocalDate,
    existingSession: WorkoutSessionEntity?,
    hasActiveSessionElsewhere: Boolean = false,
    categories: List<EquipmentCategoryEntity>,
    equipments: List<GymEquipmentEntity>,
    allLogs: List<WorkoutSetLogEntity>,
    templates: List<WorkoutTemplateEntity>,
    onConfirm: (WorkoutSessionEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val equipmentByKey = remember(equipments) { equipments.associateBy { it.remoteKey } }
    val original = remember { existingSession ?: WorkoutSessionEntity(dayKey = DayKeyFormatter.dayKey(targetDate)) }
    var title by remember { mutableStateOf(original.title) }
    var templateKey by remember { mutableStateOf(original.templateKey) }
    val items = remember { mutableStateListOf<WorkoutSessionItem>().apply { addAll(original.decodedItems()) } }

    var showExercisePicker by remember { mutableStateOf(false) }
    var pendingTemplateChoice by remember { mutableStateOf<WorkoutTemplateEntity?>(null) }

    val summaryLine = if (items.isEmpty()) trPick("动作清单", "動作清單", "Exercises", "種目") else workoutTaskSummary(items)

    fun resolvedTitle(): String {
        val clean = title.trim()
        if (clean.isNotEmpty()) return clean
        return if (items.size == 1) items.first().equipmentName else "训练计划"
    }

    fun applyTemplate(tpl: WorkoutTemplateEntity, replaceExisting: Boolean) {
        val built = WorkoutPlanResolver.buildSessionItems(tpl, allLogs, equipmentByKey)
        if (replaceExisting) {
            items.clear()
            items.addAll(built)
            title = tpl.name
            templateKey = tpl.remoteKey
        } else {
            items.addAll(built)
            if (title.isBlank()) title = tpl.name
        }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun confirm(start: Boolean) {
        val now = System.currentTimeMillis()
        onConfirm(original.copy(
            title = resolvedTitle(),
            templateKey = templateKey,
            statusRaw = if (start) WorkoutSessionStatus.IN_PROGRESS.rawValue else WorkoutSessionStatus.PLANNED.rawValue,
            plannedItemsJson = WorkoutSessionEntity.encodeItems(items.toList()),
            startedAt = if (start) now else original.startedAt,
            updatedAt = now
        ))
    }

    val scrollBlocker = rememberSheetBodyScrollBlocker()

    NornirModalSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.93f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("取消", color = MaterialTheme.colorScheme.onSurface) }
                Text(
                    text = if (existingSession != null) trPick("调整本场", "調整本場", "Edit session", "この回を編集") else tr("新建训练"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                if (hasActiveSessionElsewhere) {
                    Spacer(Modifier.width(64.dp))
                } else TextButton(enabled = items.isNotEmpty(), onClick = { confirm(start = false) }) {
                    Text(
                        if (existingSession == null) trPick("存为计划", "存為計畫", "Save plan", "予定に保存") else tr("保存"),
                        fontWeight = FontWeight.SemiBold,
                        color = if (items.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else NornirColors.TrainAccent
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .nestedScroll(scrollBlocker)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Card 1: Name + 1-Tap Template Quick Strip (No Secondary Modal)
                NornirCard(contentPadding = PaddingValues(14.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        placeholder = { Text(trPick("训练名称（选填）", "訓練名稱（選填）", "Session name (optional)", "名前（任意）")) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (templates.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "一键套用模板",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            templates.forEach { tpl ->
                                val selected = templateKey == tpl.remoteKey && items.isNotEmpty()
                                Surface(
                                    color = if (selected) NornirColors.TrainFilledAccent else MaterialTheme.colorScheme.surfaceVariant,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            if (items.isEmpty()) applyTemplate(tpl, replaceExisting = true)
                                            else pendingTemplateChoice = tpl
                                        }
                                ) {
                                    Text(
                                        tpl.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Card 2: Inline Configurable Exercises (Zero 3rd-Level Popup)
                Text(
                    text = summaryLine,
                    style = MaterialTheme.typography.labelLarge.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )

                if (items.isEmpty()) {
                    NornirCard(
                        contentPadding = PaddingValues(16.dp),
                        onClick = { showExercisePicker = true }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.AddCircle, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(26.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("从动作库挑选动作", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("也可直接点上方模板一键套用，再行内调整。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    NornirCard(contentPadding = PaddingValues(0.dp)) {
                        items.forEachIndexed { idx, item ->
                            if (idx > 0) {
                                HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                            }
                            InlineTaskItemRow(
                                item = item,
                                canMoveUp = idx > 0,
                                canMoveDown = idx < items.lastIndex,
                                showReorder = items.size > 1,
                                onUpdateItem = { updated -> items[idx] = updated },
                                onMoveUp = {
                                    val moved = items.removeAt(idx)
                                    items.add(idx - 1, moved)
                                },
                                onMoveDown = {
                                    val moved = items.removeAt(idx)
                                    items.add(idx + 1, moved)
                                },
                                onRemove = { items.removeAt(idx) }
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showExercisePicker = true }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.AddCircle, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(20.dp))
                            Text("继续添加动作", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = NornirColors.TrainAccent)
                        }
                    }

                    Text(
                        trPick("展开可逐组调整重量和次数，修改仅影响本场。", "展開可逐組調整重量和次數。", "Expand to edit each set in this session.", "各セットの重量・回数を編集できます。"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                Spacer(Modifier.height(12.dp))
            }

            // Fixed Bottom CTA
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding()
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (hasActiveSessionElsewhere) {
                    Text(
                        trPick("另一场训练正在进行，可先保存本场计划", "另一場訓練進行中，可先儲存本場計畫", "Another session is active. Save this one for later.", "他のトレーニング中のため、予定として保存できます。"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                }
                Button(
                    enabled = items.isNotEmpty(),
                    onClick = { confirm(start = !hasActiveSessionElsewhere) },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NornirColors.TrainFilledAccent,
                        contentColor = Color.White,
                        disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .height(52.dp)
                ) {
                    Text(
                        if (hasActiveSessionElsewhere) trPick("仅保存计划", "僅儲存計畫", "Save plan only", "予定のみ保存") else trPick("开始本场", "開始本場", "Start session", "この回を開始"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    if (showExercisePicker) {
        SessionExercisePickerSheet(
            categories = categories.filter { !it.isArchived },
            equipments = equipments.filter { !it.isArchived },
            allLogs = allLogs,
            allowsMultiSelect = true,
            onSelectMultiple = { selected ->
                items.addAll(selected.map { WorkoutPlanResolver.buildSessionItem(it, allLogs) })
                if (title.isBlank() && selected.isNotEmpty()) {
                    title = if (selected.size == 1) selected.first().name else "自由力量训练"
                }
                showExercisePicker = false
            },
            onDismiss = { showExercisePicker = false }
        )
    }

    pendingTemplateChoice?.let { tpl ->
        AlertDialog(
            onDismissRequest = { pendingTemplateChoice = null },
            title = { Text("导入「${tpl.name}」") },
            text = { Text("当前已有 ${items.size} 个动作，请选择替换或追加。") },
            confirmButton = {
                TextButton(onClick = {
                    applyTemplate(tpl, replaceExisting = true)
                    pendingTemplateChoice = null
                }) { Text("替换当前清单", color = NornirColors.TrainAccent, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        applyTemplate(tpl, replaceExisting = false)
                        pendingTemplateChoice = null
                    }) { Text("追加动作") }
                    TextButton(onClick = { pendingTemplateChoice = null }) { Text("取消") }
                }
            }
        )
    }
}

@Composable
private fun InlineTaskItemRow(
    item: WorkoutSessionItem,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    showReorder: Boolean,
    onUpdateItem: (WorkoutSessionItem) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    var expanded by remember(item.id) { mutableStateOf(item.rows.distinct().size > 1) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                item.equipmentName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (item.phase != WorkoutPhase.STRENGTH) {
                Surface(color = NornirColors.TrainAccent.copy(alpha = 0.12f), shape = CircleShape) {
                    Text(
                        item.phase.title,
                        style = MaterialTheme.typography.labelSmall,
                        color = NornirColors.TrainAccent,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            if (showReorder) {
                IconButton(enabled = canMoveUp, onClick = onMoveUp, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "上移", tint = if (canMoveUp) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.size(15.dp))
                }
                IconButton(enabled = canMoveDown, onClick = onMoveDown, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "下移", tint = if (canMoveDown) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.size(15.dp))
                }
            }
            IconButton(onClick = onRemove, modifier = Modifier.size(26.dp)) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "移除", tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
            }
        }

        if (item.isTimed) {
            val mins = (item.rows.firstOrNull()?.weight ?: 20.0).roundToInt()
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("目标时长", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                CompactStepperPill(
                    label = if (mins > 0) "$mins 分钟" else "仅打卡",
                    canDecrease = mins > 0,
                    canIncrease = mins < 180,
                    onDecrease = {
                        val next = (mins - 5).coerceAtLeast(0).toDouble()
                        onUpdateItem(item.copy(rows = listOf(WorkoutSessionRow(next, 1))))
                    },
                    onIncrease = {
                        val next = (mins + 5).coerceAtMost(180).toDouble()
                        onUpdateItem(item.copy(rows = listOf(WorkoutSessionRow(next, 1))))
                    }
                )
            }
        } else {
            val rows = item.rows
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { expanded = !expanded }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(item.compactTargetLabel, style = MaterialTheme.typography.bodyMedium.tabular(), modifier = Modifier.weight(1f))
                Text(trPick("逐组调整", "逐組調整", "Edit sets", "セット編集"), style = MaterialTheme.typography.labelLarge, color = NornirColors.TrainAccent)
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = NornirColors.TrainAccent)
            }
            if (expanded) {
                rows.forEachIndexed { index, row ->
                    fun update(value: WorkoutSessionRow) {
                        onUpdateItem(item.copy(rows = rows.toMutableList().apply { set(index, value) }))
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            trPick("第 ${index + 1} 组", "第 ${index + 1} 組", "Set ${index + 1}", "${index + 1} 組"),
                            style = MaterialTheme.typography.labelMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.weight(1f))
                        var input by remember(item.id, index) { mutableStateOf(row.weight.toBigDecimal().stripTrailingZeros().toPlainString()) }
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = CircleShape) {
                            Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                BasicTextField(
                                    value = input,
                                    onValueChange = { raw ->
                                        val text = raw.replace(',', '.')
                                        val value = text.ifEmpty { "0" }.toDoubleOrNull()
                                        if (value != null && value.isFinite() && value >= 0.0) {
                                            input = text
                                            update(row.copy(weight = value))
                                        }
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    cursorBrush = SolidColor(NornirColors.TrainAccent),
                                    textStyle = MaterialTheme.typography.labelLarge.tabular().copy(
                                        textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    modifier = Modifier.width(46.dp)
                                )
                                Text(item.unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        CompactStepperPill(
                            label = "${row.reps} ${tr("次")}",
                            canDecrease = row.reps > 1, canIncrease = row.reps < 50,
                            onDecrease = { update(row.copy(reps = row.reps - 1)) },
                            onIncrease = { update(row.copy(reps = row.reps + 1)) }
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(trPick("调整组数", "調整組數", "Sets", "セット数"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    CompactStepperPill(
                        label = "${rows.size} ${tr("组")}",
                        canDecrease = rows.size > 1, canIncrease = rows.size < 10,
                        onDecrease = { onUpdateItem(item.copy(rows = rows.dropLast(1))) },
                        onIncrease = { onUpdateItem(item.copy(rows = rows + (rows.lastOrNull() ?: WorkoutSessionRow()))) }
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactStepperPill(
    label: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = CircleShape) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(enabled = canDecrease, onClick = onDecrease, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.Remove, contentDescription = "减少", tint = if (canDecrease) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.size(14.dp))
            }
            Text(label, style = MaterialTheme.typography.labelMedium.tabular(), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 4.dp))
            IconButton(enabled = canIncrease, onClick = onIncrease, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.Add, contentDescription = "增加", tint = if (canIncrease) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.size(14.dp))
            }
        }
    }
}

// MARK: - 2. Weekly Plan Editor Sheet (Zero Sub-Modal Popups — Inline DropdownMenus!)

internal data class DayPlanDraft(
    val title: String = "",
    val templateKey: String? = null,
    val isRestDay: Boolean = false
) {
    fun entry(date: LocalDate, repeats: Boolean, existing: List<WeeklyPlanEntryEntity>): WeeklyPlanEntryEntity {
        val week = DayKeyFormatter.weekStartKey(date)
        val day = date.dayOfWeek.value
        val previous = existing.firstOrNull { it.weekStartKey == week && it.weekday == day && it.repeatsWeekly == repeats }
        return (previous ?: WeeklyPlanEntryEntity(weekStartKey = week, weekday = day, repeatsWeekly = repeats)).copy(
            title = if (isRestDay) "" else title, templateKey = if (isRestDay) null else templateKey,
            isRestDay = isRestDay, updatedAt = System.currentTimeMillis()
        )
    }

    val displayText: String
        get() = when {
            isRestDay -> "休息"
            title.trim().isEmpty() -> "未安排"
            else -> title.trim()
        }
}

internal fun weeklyDayLocked(sessions: List<WorkoutSessionEntity>, hasLogs: Boolean, repeating: Boolean): Boolean =
    !repeating && (sessions.size > 1 || hasLogs || sessions.any { it.status != WorkoutSessionStatus.PLANNED })

private data class DayActualInfo(
    val isInProgress: Boolean = false,
    val isCompleted: Boolean = false,
    val title: String = "",
    val detail: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeeklyPlanEditorSheet(
    referenceDate: LocalDate,
    templates: List<WorkoutTemplateEntity>,
    existingEntries: List<WeeklyPlanEntryEntity>,
    allSessions: List<WorkoutSessionEntity>,
    allLogs: List<WorkoutSetLogEntity>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val weekDates = remember(referenceDate) { DayKeyFormatter.weekDates(referenceDate) }
    val byDay = remember(allSessions) { allSessions.groupBy { it.dayKey } }
    val loggedDays = remember(allLogs) { allLogs.map { it.dayKey }.toSet() }
    val templatesByKey = remember(templates) { templates.associateBy { it.remoteKey } }

    fun dayActualInfo(dk: String): DayActualInfo {
        val daySessions = byDay[dk].orEmpty()
        if (daySessions.size > 1) {
            return DayActualInfo(
                title = "${daySessions.size} 场独立训练",
                detail = "请在训练页逐场调整"
            )
        }
        daySessions.firstOrNull { it.status == WorkoutSessionStatus.IN_PROGRESS }?.let { active ->
            return DayActualInfo(
                isInProgress = true,
                title = active.title.trim().ifEmpty { "训练中" },
                detail = "进行中"
            )
        }
        val completed = daySessions.filter { it.status == WorkoutSessionStatus.COMPLETED }
        if (completed.isNotEmpty()) {
            val t = if (completed.size == 1) completed[0].title.trim() else ""
            return DayActualInfo(
                isCompleted = true,
                title = t.ifEmpty { "已完成" },
                detail = if (completed.size > 1) "完成 ${completed.size} 场" else "已完成"
            )
        }
        val dayLogs = allLogs.filter { it.dayKey == dk }
        if (dayLogs.isNotEmpty()) {
            val actionCount = dayLogs.map { it.equipmentNameSnapshot }.toSet().size
            return DayActualInfo(
                isCompleted = true,
                title = "计划外已练",
                detail = "$actionCount 动作"
            )
        }
        return DayActualInfo()
    }

    var repeatsWeekly by remember { mutableStateOf(false) }

    fun isLockedInCurrentScope(dk: String) = weeklyDayLocked(byDay[dk].orEmpty(), dk in loggedDays, repeatsWeekly)

    // Only explicit choices enter the write set. Single-day titles and counts are display-only.
    var drafts by remember(referenceDate) { mutableStateOf(emptyMap<Int, DayPlanDraft>()) }
    var clearThisWeek by remember(referenceDate) { mutableStateOf(false) }
    val sourceEntries = remember(existingEntries, repeatsWeekly) {
        if (repeatsWeekly) existingEntries.filter { it.repeatsWeekly } else existingEntries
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
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("取消", color = MaterialTheme.colorScheme.onSurface) }
                Text("编辑周计划", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                TextButton(
                    onClick = {
                        scope.launch {
                            val dao = app.database.workoutDao()
                            app.database.withTransaction {
                                weekDates.forEach { date ->
                                    val day = DayKeyFormatter.dayKey(date)
                                    if (isLockedInCurrentScope(day)) return@forEach
                                    val choice = drafts[date.dayOfWeek.value]
                                        ?: if (clearThisWeek && !repeatsWeekly) DayPlanDraft() else return@forEach
                                    val entry = choice.entry(date, repeatsWeekly, existingEntries)
                                    val sessions = byDay[day].orEmpty()
                                    if (repeatsWeekly) {
                                        if (sessions.isEmpty()) dao.deleteSingleWeekOverrides(entry.weekStartKey, entry.weekday)
                                    } else {
                                        sessions.singleOrNull()?.takeIf { it.status == WorkoutSessionStatus.PLANNED }?.let { dao.deleteSession(it) }
                                    }
                                    dao.upsertWeeklyPlan(entry)
                                }
                            }
                            com.nornir.app.widget.NornirAppWidgetProvider.refreshAll(context)
                            onDismiss()
                        }
                    }
                ) {
                    Text("保存", fontWeight = FontWeight.Bold, color = NornirColors.TrainAccent)
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .nestedScroll(scrollBlocker)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(DayKeyFormatter.weekRangeFullLabel(referenceDate), style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)

                // 1-Tap Quick Presets Row
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WeeklyPresetChip("新手三练 · 一三五全身", NornirColors.TrainAccent) {
                        val beginner = templates.firstOrNull { it.remoteKey == "tpl-preset-beginner-fullbody" } ?: templates.firstOrNull()
                        val planTitle = beginner?.name ?: "新手全身入门"
                        val planKey = beginner?.remoteKey ?: "tpl-preset-beginner-fullbody"
                        val mutable = drafts.toMutableMap()
                        weekDates.forEachIndexed { idx, date ->
                            val wd = idx + 1
                            if (isLockedInCurrentScope(DayKeyFormatter.dayKey(date))) return@forEachIndexed
                            mutable[wd] = if (wd == 1 || wd == 3 || wd == 5) DayPlanDraft(planTitle, planKey, false) else DayPlanDraft("", null, true)
                        }
                        drafts = mutable
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    WeeklyPresetChip("推拉腿三分化", NornirColors.TrainAccent) {
                        val push = templates.firstOrNull { it.remoteKey == "tpl-preset-push" }
                        val pull = templates.firstOrNull { it.remoteKey == "tpl-preset-pull" }
                        val legs = templates.firstOrNull { it.remoteKey == "tpl-preset-legs" }
                        val mutable = drafts.toMutableMap()
                        weekDates.forEachIndexed { idx, date ->
                            val wd = idx + 1
                            if (isLockedInCurrentScope(DayKeyFormatter.dayKey(date))) return@forEachIndexed
                            mutable[wd] = when (wd) {
                                1 -> DayPlanDraft(push?.name ?: "胸 + 三头", push?.remoteKey ?: "tpl-preset-push", false)
                                3 -> DayPlanDraft(pull?.name ?: "背 + 二头", pull?.remoteKey ?: "tpl-preset-pull", false)
                                5 -> DayPlanDraft(legs?.name ?: "下肢练腿", legs?.remoteKey ?: "tpl-preset-legs", false)
                                else -> DayPlanDraft("", null, true)
                            }
                        }
                        drafts = mutable
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    WeeklyPresetChip("清空本周", NornirColors.Coral) {
                        repeatsWeekly = false
                        clearThisWeek = true
                        drafts = emptyMap()
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }

                // Inline DropdownMenu per day (Zero 7-modal jumping!)
                NornirCard(contentPadding = PaddingValues(0.dp)) {
                    weekDates.forEachIndexed { idx, date ->
                        val wd = idx + 1
                        val dk = DayKeyFormatter.dayKey(date)
                        val actual = dayActualInfo(dk)
                        val isLocked = isLockedInCurrentScope(dk)
                        val choice = drafts[wd] ?: if (clearThisWeek && !repeatsWeekly) DayPlanDraft() else null
                        val planned = byDay[dk]?.singleOrNull()?.takeIf { !repeatsWeekly && it.status == WorkoutSessionStatus.PLANNED && choice == null }
                        val weekly = WorkoutPlanResolver.resolveWeeklyEntry(date, sourceEntries)
                        val draft = choice ?: weekly?.let { DayPlanDraft(it.title, it.templateKey, it.isRestDay) } ?: DayPlanDraft()
                        val label = planned?.let { it.title.ifBlank { templatesByKey[it.templateKey]?.name ?: "单日训练" } } ?: draft.displayText
                        var menuOpen by remember { mutableStateOf(false) }

                        if (idx > 0) HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))

                        Box {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isLocked) { menuOpen = true }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(DayKeyFormatter.weekdayFullLabel(wd), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, modifier = Modifier.width(38.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text("${date.dayOfMonth}日", style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (repeatsWeekly && (actual.isCompleted || actual.isInProgress)) {
                                        Text(
                                            if (actual.isInProgress) "本周训练中" else "本周已练",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NornirColors.TrainAccent
                                        )
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                if (isLocked) {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            actual.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        actual.detail?.let { det ->
                                            Text(
                                                det,
                                                style = MaterialTheme.typography.labelSmall.tabular(),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                            )
                                        }
                                    }
                                    Icon(Icons.Rounded.Lock, contentDescription = "单独管理", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                } else {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            label,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = if (planned == null && draft.templateKey == null) FontWeight.Normal else FontWeight.Medium,
                                            color = if (planned == null && draft.templateKey == null) MaterialTheme.colorScheme.onSurfaceVariant else NornirColors.TrainAccent
                                        )
                                        if (planned != null) {
                                            Text(
                                                "单日排期 · ${planned.decodedItems().size} 个动作",
                                                style = MaterialTheme.typography.labelSmall.tabular(),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), modifier = Modifier.size(18.dp))
                                }
                            }

                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                templates.forEach { tpl ->
                                    DropdownMenuItem(
                                        text = { Text(tpl.name) },
                                        trailingIcon = if (!draft.isRestDay && planned == null && draft.templateKey == tpl.remoteKey) {
                                            { Icon(Icons.Rounded.Check, contentDescription = null, tint = NornirColors.TrainAccent) }
                                        } else null,
                                        onClick = {
                                            drafts = drafts.toMutableMap().apply { put(wd, DayPlanDraft(tpl.name, tpl.remoteKey, false)) }
                                            menuOpen = false
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    )
                                }
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("设为休息日") },
                                    trailingIcon = if (draft.isRestDay) {
                                        { Icon(Icons.Rounded.Check, contentDescription = null, tint = NornirColors.TrainAccent) }
                                    } else null,
                                    onClick = {
                                        drafts = drafts.toMutableMap().apply { put(wd, DayPlanDraft("", null, true)) }
                                        menuOpen = false
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (repeatsWeekly) "结束每周重复" else "清除本周安排", color = NornirColors.Coral) },
                                    onClick = {
                                        drafts = drafts.toMutableMap().apply { put(wd, DayPlanDraft()) }
                                        menuOpen = false
                                    }
                                )
                            }
                        }
                    }
                }

                Text(
                    if (repeatsWeekly) {
                        "每周重复只调整排期，已单独保存的训练不会被替换。"
                    } else {
                        "同日多场请在训练页逐场调整。替换单场待开始计划会同步更新当天安排。清空本周不影响以后的重复计划。"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding()
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    SegmentedButton(
                        selected = !repeatsWeekly,
                        onClick = { repeatsWeekly = false },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        icon = {}
                    ) { Text("仅本周") }
                    SegmentedButton(
                        selected = repeatsWeekly,
                        onClick = { repeatsWeekly = true },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        icon = {}
                    ) { Text("每周重复") }
                }
            }
        }
    }
}

@Composable
private fun WeeklyPresetChip(title: String, tint: Color, onClick: () -> Unit) {
    Surface(
        color = tint.copy(alpha = 0.11f),
        shape = CircleShape,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

// MARK: - 3. Monthly History Calendar Sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthlyHistorySheet(
    selectedDate: LocalDate,
    completedDayKeys: Set<String>,
    legacyDayKeys: Set<String>,
    onSelectDate: (LocalDate) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var displayedMonth by remember { mutableStateOf(YearMonth.from(selectedDate)) }
    val today = remember { LocalDate.now() }
    val selectedKey = DayKeyFormatter.dayKey(selectedDate)

    val monthTrainedCount = remember(displayedMonth, completedDayKeys, legacyDayKeys) {
        val prefix = DayKeyFormatter.monthPrefix(displayedMonth)
        (completedDayKeys + legacyDayKeys).count { it.startsWith(prefix) }
    }

    NornirModalSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(DayKeyFormatter.monthTitle(displayedMonth), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text("本月已练 $monthTrainedCount 天", style = MaterialTheme.typography.bodySmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { onSelectDate(today); onDismiss() }) {
                    Text("今天", color = NornirColors.TrainAccent, fontWeight = FontWeight.SemiBold)
                }
                IconButton(onClick = { displayedMonth = displayedMonth.minusMonths(1) }) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "上一月", tint = MaterialTheme.colorScheme.onSurface)
                }
                IconButton(onClick = { displayedMonth = displayedMonth.plusMonths(1) }) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "下一月", tint = MaterialTheme.colorScheme.onSurface)
                }
            }

            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        listOf("一", "二", "三", "四", "五", "六", "日").forEach { wd ->
                            Text(wd, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                        }
                    }
                    val cells = remember(displayedMonth) { DayKeyFormatter.monthDates(displayedMonth) }
                    cells.chunked(7).forEach { week ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            for (i in 0 until 7) {
                                val date = week.getOrNull(i)
                                if (date == null) {
                                    Spacer(Modifier.weight(1f).height(44.dp))
                                } else {
                                    val dk = DayKeyFormatter.dayKey(date)
                                    val isSel = dk == selectedKey
                                    val isToday = date == today
                                    val isTrained = dk in completedDayKeys || dk in legacyDayKeys
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onSelectDate(date); onDismiss() }
                                            .padding(vertical = 3.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(CircleShape)
                                                .background(if (isSel) NornirColors.TrainFilledAccent else Color.Transparent)
                                                .then(if (isToday && !isSel) Modifier.border(1.5.dp, NornirColors.TrainAccent, CircleShape) else Modifier),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                date.dayOfMonth.toString(),
                                                style = MaterialTheme.typography.bodySmall.tabular(),
                                                fontWeight = if (isSel || isToday) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (isSel) Color.White else MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                        Box(modifier = Modifier.height(10.dp), contentAlignment = Alignment.Center) {
                                            if (isTrained) {
                                                Icon(Icons.Rounded.Check, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(10.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

// MARK: - 4. Template Manager Sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplateManagerSheet(
    templates: List<WorkoutTemplateEntity>,
    onCreateTemplate: () -> Unit,
    onEditTemplate: (WorkoutTemplateEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val scrollBlocker = rememberSheetBodyScrollBlocker()
    var templatePendingDelete by remember { mutableStateOf<WorkoutTemplateEntity?>(null) }

    NornirModalSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.80f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("完成", color = MaterialTheme.colorScheme.onSurface) }
                Text("训练模板", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                TextButton(onClick = { onDismiss(); onCreateTemplate() }) {
                    Text("新建", fontWeight = FontWeight.SemiBold, color = NornirColors.TrainAccent)
                }
            }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
            ) {
                Column(
                    modifier = Modifier
                        .nestedScroll(scrollBlocker)
                        .verticalScroll(rememberScrollState())
                ) {
                    templates.forEachIndexed { idx, tpl ->
                        val count = remember(tpl.itemsJson) { tpl.decodedItems().size }
                        if (idx > 0) HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onDismiss(); onEditTemplate(tpl) }
                                .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(tpl.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                Text(tpl.subtitle.ifBlank { "$count 个动作" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("$count 动作", style = MaterialTheme.typography.labelMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            IconButton(
                                onClick = { templatePendingDelete = tpl },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "删除模板",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    templatePendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { templatePendingDelete = null },
            title = { Text("删除训练模板？") },
            text = { Text("确认删除「${target.name}」吗？已有训练记录不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    val toDel = target
                    templatePendingDelete = null
                    scope.launch { app.database.workoutTemplateDao().deleteTemplate(toDel) }
                }) { Text("删除", color = NornirColors.Coral, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { templatePendingDelete = null }) { Text("取消") }
            }
        )
    }
}

// MARK: - 5. Calendar-Week Workout Insights Sheet

private data class RecentExerciseItem(
    val key: String,
    val name: String,
    val unit: String,
    val best1RM: Double,
    val sessions: Int
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutInsightsSheet(
    referenceDate: LocalDate,
    allLogs: List<WorkoutSetLogEntity>,
    loads: List<MuscleRegionLoad>,
    onOpenExerciseHistory: (String, String, Color) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedCategoryKey by remember { mutableStateOf<String?>(null) }

    val weekLogs = remember(allLogs, referenceDate) {
        val start = DayKeyFormatter.weekStartDate(referenceDate)
        val startMs = DayKeyFormatter.startOfDayMillis(start)
        val endMs = DayKeyFormatter.startOfDayMillis(start.plusDays(7))
        allLogs.filter { it.performedAt in startMs until endMs }
    }

    val weeklyDays = remember(weekLogs) { weekLogs.map { it.dayKey }.toSet().size }
    val weeklyStrengthSets = remember(weekLogs) { weekLogs.count { it.phase == WorkoutPhase.STRENGTH } }
    val weeklyVolumeKg = remember(weekLogs) { weekLogs.sumOf { it.volumeInKg } }

    val recentExercises = remember(allLogs, selectedCategoryKey) {
        val order = LinkedHashSet<String>()
        val grouped = mutableMapOf<String, MutableList<WorkoutSetLogEntity>>()
        for (log in allLogs) {
            if (log.phase != WorkoutPhase.STRENGTH) continue
            if (selectedCategoryKey != null && log.categoryKeySnapshot != selectedCategoryKey) continue
            order.add(log.equipmentKey)
            grouped.getOrPut(log.equipmentKey) { mutableListOf() }.add(log)
        }
        order.take(10).mapNotNull { key ->
            val logs = grouped[key] ?: return@mapNotNull null
            val latest = logs.firstOrNull() ?: return@mapNotNull null
            val days = logs.map { it.dayKey }.toSet().size
            val best1RM = logs.maxOfOrNull { WorkoutAnalytics.estimated1RM(it.weight, it.reps) } ?: 0.0
            RecentExerciseItem(key, latest.equipmentNameSnapshot, latest.unit, best1RM, days)
        }
    }

    val scrollBlocker = rememberSheetBodyScrollBlocker()

    NornirModalSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.width(56.dp))
                Text("本周训练进度", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("完成", fontWeight = FontWeight.Bold, color = NornirColors.TrainAccent) }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .nestedScroll(scrollBlocker)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        InsightKpiCol("$weeklyDays 天", "训练天数", Modifier.weight(1f))
                        Box(Modifier.width(1.dp).height(30.dp).background(MaterialTheme.colorScheme.outlineVariant))
                        InsightKpiCol("$weeklyStrengthSets 组", "力量组数", Modifier.weight(1f))
                        Box(Modifier.width(1.dp).height(30.dp).background(MaterialTheme.colorScheme.outlineVariant))
                        InsightKpiCol(
                            if (weeklyVolumeKg > 0.0) "${weeklyVolumeKg.roundToInt()} kg" else "—",
                            "本周总容量",
                            Modifier.weight(1f)
                        )
                    }
                }

                WeeklyMuscleHeatmapCard(
                    loads = loads,
                    selectedCategoryKey = selectedCategoryKey,
                    onToggleCategory = { selectedCategoryKey = it },
                    title = "本周肌群热力图（${DayKeyFormatter.weekRangeLabel(referenceDate)}）",
                    onQuickTrainCategory = null
                )

                if (recentExercises.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (selectedCategoryKey == null) "近期动作" else "筛选肌群动作",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                            Column {
                                recentExercises.forEachIndexed { idx, item ->
                                    if (idx > 0) HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                onDismiss()
                                                onOpenExerciseHistory(item.key, item.name, NornirColors.TrainAccent)
                                            }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(item.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                                            Text("已练 ${item.sessions} 次", style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (item.best1RM > 0.0) {
                                            Text(
                                                "最佳 1RM ${WorkoutSetLogEntity.cleanNumber(item.best1RM)}${item.unit}",
                                                style = MaterialTheme.typography.labelMedium.tabular(),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Spacer(Modifier.width(4.dp))
                                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun InsightKpiCol(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(value, style = MaterialTheme.typography.titleMedium.tabular(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
