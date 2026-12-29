package com.nornir.app.ui.train

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.nornir.app.ui.spend.DateTimePickerRow
import com.nornir.app.ui.theme.NornirModalSheet
import com.nornir.app.ui.theme.rememberSheetBodyScrollBlocker
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MonitorWeight
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.nornir.app.NornirApplication
import com.nornir.app.data.local.BodyFatEstimationMethod
import com.nornir.app.data.local.BodyMetricRecordEntity
import com.nornir.app.data.local.BodySex
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.data.prefs.NornirConfig
import com.nornir.app.domain.BodyCompositionAdvisor
import com.nornir.app.domain.BodyTrendPoint
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.NornirEmptyState
import com.nornir.app.ui.theme.tabular
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt

private enum class BodyChartMetric(val title: String) {
    WEIGHT("体重"),
    BODY_FAT("体脂率")
}

private enum class BodyChartRange(val title: String, val days: Long?) {
    WEEK("7天", 7L),
    MONTH("30天", 30L),
    QUARTER("90天", 90L),
    ALL("全部", null)
}

@Composable
fun BodyMetricsSection(
    selectedDate: LocalDate,
    allRecords: List<BodyMetricRecordEntity>,
    config: NornirConfig,
    onToggleWeightUnit: () -> Unit,
    onOpenLogWeight: () -> Unit,
    onOpenBodyFatEstimator: () -> Unit,
    onOpenProfileGoal: () -> Unit,
    onSelectRecordDetail: (BodyMetricRecordEntity) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var chartMetric by remember { mutableStateOf(BodyChartMetric.WEIGHT) }
    var chartRange by remember { mutableStateOf(BodyChartRange.MONTH) }
    var showMovingAverage by remember { mutableStateOf(true) }
    var selectedPointIdx by remember { mutableStateOf<Int?>(null) }

    val weightRecords = remember(allRecords) { allRecords.filter { it.hasWeight } }
    val bodyFatRecords = remember(allRecords) { allRecords.filter { it.hasBodyFat } }
    val latestW = weightRecords.firstOrNull()
    val prevW = weightRecords.getOrNull(1)
    val latestBF = bodyFatRecords.firstOrNull()

    val isJin = config.bodyWeightUnit == "jin"
    val unitSuffix = if (isJin) "斤" else "kg"
    val scaleFactor = if (isJin) 2.0 else 1.0

    val allPoints = remember(allRecords, chartMetric, scaleFactor) {
        when (chartMetric) {
            BodyChartMetric.WEIGHT -> BodyCompositionAdvisor.buildTrendPoints(
                records = allRecords,
                extractValue = { if (it.hasWeight) it.weightKg * scaleFactor else null },
                windowDays = 7
            )
            BodyChartMetric.BODY_FAT -> BodyCompositionAdvisor.buildTrendPoints(
                records = allRecords,
                extractValue = { if (it.hasBodyFat) it.bodyFatPercent else null },
                windowDays = 7
            )
        }
    }

    val visiblePoints = remember(allPoints, chartRange) {
        val days = chartRange.days ?: return@remember allPoints
        val cutoffMillis = DayKeyFormatter.startOfDayMillis(LocalDate.now().minusDays(days - 1))
        allPoints.filter { it.epochMillis >= cutoffMillis }
    }

    val chartAccent = if (chartMetric == BodyChartMetric.WEIGHT) NornirColors.TrainAccent else NornirColors.Sky
    val activePoint = selectedPointIdx?.let { visiblePoints.getOrNull(it) }

    if (allRecords.isEmpty()) {
        NornirCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "身体记录",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    Surface(
                        color = NornirColors.TrainAccent.copy(alpha = 0.12f),
                        shape = CircleShape,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleWeightUnit()
                            }
                    ) {
                        Text(
                            text = if (isJin) "单位：斤" else "单位：kg",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = NornirColors.TrainAccent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "从第一次称重开始",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "记录体重与体脂变化，自动生成 7 日平滑趋势线。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Button(
                    onClick = onOpenLogWeight,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = NornirColors.TrainFilledAccent, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("记体重", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }

                TextButton(
                    onClick = onOpenBodyFatEstimator,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp), tint = NornirColors.TrainAccent)
                    Spacer(Modifier.width(6.dp))
                    Text("估体脂（AI 拍照 / 九宫格 / 围度）", color = NornirColors.TrainAccent, fontWeight = FontWeight.Medium)
                }
            }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // 1. Hero Summary Card
        NornirCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "身体概览",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    Surface(
                        color = NornirColors.TrainAccent.copy(alpha = 0.12f),
                        shape = CircleShape,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleWeightUnit()
                            }
                    ) {
                        Text(
                            text = if (isJin) "单位：斤" else "单位：kg",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = NornirColors.TrainAccent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Weight tile
                    val weightDelta = if (latestW != null && prevW != null) {
                        (latestW.weightKg - prevW.weightKg) * scaleFactor
                    } else null

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .clickable { onOpenLogWeight() }
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "最新体重",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(verticalAlignment = Alignment.Bottom) {
                            if (latestW != null) {
                                Text(
                                    text = String.format(Locale.US, "%.1f", latestW.displayWeight(config.bodyWeightUnit)),
                                    style = MaterialTheme.typography.headlineMedium.tabular(),
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = unitSuffix,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 4.dp)
                                )
                            } else {
                                Text(
                                    text = "未记录",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (weightDelta != null) {
                            val sign = if (weightDelta > 0) "+" else ""
                            val deltaColor = when {
                                abs(weightDelta) < 0.05 -> MaterialTheme.colorScheme.onSurfaceVariant
                                weightDelta < 0 -> NornirColors.TrainAccent
                                else -> NornirColors.Amber
                            }
                            Text(
                                text = String.format(Locale.US, "较上次 %s%.1f %s", sign, weightDelta, unitSuffix),
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = deltaColor
                            )
                        } else {
                            val prompt = if (selectedDate == LocalDate.now()) {
                                "点击记今日体重"
                            } else {
                                "点击记 ${DayKeyFormatter.shortDateTitle(selectedDate)} 体重"
                            }
                            Text(
                                text = prompt,
                                style = MaterialTheme.typography.labelSmall,
                                color = NornirColors.TrainAccent
                            )
                        }
                    }

                    // Body Fat tile
                    val matchedTier = latestBF?.let {
                        BodyCompositionAdvisor.matchedTier(it.bodyFatPercent, config.bodySex)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .clickable { onOpenBodyFatEstimator() }
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "估算体脂率",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(verticalAlignment = Alignment.Bottom) {
                            if (latestBF != null) {
                                Text(
                                    text = String.format(Locale.US, "%.1f", latestBF.bodyFatPercent),
                                    style = MaterialTheme.typography.headlineMedium.tabular(),
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.width(2.dp))
                                Text(
                                    text = "%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 4.dp)
                                )
                            } else {
                                Text(
                                    text = "去测体脂",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = NornirColors.Sky
                                )
                            }
                        }
                        Text(
                            text = latestBF?.bodyFatTierTitle?.takeIf { it.isNotBlank() }
                                ?: matchedTier?.title
                                ?: "拍照 AI / 九宫格对照",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = matchedTier?.let { NornirColors.categoryColor(it.colorToken) }
                                ?: MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // BMI + Target Weight strip
                val bmiVal = latestW?.let { BodyCompositionAdvisor.bmi(it.weightKg, config.bodyHeightCm) }
                if (bmiVal != null || config.targetWeightKg > 0.0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (bmiVal != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("BMI", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(String.format(Locale.US, "%.1f", bmiVal), style = MaterialTheme.typography.labelMedium.tabular(), fontWeight = FontWeight.Bold)
                                Surface(color = NornirColors.TrainAccent.copy(alpha = 0.12f), shape = CircleShape) {
                                    Text(
                                        BodyCompositionAdvisor.bmiStatusText(bmiVal),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = NornirColors.TrainAccent,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if (config.targetWeightKg > 0.0) {
                            val targetDisp = config.targetWeightKg * scaleFactor
                            val goalText = if (latestW != null) {
                                val diff = (latestW.weightKg - config.targetWeightKg) * scaleFactor
                                if (abs(diff) < 0.1) "已达目标"
                                else String.format(Locale.US, "目标 %.1f%s · 差 %.1f", targetDisp, unitSuffix, abs(diff))
                            } else {
                                String.format(Locale.US, "目标 %.1f %s", targetDisp, unitSuffix)
                            }
                            Text(
                                text = goalText,
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = onOpenLogWeight,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = NornirColors.TrainFilledAccent, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("记体重", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(
                        onClick = onOpenBodyFatEstimator,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp), tint = NornirColors.TrainAccent)
                        Spacer(Modifier.width(6.dp))
                        Text("估体脂", color = NornirColors.TrainAccent, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        // 2. Interactive Line Chart Card (2-Row Zero-Wrap Controls)
        NornirCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Row 1: Metric Segmented Picker + 7-day Moving Average toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.width(150.dp)) {
                        BodyChartMetric.entries.forEachIndexed { idx, metric ->
                            SegmentedButton(
                                selected = chartMetric == metric,
                                onClick = {
                                    chartMetric = metric
                                    selectedPointIdx = null
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                },
                                shape = SegmentedButtonDefaults.itemShape(idx, BodyChartMetric.entries.size),
                                icon = {}
                            ) {
                                Text(metric.title, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (visiblePoints.size >= 2) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            shape = CircleShape,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { showMovingAverage = !showMovingAverage }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .background(
                                            if (showMovingAverage) NornirColors.Amber else Color.Gray.copy(alpha = 0.4f),
                                            CircleShape
                                        )
                                )
                                Text("7日均线", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }

                // Row 2: 4 equal-width single-line range pills (NEVER wraps "30天"!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BodyChartRange.entries.forEach { range ->
                        val active = chartRange == range
                        Surface(
                            color = if (active) chartAccent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .clickable {
                                    chartRange = range
                                    selectedPointIdx = null
                                }
                        ) {
                            Text(
                                text = range.title,
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                val chartUnit = if (chartMetric == BodyChartMetric.WEIGHT) unitSuffix else "%"
                if (activePoint != null) {
                    Column {
                        Text(
                            activePoint.dayKey,
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.1f %s" + if (showMovingAverage && visiblePoints.size >= 2) " · 7日均线 %.1f%s" else "",
                                activePoint.value,
                                chartUnit,
                                activePoint.movingAverage,
                                chartUnit
                            ),
                            style = MaterialTheme.typography.titleSmall.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = chartAccent
                        )
                    }
                } else if (visiblePoints.size >= 2) {
                    val first = visiblePoints.first()
                    val last = visiblePoints.last()
                    val diff = last.value - first.value
                    val sign = if (diff > 0) "+" else ""
                    Column {
                        Text(
                            "${chartRange.title}变化（共 ${visiblePoints.size} 次）",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "%s%.1f %s · 均值 %.1f%s",
                                sign,
                                diff,
                                chartUnit,
                                last.movingAverage,
                                chartUnit
                            ),
                            style = MaterialTheme.typography.titleSmall.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = if (diff <= 0) NornirColors.TrainAccent else NornirColors.Amber
                        )
                    }
                } else if (visiblePoints.size == 1) {
                    val only = visiblePoints.first()
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(only.dayKey, style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            String.format(Locale.US, "%.1f %s", only.value, chartUnit),
                            style = MaterialTheme.typography.titleSmall.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = chartAccent
                        )
                    }
                }

                if (visiblePoints.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (allPoints.isNotEmpty()) "此时间段暂无${chartMetric.title}记录"
                            else if (chartMetric == BodyChartMetric.WEIGHT) "尚未记录体重" else "尚未记录体脂率",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                if (allPoints.isNotEmpty() && chartRange != BodyChartRange.ALL) {
                                    chartRange = BodyChartRange.ALL
                                } else if (chartMetric == BodyChartMetric.WEIGHT) {
                                    onOpenLogWeight()
                                } else {
                                    onOpenBodyFatEstimator()
                                }
                            }
                        ) {
                            Text(
                                if (allPoints.isNotEmpty() && chartRange != BodyChartRange.ALL) "查看全部"
                                else if (chartMetric == BodyChartMetric.WEIGHT) "去记录" else "去估算",
                                color = chartAccent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                } else {
                    InteractiveTrendLineChart(
                        points = visiblePoints,
                        accentColor = chartAccent,
                        showMovingAverage = showMovingAverage,
                        targetLineValue = if (chartMetric == BodyChartMetric.WEIGHT && config.targetWeightKg > 0.0) {
                            config.targetWeightKg * scaleFactor
                        } else null,
                        selectedIndex = selectedPointIdx,
                        onSelectIndex = { selectedPointIdx = it }
                    )
                    Text(
                        "按住左右滑动折线可查看每一天具体数值",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                    )
                }
            }
        }

        // 3. History List
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("近期身体记录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (allRecords.isNotEmpty()) {
                Text(
                    "共 ${allRecords.size} 条",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (allRecords.isEmpty()) {
            NornirEmptyState(
                icon = Icons.Rounded.MonitorWeight,
                tint = NornirColors.TrainAccent,
                title = "开始记录你的体重与体脂变化",
                subtitle = "记录每日体重自动生成 7 日趋势折线，配合拍照估脂直观追踪减脂/增肌成效。",
                actionTitle = "记录今日体重",
                onAction = onOpenLogWeight
            )
        } else {
            NornirCard(contentPadding = PaddingValues(14.dp)) {
                Column {
                    allRecords.take(25).forEachIndexed { idx, record ->
                        if (idx > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 8.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectRecordDetail(record) },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val photoFile = record.photoPath?.let { File(it) }?.takeIf { it.exists() }
                            if (photoFile != null) {
                                AsyncImage(
                                    model = photoFile,
                                    contentDescription = "体态记录照片",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                            } else {
                                val badgeTint = if (record.hasBodyFat) NornirColors.Sky else NornirColors.TrainAccent
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .background(badgeTint.copy(alpha = 0.12f), RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (record.hasBodyFat) Icons.Rounded.AutoAwesome else Icons.Rounded.MonitorWeight,
                                        contentDescription = null,
                                        tint = badgeTint,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (record.hasWeight) {
                                        Text(
                                            record.formattedWeight(config.bodyWeightUnit),
                                            style = MaterialTheme.typography.titleSmall.tabular(),
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    if (record.hasBodyFat) {
                                        Text(
                                            "体脂 ${record.formattedBodyFat}",
                                            style = MaterialTheme.typography.titleSmall.tabular(),
                                            fontWeight = FontWeight.SemiBold,
                                            color = NornirColors.Sky
                                        )
                                    }
                                }
                                Text(
                                    text = buildString {
                                        append(record.dayKey)
                                        if (record.bodyFatTierTitle.isNotBlank()) append(" · ${record.bodyFatTierTitle}")
                                        else if (record.note.isNotBlank()) append(" · ${record.note}")
                                    },
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (record.hasBodyFat) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                    shape = CircleShape
                                ) {
                                    Text(
                                        record.estimationMethod.badgeText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun InteractiveTrendLineChart(
    points: List<BodyTrendPoint>,
    accentColor: Color,
    showMovingAverage: Boolean,
    targetLineValue: Double?,
    selectedIndex: Int?,
    onSelectIndex: (Int?) -> Unit,
    modifier: Modifier = Modifier
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    val allValues = buildList {
        points.forEach {
            add(it.value)
            if (showMovingAverage) add(it.movingAverage)
        }
        if (targetLineValue != null) add(targetLineValue)
    }
    val rawMin = allValues.minOrNull() ?: 0.0
    val rawMax = allValues.maxOrNull() ?: 100.0
    val span = max(rawMax - rawMin, 2.0)
    val minY = max(0.0, rawMin - span * 0.2)
    val maxY = rawMax + span * 0.2
    val rangeY = max(0.5, maxY - minY)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left Y-axis numeric labels
            Column(
                modifier = Modifier
                    .height(175.dp)
                    .width(38.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(String.format(Locale.US, "%.1f", maxY), style = MaterialTheme.typography.labelSmall.tabular(), color = labelColor)
                Text(String.format(Locale.US, "%.1f", (maxY + minY) / 2.0), style = MaterialTheme.typography.labelSmall.tabular(), color = labelColor)
                Text(String.format(Locale.US, "%.1f", minY), style = MaterialTheme.typography.labelSmall.tabular(), color = labelColor)
            }

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(175.dp)
                    .pointerInput(points) {
                        detectTapGestures { offset ->
                            if (points.isEmpty()) return@detectTapGestures
                            val idx = if (points.size == 1) 0 else {
                                ((offset.x / size.width.coerceAtLeast(1)) * (points.size - 1))
                                    .roundToInt()
                                    .coerceIn(0, points.lastIndex)
                            }
                            onSelectIndex(idx)
                        }
                    }
                    .pointerInput(points) {
                        detectHorizontalDragGestures { change, _ ->
                            if (points.isEmpty()) return@detectHorizontalDragGestures
                            val idx = if (points.size == 1) 0 else {
                                ((change.position.x / size.width.coerceAtLeast(1)) * (points.size - 1))
                                    .roundToInt()
                                    .coerceIn(0, points.lastIndex)
                            }
                            onSelectIndex(idx)
                        }
                    }
            ) {
                val w = size.width
                val h = size.height
                val padH = 12f
                val padV = 12f
                val chartW = (w - padH * 2).coerceAtLeast(1f)
                val chartH = (h - padV * 2).coerceAtLeast(1f)

                fun yFor(v: Double): Float {
                    val norm = ((v - minY) / rangeY).toFloat().coerceIn(0f, 1f)
                    return padV + chartH * (1f - norm)
                }

                fun xFor(idx: Int): Float {
                    if (points.size <= 1) return padH + chartW * 0.5f
                    return padH + chartW * (idx.toFloat() / (points.size - 1).toFloat())
                }

                // Horizontal grid lines
                for (i in 0..2) {
                    val gy = padV + chartH * (i / 2f)
                    drawLine(gridColor, Offset(padH, gy), Offset(w - padH, gy), strokeWidth = 1.5f)
                }

                // Target weight dashed line
                if (targetLineValue != null) {
                    val ty = yFor(targetLineValue)
                    drawLine(
                        color = NornirColors.TrainAccent.copy(alpha = 0.65f),
                        start = Offset(padH, ty),
                        end = Offset(w - padH, ty),
                        strokeWidth = 3f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
                    )
                }

                val offsets = points.mapIndexed { idx, pt -> Offset(xFor(idx), yFor(pt.value)) }

                // Area gradient
                if (offsets.size >= 2) {
                    val areaPath = Path().apply {
                        moveTo(offsets.first().x, padV + chartH)
                        offsets.forEach { lineTo(it.x, it.y) }
                        lineTo(offsets.last().x, padV + chartH)
                        close()
                    }
                    drawPath(
                        path = areaPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(accentColor.copy(alpha = 0.24f), accentColor.copy(alpha = 0.01f)),
                            startY = padV,
                            endY = padV + chartH
                        )
                    )

                    val linePath = Path().apply {
                        moveTo(offsets.first().x, offsets.first().y)
                        for (i in 1 until offsets.size) {
                            lineTo(offsets[i].x, offsets[i].y)
                        }
                    }
                    drawPath(
                        path = linePath,
                        color = accentColor,
                        style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                // 7-day moving average dashed curve
                if (showMovingAverage && points.size >= 2) {
                    val maPath = Path().apply {
                        points.forEachIndexed { idx, pt ->
                            val ox = xFor(idx)
                            val oy = yFor(pt.movingAverage)
                            if (idx == 0) moveTo(ox, oy) else lineTo(ox, oy)
                        }
                    }
                    drawPath(
                        path = maPath,
                        color = NornirColors.Amber.copy(alpha = 0.9f),
                        style = Stroke(
                            width = 4f,
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
                        )
                    )
                }

                // Selection crosshair + data points
                selectedIndex?.let { sel ->
                    if (sel in offsets.indices) {
                        val sx = offsets[sel].x
                        drawLine(labelColor.copy(alpha = 0.4f), Offset(sx, padV), Offset(sx, padV + chartH), strokeWidth = 2f)
                    }
                }

                offsets.forEachIndexed { idx, pt ->
                    val isSelected = idx == selectedIndex
                    drawCircle(
                        color = accentColor,
                        radius = if (isSelected) 11f else 6.5f,
                        center = pt
                    )
                    drawCircle(
                        color = Color.White,
                        radius = if (isSelected) 5f else 2.5f,
                        center = pt
                    )
                }
            }
        }

        // Bottom X-axis date hints
        if (points.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 38.dp, top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(points.first().dayKey.takeLast(5), style = MaterialTheme.typography.labelSmall.tabular(), color = labelColor)
                if (points.size >= 3) {
                    Text(points[points.size / 2].dayKey.takeLast(5), style = MaterialTheme.typography.labelSmall.tabular(), color = labelColor)
                }
                if (points.size >= 2) {
                    Text(points.last().dayKey.takeLast(5), style = MaterialTheme.typography.labelSmall.tabular(), color = labelColor)
                }
            }
        }
    }
}

// MARK: - Quick Log Weight Modal Sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogWeightSheet(
    targetDate: LocalDate,
    initialWeightKg: Double,
    config: NornirConfig,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var isJin by remember { mutableStateOf(config.bodyWeightUnit == "jin") }
    var displayWeight by remember {
        val base = if (initialWeightKg > 0.0) initialWeightKg else 70.0
        mutableDoubleStateOf(round((if (isJin) base * 2.0 else base) * 10.0) / 10.0)
    }
    var weightInputText by remember { mutableStateOf(String.format(Locale.US, "%.1f", displayWeight)) }
    var optionalBfText by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var recordedAtMillis by remember(targetDate) {
        mutableStateOf(DayKeyFormatter.combineDateWithCurrentTime(targetDate))
    }
    val scrollBlocker = rememberSheetBodyScrollBlocker()

    fun updateWeight(newVal: Double) {
        val clamped = round(newVal.coerceIn(20.0, 350.0) * 10.0) / 10.0
        displayWeight = clamped
        weightInputText = String.format(Locale.US, "%.1f", clamped)
    }

    NornirModalSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
        ) {
            // Sticky Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Text(
                    "记录体重",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.width(56.dp))
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .nestedScroll(scrollBlocker)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {

            NornirCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("体重数值", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.weight(1f))
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.width(120.dp)) {
                            listOf("kg" to false, "斤" to true).forEachIndexed { idx, (label, jin) ->
                                SegmentedButton(
                                    selected = isJin == jin,
                                    onClick = {
                                        if (isJin != jin) {
                                            isJin = jin
                                            updateWeight(if (jin) displayWeight * 2.0 else displayWeight / 2.0)
                                            scope.launch { app.configStore.setBodyWeightUnit(if (jin) "jin" else "kg") }
                                        }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(idx, 2),
                                    icon = {}
                                ) {
                                    Text(label, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val step = if (isJin) 0.2 else 0.1
                        IconButton(
                            onClick = {
                                updateWeight(displayWeight - step)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "减少体重")
                        }

                        OutlinedTextField(
                            value = weightInputText,
                            onValueChange = { txt ->
                                weightInputText = txt
                                txt.replace(',', '.').toDoubleOrNull()?.let { displayWeight = it }
                            },
                            singleLine = true,
                            suffix = { Text(if (isJin) "斤" else "kg") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            textStyle = MaterialTheme.typography.headlineMedium.tabular().copy(
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            ),
                            modifier = Modifier.weight(1f)
                        )

                        IconButton(
                            onClick = {
                                updateWeight(displayWeight + step)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "增加体重")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(-1.0, -0.5, 0.5, 1.0).forEach { delta ->
                            OutlinedButton(
                                onClick = {
                                    updateWeight(displayWeight + delta)
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(vertical = 6.dp)
                            ) {
                                Text(
                                    text = (if (delta > 0) "+" else "") + WorkoutSetLogEntity.cleanNumber(delta),
                                    style = MaterialTheme.typography.labelMedium.tabular()
                                )
                            }
                        }
                    }
                }
            }

            NornirCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DateTimePickerRow(
                        label = "记录时间",
                        epochMillis = recordedAtMillis,
                        onUpdateMillis = { recordedAtMillis = it }
                    )
                    OutlinedTextField(
                        value = optionalBfText,
                        onValueChange = { optionalBfText = it },
                        label = { Text("体脂率（选填 %）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("备注（选填，如：晨起空腹）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Button(
                onClick = {
                    val weightKg = if (isJin) displayWeight / 2.0 else displayWeight
                    val bf = optionalBfText.replace(',', '.').toDoubleOrNull()?.takeIf { it in 4.0..60.0 } ?: 0.0
                    val tier = if (bf > 0.0) BodyCompositionAdvisor.matchedTier(bf, config.bodySex) else null
                    val entity = BodyMetricRecordEntity(
                        recordedAt = recordedAtMillis,
                        dayKey = DayKeyFormatter.dayKey(recordedAtMillis),
                        weightKg = round(weightKg * 100.0) / 100.0,
                        bodyFatPercent = bf,
                        bodyFatRangeLabel = tier?.rangeLabel.orEmpty(),
                        bodyFatTierTitle = tier?.title.orEmpty(),
                        estimationMethodRaw = BodyFatEstimationMethod.MANUAL.rawValue,
                        note = note.trim(),
                        heightCm = config.bodyHeightCm
                    )
                    scope.launch {
                        app.database.bodyMetricDao().upsertRecord(entity)
                        onDismiss()
                    }
                },
                enabled = displayWeight > 0.0,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = NornirColors.TrainFilledAccent)
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("保存体重记录", fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(16.dp))
            }
        }
    }
}

// MARK: - Body Profile & Target Weight Sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BodyProfileGoalSheet(
    config: NornirConfig,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val scrollBlocker = rememberSheetBodyScrollBlocker()

    var sex by remember { mutableStateOf(config.bodySex) }
    var isJin by remember { mutableStateOf(config.bodyWeightUnit == "jin") }
    var heightText by remember { mutableStateOf(WorkoutSetLogEntity.cleanNumber(config.bodyHeightCm)) }
    var targetText by remember {
        mutableStateOf(
            if (config.targetWeightKg > 0.0) {
                String.format(Locale.US, "%.1f", if (isJin) config.targetWeightKg * 2.0 else config.targetWeightKg)
            } else ""
        )
    }

    NornirModalSheet(
        onDismissRequest = onDismiss
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Sticky Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Text(
                    "身体档案与目标",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center
                )
                TextButton(onClick = {
                    scope.launch {
                        app.configStore.setBodySex(sex)
                        app.configStore.setBodyWeightUnit(if (isJin) "jin" else "kg")
                        heightText.replace(',', '.').toDoubleOrNull()?.takeIf { it in 100.0..240.0 }?.let {
                            app.configStore.setBodyHeightCm(it)
                        }
                        val t = targetText.replace(',', '.').toDoubleOrNull() ?: 0.0
                        app.configStore.setTargetWeightKg(if (t > 0.0) (if (isJin) t / 2.0 else t) else 0.0)
                        onDismiss()
                    }
                }) {
                    Text("保存", fontWeight = FontWeight.Bold)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nestedScroll(scrollBlocker)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                NornirCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("体脂对照参考标准", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            BodySex.entries.forEachIndexed { idx, s ->
                                SegmentedButton(
                                    selected = sex == s,
                                    onClick = { sex = s },
                                    shape = SegmentedButtonDefaults.itemShape(idx, BodySex.entries.size),
                                    icon = {}
                                ) {
                                    Text(s.title)
                                }
                            }
                        }

                        OutlinedTextField(
                            value = heightText,
                            onValueChange = { heightText = it },
                            label = { Text("身高 (cm)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )

                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            listOf("kg" to false, "斤" to true).forEachIndexed { idx, (label, jin) ->
                                SegmentedButton(
                                    selected = isJin == jin,
                                    onClick = { isJin = jin },
                                    shape = SegmentedButtonDefaults.itemShape(idx, 2),
                                    icon = {}
                                ) {
                                    Text("单位：$label")
                                }
                            }
                        }

                        OutlinedTextField(
                            value = targetText,
                            onValueChange = { targetText = it },
                            label = { Text("目标体重（${if (isJin) "斤" else "kg"}，留空隐藏参考线）") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

// MARK: - Body Metric Detail Sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BodyMetricDetailSheet(
    record: BodyMetricRecordEntity,
    config: NornirConfig,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val scrollBlocker = rememberSheetBodyScrollBlocker()
    NornirModalSheet(
        onDismissRequest = onDismiss
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Sticky Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("身体记录详情", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("完成") }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nestedScroll(scrollBlocker)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                val photoFile = record.photoPath?.let { File(it) }?.takeIf { it.exists() }
                if (photoFile != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                            .clip(RoundedCornerShape(20.dp))
                    ) {
                        AsyncImage(
                            model = photoFile,
                            contentDescription = "体态照片",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(240.dp)
                        )
                        if (record.hasBodyFat) {
                            Surface(
                                color = Color.Black.copy(alpha = 0.52f),
                                shape = CircleShape,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = buildString {
                                        append(record.formattedBodyFat)
                                        if (record.bodyFatRangeLabel.isNotBlank()) {
                                            append(" (").append(record.bodyFatRangeLabel).append(")")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelMedium.tabular(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

            NornirCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(record.dayKey, style = MaterialTheme.typography.titleMedium.tabular(), fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = CircleShape) {
                            Text(
                                record.estimationMethod.title,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        if (record.hasWeight) {
                            Column {
                                Text("体重", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(record.formattedWeight(config.bodyWeightUnit), style = MaterialTheme.typography.headlineSmall.tabular(), fontWeight = FontWeight.Bold)
                            }
                        }
                        if (record.hasBodyFat) {
                            Column {
                                Text("估算体脂率", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(record.formattedBodyFat, style = MaterialTheme.typography.headlineSmall.tabular(), fontWeight = FontWeight.Bold, color = NornirColors.Sky)
                            }
                        }
                    }

                    if (record.bodyFatTierTitle.isNotBlank()) {
                        Text(
                            text = buildString {
                                if (record.bodyFatRangeLabel.isNotBlank()) append("${record.bodyFatRangeLabel} · ")
                                append(record.bodyFatTierTitle)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = NornirColors.TrainAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (record.visualObservations.isNotBlank()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(record.visualObservations, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (record.note.isNotBlank()) {
                        Text("备注：${record.note}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    onDelete()
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = NornirColors.Coral)
                Spacer(Modifier.width(6.dp))
                Text("删除这条记录", color = NornirColors.Coral)
            }
            Spacer(Modifier.height(16.dp))
            }
        }
    }
}
