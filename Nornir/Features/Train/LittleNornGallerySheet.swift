import SwiftData
import SwiftUI

/// Compact, Duolingo-inspired milestone & smart-mealtime companion sheet for 「小诺伦 (Little Norn)」.
/// Opened cleanly by tapping the subtle Little Norn mascot badge on TrainView without cluttering main cards.
struct LittleNornGallerySheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext

    @Query private var allLogs: [WorkoutSetLog]
    @Query private var allMeals: [MealRecord]
    @Query private var weeklyEntries: [WeeklyPlanEntry]

    private var trainedDayKeys: Set<String> {
        Set(allLogs.map(\.dayKey))
    }

    private var totalTrainingDays: Int {
        trainedDayKeys.count
    }

    private var streakDays: Int {
        WidgetSyncService.computeTrainingStreak(
            trainedDayKeys: trainedDayKeys,
            weeklyEntries: weeklyEntries,
            today: Date()
        )
    }

    private var currentTier: NonoMilestoneTier {
        NonoMilestoneTier.forTrainingDays(totalTrainingDays)
    }

    private var trainedDaysThisWeek: Int {
        DayKeyFormatter.weekDates(for: Date()).filter {
            trainedDayKeys.contains(DayKeyFormatter.dayKey(for: $0))
        }.count
    }

    private var mealSchedule: LearnedMealSchedule {
        let samples = allMeals
            .filter { $0.status != .failed }
            .map { MealTimeSample(mealTypeRaw: $0.mealTypeRaw, occurredAt: $0.occurredAt) }
        return LearnedMealSchedule.learn(from: samples)
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: NornirTheme.spacingMD) {
                    heroCard
                    milestoneGridCard
                    learnedMealtimeCard
                    widgetTipCard
                }
                .padding(.horizontal, NornirTheme.spacingMD)
                .padding(.top, 8)
                .padding(.bottom, 28)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("小诺伦成长档案")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
        }
        .presentationDetents([.large])
        .onAppear {
            WidgetSyncService.publishSnapshot(in: modelContext)
        }
    }

    private var heroCard: some View {
        NornirCard {
            HStack(spacing: 16) {
                Image(currentTier.pose.assetName)
                    .resizable()
                    .interpolation(.high)
                    .scaledToFit()
                    .frame(width: 84, height: 84)

                VStack(alignment: .leading, spacing: 6) {
                    Text(currentTier.badgeText)
                        .font(.caption.weight(.bold))
                        .foregroundStyle(NornirTheme.trainAccent)
                        .padding(.horizontal, 9)
                        .padding(.vertical, 3)
                        .background(NornirTheme.trainAccent.opacity(0.12), in: Capsule())

                    HStack(alignment: .firstTextBaseline, spacing: 4) {
                        Text("累计锻炼")
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(NornirTheme.secondaryLabel)
                        Text("\(totalTrainingDays)")
                            .font(.system(size: 28, weight: .bold, design: .rounded))
                            .monospacedDigit()
                        Text("天")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(NornirTheme.secondaryLabel)
                    }

                    Text(currentTier.encouragement(totalDays: totalTrainingDays, trainedThisWeek: trainedDaysThisWeek))
                        .font(.caption)
                        .foregroundStyle(NornirTheme.secondaryLabel)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
    }

    private var milestoneGridCard: some View {
        NornirCard {
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Text("北欧形态解锁")
                        .font(.headline)
                    Spacer()
                    if streakDays > 0 {
                        Text("当前连练 \(streakDays) 天")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(NornirTheme.trainAccent)
                            .monospacedDigit()
                    }
                }

                LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                    ForEach(NonoMilestoneTier.allCases) { tier in
                        let unlocked = totalTrainingDays >= tier.minDays
                        VStack(spacing: 6) {
                            Image(tier.pose.assetName)
                                .resizable()
                                .interpolation(.high)
                                .scaledToFit()
                                .frame(width: 62, height: 62)
                                .opacity(unlocked ? 1.0 : 0.35)
                                .saturation(unlocked ? 1.0 : 0.2)

                            Text(tier.title)
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(unlocked ? .primary : .secondary)

                            Text(unlocked ? "已解锁" : tier.unlockRequirementText)
                                .font(.caption2.weight(.medium))
                                .foregroundStyle(unlocked ? NornirTheme.trainAccent : NornirTheme.secondaryLabel)
                                .monospacedDigit()
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 12)
                        .background(
                            Color(.tertiarySystemGroupedBackground),
                            in: RoundedRectangle(cornerRadius: 14, style: .continuous)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .strokeBorder(
                                    tier == currentTier ? NornirTheme.trainAccent.opacity(0.6) : Color.clear,
                                    lineWidth: 1.5
                                )
                        )
                    }
                }
            }
        }
    }

    private var learnedMealtimeCard: some View {
        NornirCard {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 10) {
                    Image(NonoMascotPose.hungry.assetName)
                        .resizable()
                        .interpolation(.high)
                        .scaledToFit()
                        .frame(width: 40, height: 40)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("智能饭点习惯")
                            .font(.headline)
                        Text("根据你的拍餐/记餐时间自动推算，桌面组件会在饭点前自动切换提醒。")
                            .font(.caption)
                            .foregroundStyle(NornirTheme.secondaryLabel)
                    }
                }

                HStack(spacing: 10) {
                    ForEach(MealtimeSlot.allCases) { slot in
                        let learned = mealSchedule.isLearned(for: slot)
                        VStack(spacing: 4) {
                            Text(slot.rawValue)
                                .font(.caption)
                                .foregroundStyle(NornirTheme.secondaryLabel)
                            Text(MealtimeSlot.formatMinute(mealSchedule.minute(for: slot)))
                                .font(.headline.weight(.bold))
                                .monospacedDigit()
                                .foregroundStyle(learned ? NornirTheme.mealsAccent : .primary)
                            Text(learned ? "已学习" : "默认参考")
                                .font(.caption2)
                                .foregroundStyle(learned ? NornirTheme.mealsAccent : .secondary)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 10)
                        .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                }
            }
        }
    }

    private var widgetTipCard: some View {
        NornirCard(padding: 14) {
            HStack(spacing: 12) {
                Image(systemName: "apps.iphone")
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(NornirTheme.trainAccent)
                    .frame(width: 36, height: 36)
                    .background(NornirTheme.trainAccent.opacity(0.12), in: RoundedRectangle(cornerRadius: 10, style: .continuous))

                VStack(alignment: .leading, spacing: 3) {
                    Text("添加到 iPhone 主屏幕小组件")
                        .font(.subheadline.weight(.semibold))
                    Text("长按桌面空白处 → 左上角「编辑 → 添加小组件」→ 搜索 Nornir，支持小号与中号桌面一键 +1 组、延长休息与饭点提醒。")
                        .font(.caption)
                        .foregroundStyle(NornirTheme.secondaryLabel)
                }
            }
        }
    }
}
