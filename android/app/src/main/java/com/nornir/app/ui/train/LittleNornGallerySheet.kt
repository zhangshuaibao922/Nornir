package com.nornir.app.ui.train

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.nornir.app.ui.theme.NornirModalSheet
import com.nornir.app.ui.theme.rememberSheetBodyScrollBlocker
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nornir.app.data.local.MealAnalysisStatus
import com.nornir.app.data.local.MealRecordEntity
import com.nornir.app.data.local.WeeklyPlanEntryEntity
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.domain.LearnedMealSchedule
import com.nornir.app.domain.MealTimeSample
import com.nornir.app.domain.MealtimeSlot
import com.nornir.app.domain.NonoMascotPose
import com.nornir.app.domain.NonoMilestoneTier
import com.nornir.app.domain.NornirWidgetSnapshotBuilder
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.tabular
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LittleNornGallerySheet(
    allLogs: List<WorkoutSetLogEntity>,
    allMeals: List<MealRecordEntity>,
    weeklyEntries: List<WeeklyPlanEntryEntity>,
    onDismiss: () -> Unit
) {
    val scrollBlocker = rememberSheetBodyScrollBlocker()
    val today = remember { LocalDate.now() }
    val trainedDayKeys = remember(allLogs) { allLogs.map { it.dayKey }.toSet() }
    val totalDays = trainedDayKeys.size
    val trainedThisWeek = remember(trainedDayKeys) {
        DayKeyFormatter.weekDates(today).count { DayKeyFormatter.dayKey(it) in trainedDayKeys }
    }
    val streakDays = remember(trainedDayKeys, weeklyEntries) {
        NornirWidgetSnapshotBuilder.computeTrainingStreak(trainedDayKeys, weeklyEntries, today)
    }
    val currentTier = NonoMilestoneTier.forTrainingDays(totalDays)
    val mealSchedule = remember(allMeals) {
        LearnedMealSchedule.learn(
            allMeals.filter { it.status != MealAnalysisStatus.FAILED }
                .map { MealTimeSample(it.mealTypeRaw, it.occurredAt) }
        )
    }

    NornirModalSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.size(48.dp))
                Text(
                    "小诺伦成长档案",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDismiss) { Text("完成", fontWeight = FontWeight.SemiBold) }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .nestedScroll(scrollBlocker)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {

            // Hero Card
            NornirCard(contentPadding = PaddingValues(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Image(
                        painter = painterResource(currentTier.pose.drawableRes),
                        contentDescription = null,
                        modifier = Modifier.size(80.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Surface(
                            color = NornirColors.TrainAccent.copy(alpha = 0.12f),
                            shape = CircleShape
                        ) {
                            Text(
                                currentTier.badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = NornirColors.TrainAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        Text(
                            "累计锻炼 $totalDays 天",
                            style = MaterialTheme.typography.headlineSmall.tabular(),
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            currentTier.encouragement(totalDays, trainedThisWeek),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 4-Tier Unlock Grid
            NornirCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("北欧形态解锁", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        if (streakDays > 0) {
                            Text(
                                "当前连练 $streakDays 天",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = NornirColors.TrainAccent
                            )
                        }
                    }

                    NonoMilestoneTier.entries.chunked(2).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            row.forEach { tier ->
                                val unlocked = totalDays >= tier.minDays
                                Surface(
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    border = if (tier == currentTier) BorderStroke(1.5.dp, NornirColors.TrainAccent.copy(alpha = 0.6f)) else null
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Image(
                                            painter = painterResource(tier.pose.drawableRes),
                                            contentDescription = null,
                                            modifier = Modifier.size(58.dp).alpha(if (unlocked) 1f else 0.35f)
                                        )
                                        Text(
                                            tier.title,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            if (unlocked) "已解锁" else tier.unlockRequirementText,
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            color = if (unlocked) NornirColors.TrainAccent else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Learned Mealtime Schedule
            NornirCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(
                            painter = painterResource(NonoMascotPose.HUNGRY.drawableRes),
                            contentDescription = null,
                            modifier = Modifier.size(38.dp)
                        )
                        Column {
                            Text("智能饭点习惯", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "根据拍餐/记餐时间自动推算，到饭点桌面组件自动提醒。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MealtimeSlot.entries.forEach { slot ->
                            val learned = mealSchedule.isLearned(slot)
                            Surface(
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(slot.title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        MealtimeSlot.formatMinute(mealSchedule.minuteFor(slot)),
                                        style = MaterialTheme.typography.titleMedium.tabular(),
                                        fontWeight = FontWeight.Bold,
                                        color = if (learned) NornirColors.MealsAccent else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        if (learned) "已学习" else "默认参考",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (learned) NornirColors.MealsAccent else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Widget Tip
            NornirCard(contentPadding = PaddingValues(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(NornirColors.TrainAccent.copy(alpha = 0.12f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Widgets, contentDescription = null, tint = NornirColors.TrainAccent)
                    }
                    Column {
                        Text("添加到主屏幕桌面组件", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "长按桌面空白处 → 添加小组件 → 选择「小诺伦 · 训练与饭点」，支持一键 +1 组、+30秒休息与饭点提醒。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            }
        }
    }
}
