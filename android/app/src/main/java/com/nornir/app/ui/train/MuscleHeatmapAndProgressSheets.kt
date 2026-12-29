package com.nornir.app.ui.train

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.Canvas
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.nornir.app.ui.theme.NornirModalSheet
import com.nornir.app.ui.theme.rememberSheetBodyScrollBlocker
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nornir.app.data.local.WorkoutPhase
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.domain.BodyTrendPoint
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.domain.ExerciseProgressPoint
import com.nornir.app.domain.MuscleRegionLoad
import com.nornir.app.domain.WorkoutAnalytics
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.NornirEmptyState
import com.nornir.app.ui.theme.tabular
import kotlin.math.abs
import kotlin.math.roundToInt

// MARK: - Weekly Interactive Muscle Heatmap Card

@Composable
fun WeeklyMuscleHeatmapCard(
    loads: List<MuscleRegionLoad>,
    selectedCategoryKey: String?,
    onToggleCategory: (String?) -> Unit,
    title: String = "本周肌群热力图",
    onQuickTrainCategory: ((String) -> Unit)? = null
) {
    val haptic = LocalHapticFeedback.current
    val loadByKey = remember(loads) { loads.associateBy { it.categoryKey } }
    val totalSets = remember(loads) { loads.sumOf { it.setsCount } }
    val coveredCount = remember(loads) { loads.count { it.setsCount > 0 } }
    val activeLoad = selectedCategoryKey?.let { loadByKey[it] }

    NornirCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = if (totalSets > 0) "已覆盖 $coveredCount/6 大肌群 · 累计 $totalSets 组" else "开始力量训练后自动点亮对应肌群",
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (activeLoad != null && onQuickTrainCategory != null) {
                    val accent = NornirColors.categoryColor(activeLoad.colorToken)
                    Surface(
                        color = accent,
                        shape = CircleShape,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onQuickTrainCategory(activeLoad.categoryKey) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                            Text("练${activeLoad.title}", style = MaterialTheme.typography.labelMedium, color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Front & Back body figure
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnatomicalBodyFigure(
                        isFront = true,
                        loadByKey = loadByKey,
                        selectedCategoryKey = selectedCategoryKey,
                        modifier = Modifier.size(width = 64.dp, height = 122.dp)
                    )
                    AnatomicalBodyFigure(
                        isFront = false,
                        loadByKey = loadByKey,
                        selectedCategoryKey = selectedCategoryKey,
                        modifier = Modifier.size(width = 64.dp, height = 122.dp)
                    )
                }

                // Interactive 2x3 muscle region grid
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    loads.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            pair.forEach { region ->
                                val isSelected = selectedCategoryKey == region.categoryKey
                                val accent = NornirColors.categoryColor(region.colorToken)
                                val hasWork = region.setsCount > 0
                                val bg = when {
                                    isSelected -> accent
                                    hasWork -> accent.copy(alpha = 0.11f + region.intensity * 0.10f)
                                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(bg)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onToggleCategory(if (isSelected) null else region.categoryKey)
                                        }
                                        .padding(horizontal = 9.dp, vertical = 7.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .background(
                                                    if (isSelected) Color.White else if (hasWork) accent else Color.Gray.copy(alpha = 0.4f),
                                                    CircleShape
                                                )
                                        )
                                        Text(
                                            region.title,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = if (hasWork) "${region.setsCount} 组" else "未练",
                                        style = MaterialTheme.typography.labelSmall.tabular(),
                                        color = if (isSelected) Color.White.copy(alpha = 0.9f) else if (hasWork) accent else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (activeLoad != null) {
                val accent = NornirColors.categoryColor(activeLoad.colorToken)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = buildString {
                            append("${activeLoad.title}部近 7 天：${activeLoad.setsCount} 组")
                            if (activeLoad.totalVolume > 0) append(" · ${activeLoad.totalVolume.roundToInt()} kg")
                            append(" · ${activeLoad.statusLabel}")
                        },
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = accent,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "取消选中",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clickable { onToggleCategory(null) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AnatomicalBodyFigure(
    isFront: Boolean,
    loadByKey: Map<String, MuscleRegionLoad>,
    selectedCategoryKey: String?,
    modifier: Modifier = Modifier
) {
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f)

    fun colorFor(key: String): Color {
        val load = loadByKey[key] ?: return neutral
        val accent = NornirColors.categoryColor(load.colorToken)
        if (selectedCategoryKey == key) return accent
        if (load.setsCount == 0) return neutral
        return accent.copy(alpha = 0.32f + load.intensity * 0.63f)
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Canvas(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f

            // Head & Neck
            drawOval(neutral, Offset(cx - w * 0.11f, h * 0.02f), Size(w * 0.22f, h * 0.12f))
            drawRoundRect(neutral, Offset(cx - w * 0.055f, h * 0.135f), Size(w * 0.11f, h * 0.045f), CornerRadius(6f, 6f))

            // Shoulders
            val shoulderColor = colorFor("cat-shoulders")
            drawRoundRect(shoulderColor, Offset(cx - w * 0.36f, h * 0.175f), Size(w * 0.15f, h * 0.11f), CornerRadius(12f, 12f))
            drawRoundRect(shoulderColor, Offset(cx + w * 0.21f, h * 0.175f), Size(w * 0.15f, h * 0.11f), CornerRadius(12f, 12f))

            // Arms
            val armsColor = colorFor("cat-arms")
            drawRoundRect(armsColor, Offset(cx - w * 0.38f, h * 0.275f), Size(w * 0.12f, h * 0.18f), CornerRadius(10f, 10f))
            drawRoundRect(armsColor, Offset(cx + w * 0.26f, h * 0.275f), Size(w * 0.12f, h * 0.18f), CornerRadius(10f, 10f))
            drawRoundRect(armsColor.copy(alpha = armsColor.alpha * 0.78f), Offset(cx - w * 0.40f, h * 0.445f), Size(w * 0.10f, h * 0.15f), CornerRadius(8f, 8f))
            drawRoundRect(armsColor.copy(alpha = armsColor.alpha * 0.78f), Offset(cx + w * 0.30f, h * 0.445f), Size(w * 0.10f, h * 0.15f), CornerRadius(8f, 8f))

            if (isFront) {
                val chestColor = colorFor("cat-chest")
                drawRoundRect(chestColor, Offset(cx - w * 0.21f, h * 0.185f), Size(w * 0.195f, h * 0.13f), CornerRadius(10f, 10f))
                drawRoundRect(chestColor, Offset(cx + w * 0.015f, h * 0.185f), Size(w * 0.195f, h * 0.13f), CornerRadius(10f, 10f))
                drawRoundRect(colorFor("cat-core"), Offset(cx - w * 0.145f, h * 0.33f), Size(w * 0.29f, h * 0.195f), CornerRadius(12f, 12f))
            } else {
                val lats = Path().apply {
                    moveTo(cx - w * 0.22f, h * 0.185f)
                    lineTo(cx + w * 0.22f, h * 0.185f)
                    lineTo(cx + w * 0.17f, h * 0.43f)
                    lineTo(cx - w * 0.17f, h * 0.43f)
                    close()
                }
                drawPath(lats, colorFor("cat-back"))
                drawRoundRect(colorFor("cat-core"), Offset(cx - w * 0.14f, h * 0.44f), Size(w * 0.28f, h * 0.085f), CornerRadius(8f, 8f))
            }

            // Legs & Glutes
            val legsColor = colorFor("cat-legs")
            if (!isFront) {
                drawRoundRect(legsColor, Offset(cx - w * 0.20f, h * 0.535f), Size(w * 0.19f, h * 0.11f), CornerRadius(12f, 12f))
                drawRoundRect(legsColor, Offset(cx + w * 0.01f, h * 0.535f), Size(w * 0.19f, h * 0.11f), CornerRadius(12f, 12f))
            }
            val thighTop = if (isFront) h * 0.54f else h * 0.63f
            val thighH = if (isFront) h * 0.24f else h * 0.16f
            drawRoundRect(legsColor, Offset(cx - w * 0.205f, thighTop), Size(w * 0.17f, thighH), CornerRadius(12f, 12f))
            drawRoundRect(legsColor, Offset(cx + w * 0.035f, thighTop), Size(w * 0.17f, thighH), CornerRadius(12f, 12f))
            drawRoundRect(legsColor.copy(alpha = legsColor.alpha * 0.82f), Offset(cx - w * 0.19f, h * 0.80f), Size(w * 0.135f, h * 0.17f), CornerRadius(10f, 10f))
            drawRoundRect(legsColor.copy(alpha = legsColor.alpha * 0.82f), Offset(cx + w * 0.055f, h * 0.80f), Size(w * 0.135f, h * 0.17f), CornerRadius(10f, 10f))
        }
        Text(
            if (isFront) "正面" else "背面",
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        )
    }
}

// MARK: - Single Exercise History & Progress Curve Sheet

private enum class ExerciseChartMetric(val title: String) {
    MAX_WEIGHT("最大重量"),
    EST_1RM("估算 1RM"),
    VOLUME("单次容量")
}

private data class ExerciseSessionEntry(
    val dayKey: String,
    val logs: List<WorkoutSetLogEntity>,
    val maxWeight: Double,
    val volume: Double,
    val prevMaxWeight: Double?
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseHistorySheet(
    equipmentKey: String,
    equipmentName: String,
    accentColor: Color,
    allLogs: List<WorkoutSetLogEntity>,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var chartMetric by remember { mutableStateOf(ExerciseChartMetric.MAX_WEIGHT) }
    var selectedIdx by remember { mutableStateOf<Int?>(null) }

    val progression = remember(allLogs, equipmentKey) {
        WorkoutAnalytics.exerciseProgression(allLogs, equipmentKey)
    }

    val timedMatchedLogs = remember(allLogs, equipmentKey, equipmentName) {
        allLogs
            .filter { it.matchesEquipment(equipmentKey, equipmentName) && (it.phase != WorkoutPhase.STRENGTH || it.unit == "min") }
            .sortedByDescending { it.performedAt }
    }

    val sessionsDescending = remember(allLogs, equipmentKey) {
        val matching = allLogs.filter { it.equipmentKey == equipmentKey && it.phase == WorkoutPhase.STRENGTH }
        val byDay = matching.groupBy { it.dayKey }
        var lastMax: Double? = null
        val list = mutableListOf<ExerciseSessionEntry>()
        for (dk in byDay.keys.sorted()) {
            val dayLogs = byDay[dk].orEmpty().sortedBy { it.performedAt }
            val maxW = dayLogs.maxOfOrNull { it.weight } ?: 0.0
            val vol = dayLogs.sumOf { maxOf(0.0, it.weight) * maxOf(1, it.reps) }
            list.add(ExerciseSessionEntry(dk, dayLogs, maxW, vol, lastMax))
            lastMax = maxW
        }
        list.reversed()
    }

    val unitLabel = remember(allLogs, equipmentKey) {
        allLogs.firstOrNull { it.equipmentKey == equipmentKey && it.phase == WorkoutPhase.STRENGTH }?.unit ?: "kg"
    }

    fun metricVal(pt: ExerciseProgressPoint): Double = when (chartMetric) {
        ExerciseChartMetric.MAX_WEIGHT -> pt.maxWeight
        ExerciseChartMetric.EST_1RM -> pt.estimated1RM
        ExerciseChartMetric.VOLUME -> pt.totalVolume
    }

    val chartPoints = remember(progression, chartMetric) {
        progression.map { pt ->
            val v = metricVal(pt)
            BodyTrendPoint(pt.dayKey, pt.epochMillis, v, v)
        }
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
                Spacer(Modifier.width(48.dp))
                Text(
                    equipmentName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center
                )
                TextButton(onClick = onDismiss) { Text("完成") }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .nestedScroll(scrollBlocker)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (progression.isEmpty() && timedMatchedLogs.isEmpty()) {
                    NornirEmptyState(
                        icon = Icons.AutoMirrored.Rounded.ShowChart,
                        tint = accentColor,
                        title = "暂无「$equipmentName」的历史记录",
                        subtitle = "完成该项目的任意一次训练、热身或拉伸记录后，这里会自动统计历史趋势并保留每次明细。"
                    )
                } else if (progression.isEmpty()) {
                    val totalMins = timedMatchedLogs.sumOf { it.durationMinutes }
                    val totalDist = timedMatchedLogs.sumOf { maxOf(0.0, it.distanceKm) }
                    val avgMins = if (timedMatchedLogs.isNotEmpty()) totalMins / timedMatchedLogs.size else 0.0

                    NornirCard(contentPadding = PaddingValues(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ExerciseKpiTile("累计打卡", "${timedMatchedLogs.size} 次", accentColor, Modifier.weight(1f))
                            ExerciseKpiTile("累计时长", "${WorkoutSetLogEntity.cleanNumber(totalMins)} 分钟", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                            if (totalDist > 0.0) {
                                ExerciseKpiTile("累计距离", "${WorkoutSetLogEntity.cleanNumber(totalDist)} km", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                            } else {
                                ExerciseKpiTile("平均单次", "${WorkoutSetLogEntity.cleanNumber(avgMins)} 分钟", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                            }
                        }
                    }

                    // Recent 14-session timed duration bar chart (matching iOS timedDurationChartCard)
                    val recentTimedBars = remember(timedMatchedLogs) {
                        timedMatchedLogs.take(14).reversed()
                    }
                    if (recentTimedBars.size >= 2) {
                        val maxDur = recentTimedBars.maxOfOrNull { it.durationMinutes }?.coerceAtLeast(1.0) ?: 1.0
                        NornirCard(contentPadding = PaddingValues(14.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("近期时长趋势", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.weight(1f))
                                    Text("最近 ${recentTimedBars.size} 次（分钟）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(100.dp)
                                ) {
                                    val n = recentTimedBars.size
                                    val gap = 6.dp.toPx()
                                    val barW = ((size.width - gap * (n - 1)) / n).coerceAtLeast(6f)
                                    recentTimedBars.forEachIndexed { idx, log ->
                                        val mins = log.durationMinutes.coerceAtLeast(0.0)
                                        val ratio = (mins / maxDur).toFloat().coerceIn(0f, 1f)
                                        val barH = if (mins > 0.0) maxOf(6.dp.toPx(), size.height * ratio) else 3.dp.toPx()
                                        val x = idx * (barW + gap)
                                        val isLatest = idx == n - 1
                                        drawRoundRect(
                                            color = if (isLatest) accentColor else accentColor.copy(alpha = 0.45f),
                                            topLeft = Offset(x, size.height - barH),
                                            size = Size(barW, barH),
                                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                        )
                                    }
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(recentTimedBars.first().dayKey.takeLast(5), style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(recentTimedBars.last().dayKey.takeLast(5), style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    NornirCard(contentPadding = PaddingValues(14.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("历史打卡明细", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            timedMatchedLogs.take(30).forEachIndexed { idx, log ->
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(log.dayKey, style = MaterialTheme.typography.bodyMedium.tabular(), fontWeight = FontWeight.SemiBold)
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            DayKeyFormatter.timeString(log.performedAt),
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.weight(1f))
                                        Text(
                                            log.formattedSummary,
                                            style = MaterialTheme.typography.bodyMedium.tabular(),
                                            fontWeight = FontWeight.Bold,
                                            color = accentColor
                                        )
                                    }
                                    if (log.equipmentNameSnapshot != equipmentName) {
                                        Text("含：${log.equipmentNameSnapshot}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (log.note.isNotBlank()) {
                                        Text(log.note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val allTimeMaxW = progression.maxOf { it.maxWeight }
                    val allTime1RM = progression.maxOf { it.estimated1RM }
                    val allTimeVol = progression.maxOf { it.totalVolume }
                    val overallGain = if (progression.size >= 2) progression.last().maxWeight - progression.first().maxWeight else null

                    // 1. KPI Summary Card
                    NornirCard(contentPadding = PaddingValues(14.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("历史进步概览", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = accentColor)
                                Spacer(Modifier.weight(1f))
                                if (overallGain != null) {
                                    val sign = if (overallGain > 0) "+" else ""
                                    val color = if (overallGain > 0) NornirColors.TrainAccent else if (overallGain < 0) NornirColors.Amber else MaterialTheme.colorScheme.onSurfaceVariant
                                    Surface(color = color.copy(alpha = 0.12f), shape = CircleShape) {
                                        Text(
                                            "累计 $sign${WorkoutSetLogEntity.cleanNumber(overallGain)} $unitLabel",
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            fontWeight = FontWeight.Bold,
                                            color = color,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ExerciseKpiTile("历史最大重量", "${WorkoutSetLogEntity.cleanNumber(allTimeMaxW)} $unitLabel", accentColor, Modifier.weight(1f))
                                ExerciseKpiTile("估算最佳 1RM", "${WorkoutSetLogEntity.cleanNumber(allTime1RM)} $unitLabel", NornirColors.Amber, Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ExerciseKpiTile("单次最高容量", "${allTimeVol.roundToInt()} $unitLabel", NornirColors.Sky, Modifier.weight(1f))
                                ExerciseKpiTile("累计训练天数", "${progression.size} 次", NornirColors.TrainAccent, Modifier.weight(1f))
                            }
                        }
                    }

                    // 2. Interactive Line Chart Card
                    NornirCard(contentPadding = PaddingValues(14.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                ExerciseChartMetric.entries.forEachIndexed { idx, metric ->
                                    SegmentedButton(
                                        selected = chartMetric == metric,
                                        onClick = {
                                            chartMetric = metric
                                            selectedIdx = null
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(idx, ExerciseChartMetric.entries.size),
                                        icon = {}
                                    ) {
                                        Text(metric.title, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }

                            val activePt = selectedIdx?.let { progression.getOrNull(it) } ?: progression.last()
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (selectedIdx == null) "最近一次（${activePt.dayKey}）" else activePt.dayKey,
                                        style = MaterialTheme.typography.labelSmall.tabular(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "${WorkoutSetLogEntity.cleanNumber(metricVal(activePt))} $unitLabel" +
                                            if (activePt.bestSetLabel.isNotBlank()) " · 最佳组 ${activePt.bestSetLabel}" else "",
                                        style = MaterialTheme.typography.titleSmall.tabular(),
                                        fontWeight = FontWeight.Bold,
                                        color = accentColor
                                    )
                                }
                                Text("${activePt.setCount} 组", style = MaterialTheme.typography.labelMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }

                            InteractiveTrendLineChart(
                                points = chartPoints,
                                accentColor = accentColor,
                                showMovingAverage = false,
                                targetLineValue = null,
                                selectedIndex = selectedIdx,
                                onSelectIndex = { selectedIdx = it }
                            )
                        }
                    }

                    // 3. Session-by-Session History Breakdown
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("逐次训练历史记录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Text("共 ${sessionsDescending.size} 次", style = MaterialTheme.typography.labelMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    sessionsDescending.forEach { session ->
                        val delta = session.prevMaxWeight?.let { session.maxWeight - it }
                        val hasPR = session.logs.any { it.isPR }
                        NornirCard(contentPadding = PaddingValues(14.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(session.dayKey, style = MaterialTheme.typography.titleSmall.tabular(), fontWeight = FontWeight.Bold)
                                    if (hasPR) {
                                        Spacer(Modifier.width(6.dp))
                                        Surface(color = NornirColors.Amber.copy(alpha = 0.14f), shape = CircleShape) {
                                            Text(
                                                "PR",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = NornirColors.Amber,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.weight(1f))
                                    if (delta != null) {
                                        val label = when {
                                            abs(delta) < 0.05 -> "与上次持平"
                                            delta > 0 -> "↑ +${WorkoutSetLogEntity.cleanNumber(delta)} $unitLabel"
                                            else -> "↓ ${WorkoutSetLogEntity.cleanNumber(delta)} $unitLabel"
                                        }
                                        val color = when {
                                            abs(delta) < 0.05 -> MaterialTheme.colorScheme.onSurfaceVariant
                                            delta > 0 -> NornirColors.TrainAccent
                                            else -> NornirColors.Amber
                                        }
                                        Surface(color = color.copy(alpha = 0.12f), shape = CircleShape) {
                                            Text(
                                                label,
                                                style = MaterialTheme.typography.labelSmall.tabular(),
                                                fontWeight = FontWeight.SemiBold,
                                                color = color,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                session.logs.forEachIndexed { idx, log ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "第 ${idx + 1} 组",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.width(52.dp)
                                        )
                                        Text(
                                            log.formattedSummary,
                                            style = MaterialTheme.typography.bodyMedium.tabular(),
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Spacer(Modifier.weight(1f))
                                        if (log.weight > 0.0 && log.unit != "min") {
                                            val est = WorkoutAnalytics.estimated1RM(log.weight, log.reps)
                                            Text(
                                                "1RM ${WorkoutSetLogEntity.cleanNumber(est)}",
                                                style = MaterialTheme.typography.labelSmall.tabular(),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                if (session.volume > 0.0) {
                                    Text(
                                        "本次总容量 ${session.volume.roundToInt()} $unitLabel",
                                        style = MaterialTheme.typography.labelSmall.tabular(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.fillMaxWidth()
                                    )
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
private fun ExerciseKpiTile(
    title: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium.tabular(), fontWeight = FontWeight.Bold, color = tint)
    }
}
