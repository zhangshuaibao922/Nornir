import Foundation
import SwiftData
import Testing
@testable import Nornir

struct NornirCoreTests {

    @Test("桌面多场先选训练，旧按钮不会启动另一场，跳组后按未完成的实际组号记录")
    @MainActor
    func widgetActionsStayWithTheSelectedWorkout() throws {
        let database = NornirModelContainer.makePreviewContainer()
        let context = database.mainContext
        let suite = "nornir.test.workout.\(UUID())"
        let store = try #require(UserDefaults(suiteName: suite))
        defer { store.removePersistentDomain(forName: suite) }
        let now = Date()
        let day = DayKeyFormatter.dayKey(for: now)
        let item = WorkoutSessionItem(
            equipmentKey: "eq-bench", equipmentName: "卧推", categoryKey: "cat-chest",
            phaseRaw: "strength", unit: "kg",
            rows: [.init(weight: 40, reps: 10), .init(weight: 45, reps: 8), .init(weight: 50, reps: 6)]
        )
        let first = WorkoutSession(dayKey: day, title: "晨练", plannedItems: [item])
        let second = WorkoutSession(dayKey: day, title: "晚练", plannedItems: [item])
        context.insert(first)
        context.insert(second)
        try context.save()
        let choice = WidgetSyncService.buildSnapshot(in: context, now: now)
        #expect(choice.workoutMode == .chooseSession && choice.sessionId == nil)
        NornirWidgetStore.saveSnapshot(choice, to: store, reloadWidgets: false)
        NornirWidgetStore.applyStartPlannedWorkout(sessionId: nil, now: now, in: store, reloadWidgets: false)
        #expect(NornirWidgetStore.loadPendingActions(from: store).isEmpty)

        first.status = .inProgress
        context.insert(WorkoutSetLog(performedAt: now, equipmentKey: item.equipmentKey,
                                     equipmentNameSnapshot: item.equipmentName, categoryKeySnapshot: item.categoryKey,
                                     setIndex: 2, weight: 45, reps: 8, sessionId: first.id, sessionItemId: item.id))
        try context.save()
        let active = WidgetSyncService.buildSnapshot(in: context, now: now)
        #expect(active.currentExercise?.targetWeight == 40)
        NornirWidgetStore.saveSnapshot(active, to: store, reloadWidgets: false)
        NornirWidgetStore.applyCompleteNextSet(sessionId: second.id.uuidString, now: now, in: store, reloadWidgets: false)
        #expect(NornirWidgetStore.loadPendingActions(from: store).isEmpty)
        let after = NornirWidgetStore.applyCompleteNextSet(sessionId: first.id.uuidString,
                                                          now: now.addingTimeInterval(2), in: store, reloadWidgets: false)
        #expect(after.currentExercise?.targetWeight == 50 && after.currentExercise?.targetReps == 6)
        let stale = PendingWidgetAction(createdAt: now, dayKey: day, sessionId: second.id.uuidString, kind: .startPlannedWorkout)
        NornirWidgetStore.savePendingActions([stale] + NornirWidgetStore.loadPendingActions(from: store), to: store)
        #expect(WidgetSyncService.consumePendingActions(in: context, store: store))
        let logs = try context.fetch(FetchDescriptor<WorkoutSetLog>())
        #expect(logs.map(\.setIndex).sorted() == [1, 2] && logs.allSatisfy { $0.sessionId == first.id })
        #expect(second.status == .planned)
    }

    @Test("同一天两场训练使用相同器械时，只按最近一场预填，保留独立的旧版自由记录")
    func latestSetsAreScopedToOneSession() {
        let day = Calendar.current.startOfDay(for: Date())
        let morning = UUID(), evening = UUID()
        func log(_ seconds: TimeInterval, _ session: UUID?) -> WorkoutSetLog {
            WorkoutSetLog(performedAt: day.addingTimeInterval(seconds), equipmentKey: "eq-leg-press",
                          equipmentNameSnapshot: "倒蹬机", categoryKeySnapshot: "cat-legs",
                          phase: .strength, weight: 80, reps: 10, sessionId: session)
        }
        let first = log(100, morning), second = log(200, evening), third = log(300, evening)
        second.setIndex = 2
        let free = log(400, nil), last = log(500, nil)
        let tomorrow = log(100000, UUID())
        func latest(_ logs: [WorkoutSetLog], excluding session: UUID? = nil) -> [UUID] {
            WorkoutPlanResolver.latestSessionLogs(for: "eq-leg-press", phase: .strength,
                                                  allLogs: logs, excludingSessionId: session, throughDayKey: first.dayKey).map(\.id)
        }
        #expect(latest([third, tomorrow, first, second]) == [third.id, second.id])
        #expect(latest([first, third, second], excluding: evening) == [first.id])
        #expect(latest([first, last, third, free]) == [free.id, last.id])
    }

    @Test("WeChat Pay screenshot OCR parsing extracts merchant, amount, source, and category")
    func testWeChatPayParsing() {
        let ocr = """
        12:34
        支付成功
        瑞幸咖啡
        -¥19.90
        付款方式 微信支付 零钱
        完成
        """
        let parsed = ExpenseParserService.parsePaymentText(ocr)
        #expect(parsed != nil)
        #expect(parsed?.amount == 19.90)
        #expect(parsed?.merchant == "瑞幸咖啡")
        #expect(parsed?.source == .wechatPay)
        #expect(parsed?.category == .dining)
        #expect(parsed?.isIncome == false)
    }

    @Test("Alipay screenshot OCR parsing extracts labeled merchant and amount")
    func testAlipayParsing() {
        let ocr = """
        付款成功
        ¥38.50
        收款方：滴滴出行
        支付宝 · 花呗
        """
        let parsed = ExpenseParserService.parsePaymentText(ocr)
        #expect(parsed != nil)
        #expect(parsed?.amount == 38.50)
        #expect(parsed?.merchant == "滴滴出行")
        #expect(parsed?.source == .alipay)
        #expect(parsed?.category == .transport)
    }

    @Test("China bank SMS parsing extracts deduction and ignores balance")
    func testBankSMSParsing() async {
        let sms = "【招商银行】您尾号8821的信用卡在乐刻健身消费人民币199.00元，当前余额12500.00元。"
        let parsed = await ExpenseParserService.parseBankDebitSMS(sms, allowRemoteAIFallback: false)
        #expect(parsed != nil)
        #expect(parsed?.amount == 199.0)
        #expect(parsed?.isIncome == false)
        #expect(parsed?.category == .fitness)
        #expect(parsed?.source == .bankSMS)
    }

    @Test("Bank debit SMS parser ignores income, balance increase, refund, and OTP messages")
    func testBankDebitSMSIgnoresIncreasesAndRefunds() async {
        let ignoredMessages = [
            "【招商银行】您尾号8821账户收入人民币5000.00元，当前余额18200.00元。",
            "【工商银行】您尾号1234卡转入2000.00元，余额增加至9800.00元。",
            "【建设银行】您尾号5566信用卡消费退款人民币38.50元，已退回账户。",
            "【中信银行】您尾号3312信用卡消费返现10.00元已到账。",
            "【招商银行】您尾号8821信用卡还款人民币3200.00元已入账。",
            "【交通银行】验证码 684920，您正在登录手机银行。"
        ]
        for msg in ignoredMessages {
            let parsed = await ExpenseParserService.parseBankDebitSMS(msg, allowRemoteAIFallback: false)
            #expect(parsed == nil, "Expected non-debit SMS to be ignored: \(msg)")
        }
    }

    @Test("Natural Chinese voice phrase parses cleanly")
    func testVoiceExpenseParsing() {
        let phrase = "刚吃午饭花了 35.5 元"
        let parsed = ExpenseParserService.parsePaymentText(phrase, hintSource: .voice)
        #expect(parsed != nil)
        #expect(parsed?.amount == 35.5)
        #expect(parsed?.category == .dining)
    }

    @Test("WeChat/Alipay CSV bill parser imports rows accurately")
    func testCSVImportParsing() {
        let csv = """
        交易时间,交易类型,交易对方,商品,收/支,金额(元)
        2026-12-28 08:40:12,商户消费,星巴克咖啡,拿铁,支出,¥32.00
        2026-12-28 18:10:00,转账,公司财务,报销,收入,¥500.00
        """
        let items = ExpenseParserService.parseBillCSV(csv)
        #expect(items.count == 2)
        #expect(items[0].amount == 32.0)
        #expect(items[0].isIncome == false)
        #expect(items[0].category == .dining)
        #expect(items[1].amount == 500.0)
        #expect(items[1].isIncome == true)
        #expect(items[1].category == .income)
    }

    @Test("Merchant memory rule and 5-minute deduplication work in SwiftData")
    @MainActor
    func testMerchantRuleAndDedup() {
        let container = NornirModelContainer.makePreviewContainer()
        let context = container.mainContext

        ExpenseParserService.rememberMerchantCategory(merchant: "山姆会员店", category: .groceries, in: context)

        let now = Date()
        let parsed = ParsedExpense(
            amount: 268.0,
            isIncome: false,
            merchant: "山姆会员店",
            category: .other,
            source: .applePay,
            occurredAt: now,
            note: "",
            rawSnippet: ""
        )

        let first = ExpenseParserService.saveParsedExpense(parsed, in: context)
        #expect(first.isDuplicate == false)
        #expect(first.record.category == .groceries)

        let second = ExpenseParserService.saveParsedExpense(parsed, in: context)
        #expect(second.isDuplicate == true)
    }

    @Test("MealRecord recalculates effective calories and macros via portion multiplier")
    func testMealPortionScaling() {
        let items = [
            MealFoodItem(name: "米饭", estimatedGrams: 200, calories: 230, proteinGrams: 5, carbsGrams: 50, fatGrams: 0.5),
            MealFoodItem(name: "鸡胸肉", estimatedGrams: 150, calories: 210, proteinGrams: 42, carbsGrams: 0, fatGrams: 4.5)
        ]
        let meal = MealRecord(
            title: "减脂套餐",
            baseCalories: 440,
            baseProtein: 47,
            baseCarbs: 50,
            baseFat: 5,
            portionMultiplier: 0.5,
            items: items
        )
        #expect(meal.effectiveCalories == 220)
        #expect(meal.effectiveProtein == 23.5)
    }

    @Test("AIVisionService strips markdown code fences when extracting JSON")
    func testJSONFenceExtraction() {
        let wrapped = """
        这是识别结果：
        ```json
        {"title": "牛肉面", "items": []}
        ```
        """
        let clean = AIVisionService.extractJSONObject(from: wrapped)
        #expect(clean == #"{"title": "牛肉面", "items": []}"#)
    }

    @Test("Equipment catalog seeds idempotently from bundled GymEquipmentSeed.json including warmup and stretch")
    @MainActor
    func testEquipmentSeeding() throws {
        let container = NornirModelContainer.makePreviewContainer()
        let context = container.mainContext

        EquipmentCatalogService.seedIfNeeded(in: context)
        let firstCategories = try context.fetch(FetchDescriptor<EquipmentCategory>())
        let firstEquipments = try context.fetch(FetchDescriptor<GymEquipment>())
        #expect(firstCategories.count == 9)
        #expect(firstCategories.contains(where: { $0.remoteKey == "cat-warmup" }))
        #expect(firstCategories.contains(where: { $0.remoteKey == "cat-stretch" }))
        #expect(firstEquipments.count >= 45)

        // Calling seed again should never duplicate entries
        EquipmentCatalogService.seedIfNeeded(in: context)
        let secondCategories = try context.fetch(FetchDescriptor<EquipmentCategory>())
        let secondEquipments = try context.fetch(FetchDescriptor<GymEquipment>())
        #expect(secondCategories.count == firstCategories.count)
        #expect(secondEquipments.count == firstEquipments.count)
    }

    @Test("WorkoutSetLog supports explicit phases, legacy phase inference, and optional cardio metrics")
    func testWorkoutPhasesAndCardioFormatting() {
        // Legacy log with empty phaseRaw infers strength vs cardio
        let legacyStrength = WorkoutSetLog(
            equipmentKey: "eq-chest-press-machine",
            equipmentNameSnapshot: "坐姿推胸机",
            categoryKeySnapshot: "cat-chest",
            weight: 50,
            unit: "kg",
            reps: 12
        )
        legacyStrength.phaseRaw = ""
        #expect(legacyStrength.phase == .strength)

        let legacyCardio = WorkoutSetLog(
            equipmentKey: "eq-treadmill",
            equipmentNameSnapshot: "跑步机",
            categoryKeySnapshot: "cat-cardio",
            weight: 30,
            unit: "min",
            reps: 1
        )
        legacyCardio.phaseRaw = ""
        #expect(legacyCardio.phase == .cardio)

        // Same treadmill explicitly logged under warmup stays warmup
        let warmupTreadmill = WorkoutSetLog(
            equipmentKey: "eq-treadmill",
            equipmentNameSnapshot: "跑步机",
            categoryKeySnapshot: "cat-warmup",
            phase: .warmup,
            weight: 8,
            unit: "min",
            reps: 1
        )
        #expect(warmupTreadmill.phase == .warmup)
        #expect(warmupTreadmill.formattedSummary == "8 分钟")

        // Check-in only stretch (0 minutes) displays cleanly as 已打卡
        let checkInStretch = WorkoutSetLog(
            equipmentKey: "eq-stretch-general",
            equipmentNameSnapshot: "全身拉伸打卡",
            categoryKeySnapshot: "cat-stretch",
            phase: .stretch,
            weight: 0,
            unit: "min",
            reps: 1
        )
        #expect(checkInStretch.formattedWeight == "已打卡")
        #expect(checkInStretch.formattedSummary == "已打卡")

        // Cardio with optional incline, speed, and calories formats cleanly
        let inclineWalk = WorkoutSetLog(
            equipmentKey: "eq-treadmill",
            equipmentNameSnapshot: "跑步机",
            categoryKeySnapshot: "cat-cardio",
            phase: .cardio,
            weight: 30,
            unit: "min",
            reps: 1,
            inclinePercent: 12,
            speedKmh: 4.5,
            caloriesBurned: 260
        )
        #expect(inclineWalk.formattedSummary == "30 分钟 · 坡度 12% · 速度 4.5 · 260 kcal")
    }

    @Test("WorkoutFlowAdvisor suggests natural next phase and recommends matching stretches")
    func testWorkoutFlowAdvisorAndStretchRecommendations() {
        let now = Date()
        #expect(WorkoutFlowAdvisor.suggestedNextPhase(for: []) == .warmup)

        let warmup = WorkoutSetLog(
            performedAt: now,
            equipmentKey: "eq-warmup-dynamic",
            equipmentNameSnapshot: "全身动态热身",
            categoryKeySnapshot: "cat-warmup",
            phase: .warmup,
            weight: 6,
            unit: "min",
            reps: 1
        )
        #expect(WorkoutFlowAdvisor.suggestedNextPhase(for: [warmup]) == .strength)

        let bench = WorkoutSetLog(
            performedAt: now.addingTimeInterval(600),
            equipmentKey: "eq-chest-press-machine",
            equipmentNameSnapshot: "坐姿推胸机",
            categoryKeySnapshot: "cat-chest",
            phase: .strength,
            weight: 50,
            unit: "kg",
            reps: 12
        )
        #expect(WorkoutFlowAdvisor.suggestedNextPhase(for: [warmup, bench]) == .strength)

        let cardio = WorkoutSetLog(
            performedAt: now.addingTimeInterval(3600),
            equipmentKey: "eq-stairmaster",
            equipmentNameSnapshot: "爬楼机",
            categoryKeySnapshot: "cat-cardio",
            phase: .cardio,
            weight: 25,
            unit: "min",
            reps: 1,
            resistanceLevel: 8
        )
        #expect(WorkoutFlowAdvisor.suggestedNextPhase(for: [warmup, bench, cardio]) == .stretch)

        let stretches = WorkoutFlowAdvisor.recommendedStretchKeys(for: [warmup, bench, cardio])
        #expect(stretches.contains("eq-stretch-chest"))
        #expect(stretches.contains("eq-stretch-legs"))
        #expect(stretches.contains("eq-stretch-calves"))

        let summary = CalendarSyncService.formatWorkoutSummary(logs: [warmup, bench, cardio])
        #expect(summary?.title == "🏋️ 训练 · 1组 · 600kg")
        #expect(summary?.notes.contains("总览：3 个动作 · 1 组力量 · 容量 600 kg") == true)
        #expect(summary?.notes.contains("【热身】") == true)
        #expect(summary?.notes.contains("【力量】") == true)
        #expect(summary?.notes.contains("【有氧】") == true)
        #expect(summary?.notes.contains("8 档") == true)

        let titledSummary = CalendarSyncService.formatWorkoutSummary(
            logs: [warmup, bench, cardio],
            sessionTitle: "胸背训练",
            durationSeconds: 2700
        )
        #expect(titledSummary?.title == "🏋️ 胸背训练 · 1组 · 600kg")
        #expect(titledSummary?.notes.contains("时长 45 分钟") == true)
    }

    @Test("BodyCompositionAdvisor computes Navy body fat, 9-tier match, BMI, and 7-day moving average")
    func testBodyCompositionAdvisor() {
        // 9 tiers for male and female
        #expect(BodyCompositionAdvisor.tiers(for: .male).count == 9)
        #expect(BodyCompositionAdvisor.tiers(for: .female).count == 9)

        let maleTier = BodyCompositionAdvisor.matchedTier(for: 17.2, sex: .male)
        #expect(maleTier.rangeLabel == "16%~18%")
        #expect(maleTier.title == "健康理想状态")

        let navyMale = BodyCompositionAdvisor.navyBodyFatPercent(sex: .male, heightCm: 178, neckCm: 38, waistCm: 84)
        #expect(navyMale != nil)
        #expect(navyMale! > 10 && navyMale! < 25)

        let navyFemale = BodyCompositionAdvisor.navyBodyFatPercent(sex: .female, heightCm: 165, neckCm: 32, waistCm: 68, hipCm: 94)
        #expect(navyFemale != nil)
        #expect(navyFemale! > 15 && navyFemale! < 35)

        let bmi = BodyCompositionAdvisor.bmi(weightKg: 72.0, heightCm: 175.0)
        #expect(bmi == 23.5)
        #expect(BodyCompositionAdvisor.bmiStatusText(for: 23.5) == "正常")

        // Moving average keeps latest per day and smooths over rolling 7-day window
        let day1 = DayKeyFormatter.date(from: "2026-12-20")!
        let day2 = DayKeyFormatter.date(from: "2026-12-21")!
        let day3 = DayKeyFormatter.date(from: "2026-12-22")!
        let records = [
            BodyMetricRecord(recordedAt: day1, weightKg: 75.0),
            BodyMetricRecord(recordedAt: day2, weightKg: 74.0),
            BodyMetricRecord(recordedAt: day3, weightKg: 73.0)
        ]
        let points = BodyCompositionAdvisor.buildTrendPoints(records: records, extractValue: { $0.weightKg }, windowDays: 7)
        #expect(points.count == 3)
        #expect(points[0].movingAverage == 75.0)
        #expect(points[1].movingAverage == 74.5)
        #expect(points[2].movingAverage == 74.0)
    }

    @Test("Editing an existing weigh-in in jin preserves its identity, time, and body composition")
    @MainActor
    func testEditWeightInPlace() throws {
        let container = NornirModelContainer.makePreviewContainer()
        let context = container.mainContext
        let time = Date(timeIntervalSince1970: 1_768_500_012)
        let record = BodyMetricRecord(
            recordedAt: time, weightKg: 68.25, bodyFatPercent: 17.5,
            bodyFatRangeLabel: "16%~18%", bodyFatTierTitle: "健康理想状态",
            estimationMethod: .aiPhoto, visualObservations: "已估算", note: "晨起",
            heightCm: 176, waistCm: 80, syncedToHealthKit: true, photoData: Data([1, 2, 3])
        )
        context.insert(record)
        try context.save()

        var draft = BodyWeightDraft(editing: record, isJin: true)
        #expect(draft.displayWeight == 136.5)
        draft.weightText = ""
        let invalid = try draft.save(in: context)
        #expect(invalid == nil)
        draft.weightText = "0.001"
        #expect(draft.weightKg == nil)
        draft.weightText = "135,5"
        draft.changeUnit(toJin: false)
        #expect(draft.displayWeight == 67.75)
        draft.changeUnit(toJin: true)
        #expect(draft.displayWeight == 135.5)
        #expect(record.weightKg == 68.25)
        #expect(record.syncedToHealthKit)
        _ = try draft.save(in: context)

        let reader = ModelContext(container)
        let records = try reader.fetch(FetchDescriptor<BodyMetricRecord>())
        #expect(records.count == 1)
        let updated = try #require(records.first)
        #expect(updated.id == record.id)
        #expect(updated.weightKg == 67.75)
        #expect(updated.formattedWeight(unit: "kg").contains("75 kg"))
        #expect(updated.recordedAt == time)
        #expect(updated.note == "晨起")
        #expect(updated.estimationMethod == .aiPhoto)
        #expect(updated.bodyFatPercent == 17.5)
        #expect(updated.bodyFatRangeLabel == "16%~18%")
        #expect(updated.visualObservations == "已估算")
        #expect(updated.waistCm == 80)
        #expect(updated.photoData == Data([1, 2, 3]))
        #expect(!updated.syncedToHealthKit)
        let points = BodyCompositionAdvisor.buildTrendPoints(records: records, extractValue: { $0.weightKg })
        #expect(points.first?.value == 67.75)
    }

    @Test("A separate weigh-in on the same day remains intact when correcting an earlier entry")
    @MainActor
    func testWeightEditAndCreate() throws {
        let container = NornirModelContainer.makePreviewContainer()
        let context = container.mainContext
        let day = try #require(DayKeyFormatter.date(from: "2026-12-21"))
        var draft = BodyWeightDraft(targetDate: day, initialWeightKg: 72.5, isJin: false)
        draft.recordedAt = day.addingTimeInterval(8 * 3600)
        draft.bodyFatText = "17.5"
        let first = try #require(try draft.save(in: context))
        draft.recordedAt = day.addingTimeInterval(18 * 3600)
        draft.weightText = "73.2"
        let second = try #require(try draft.save(in: context))
        #expect(first.id != second.id)

        var edit = BodyWeightDraft(editing: first, isJin: false)
        edit.recordedAt = first.recordedAt.addingTimeInterval(-86_400)
        edit.weightText = "71.5"
        edit.note = "空腹"
        _ = try edit.save(in: context)
        #expect(try context.fetchCount(FetchDescriptor<BodyMetricRecord>()) == 2)
        #expect(first.dayKey == "2026-12-20")
        #expect(first.weightKg == 71.5)
        #expect(first.bodyFatPercent == 17.5)
        #expect(first.note == "空腹")
        #expect(second.dayKey == "2026-12-21")
        #expect(second.weightKg == 73.2)
        let points = BodyCompositionAdvisor.buildTrendPoints(records: [first, second], extractValue: { $0.weightKg })
        #expect(points.map(\.value) == [71.5, 73.2])
    }

    @Test("WorkoutAnalytics calculates Epley 1RM, weekly muscle heatmap load, and per-exercise progression")
    @MainActor
    func testWorkoutAnalyticsAndTemplateSeeding() throws {
        #expect(WorkoutAnalytics.estimated1RM(weight: 100, reps: 1) == 100)
        #expect(WorkoutAnalytics.estimated1RM(weight: 60, reps: 10) == 80.0)

        let now = Date()
        let earlier = Calendar.current.date(byAdding: .day, value: -3, to: now)!
        let logs = [
            WorkoutSetLog(performedAt: earlier, equipmentKey: "eq-chest-press-machine", equipmentNameSnapshot: "坐姿推胸机", categoryKeySnapshot: "cat-chest", phase: .strength, weight: 50, unit: "kg", reps: 10),
            WorkoutSetLog(performedAt: now, equipmentKey: "eq-chest-press-machine", equipmentNameSnapshot: "坐姿推胸机", categoryKeySnapshot: "cat-chest", phase: .strength, weight: 60, unit: "kg", reps: 10),
            WorkoutSetLog(performedAt: now, equipmentKey: "eq-lat-pulldown", equipmentNameSnapshot: "高位下拉机", categoryKeySnapshot: "cat-back", phase: .strength, weight: 45, unit: "kg", reps: 12)
        ]

        let loads = WorkoutAnalytics.weeklyMuscleLoad(logs: logs, referenceDate: now)
        let chestLoad = loads.first { $0.categoryKey == "cat-chest" }
        let legsLoad = loads.first { $0.categoryKey == "cat-legs" }
        #expect(chestLoad?.setsCount == 2)
        #expect((chestLoad?.intensity ?? 0) > 0)
        #expect(legsLoad?.setsCount == 0)

        let progression = WorkoutAnalytics.exerciseProgression(logs: logs, equipmentKey: "eq-chest-press-machine")
        #expect(progression.count == 2)
        #expect(progression.first?.maxWeight == 50)
        #expect(progression.last?.maxWeight == 60)
        #expect(progression.last?.estimated1RM == 80.0)

        // Verify starter workout templates seed cleanly (including beginner full-body preset)
        let container = NornirModelContainer.makePreviewContainer()
        let ctx = container.mainContext
        WorkoutTemplateSeeder.seedIfNeeded(in: ctx)
        let templates = try ctx.fetch(FetchDescriptor<WorkoutTemplate>())
        #expect(templates.count >= 6)
        #expect(templates.contains(where: { $0.remoteKey == "tpl-preset-beginner-fullbody" }))
    }

    @Test("Materializing one weekly workout clears only that date and keeps later weeks intact")
    @MainActor
    func testMaterializedWeeklyWorkoutOnlyClearsItsOccurrence() throws {
        let container = NornirModelContainer.makePreviewContainer()
        let context = container.mainContext
        let repeatPlan = WeeklyPlanEntry(weekStartKey: "2026-12-28", weekday: 3, repeatsWeekly: true, title: "背")
        let oneOff = WeeklyPlanEntry(weekStartKey: "2026-12-28", weekday: 4, title: "腿", templateKey: "tpl-preset-legs")
        context.insert(repeatPlan)
        context.insert(oneOff)
        try context.save()

        let wed = try #require(DayKeyFormatter.date(from: "2026-12-30"))
        let thu = try #require(DayKeyFormatter.date(from: "2026-12-31"))
        let nextWed = try #require(DayKeyFormatter.date(from: "2027-01-06"))
        WorkoutPlanResolver.clearOccurrence(on: wed, in: context)
        WorkoutPlanResolver.clearOccurrence(on: thu, in: context)
        try context.save()

        let entries = try context.fetch(FetchDescriptor<WeeklyPlanEntry>())
        #expect(entries.count == 3 && oneOff.isExplicitClear)
        #expect(WorkoutPlanResolver.resolveWeeklyEntry(for: wed, entries: entries) == nil)
        #expect(WorkoutPlanResolver.resolveWeeklyEntry(for: thu, entries: entries) == nil)
        #expect(WorkoutPlanResolver.resolveWeeklyEntry(for: nextWed, entries: entries)?.id == repeatPlan.id)
    }

    @Test("WeeklyPlanResolver honors single-week override, explicit clear, repeating precedence, unit volume, and PR recomputation")
    @MainActor
    func testWeeklyPlanAndSessionLifecycle() throws {
        let monDec28 = DayKeyFormatter.date(from: "2026-12-28")!
        let wedDec30 = DayKeyFormatter.date(from: "2026-12-30")!
        let nextWedJan6 = DayKeyFormatter.date(from: "2027-01-06")!

        #expect(DayKeyFormatter.isoWeekday(for: monDec28) == 1)
        #expect(DayKeyFormatter.weekStartKey(for: wedDec30) == "2026-12-28")
        #expect(WorkoutPlanResolver.shortBadge(title: "胸 + 三头", templateKey: "tpl-preset-push") == "胸臂")
        #expect(WorkoutPlanResolver.shortBadge(title: "", isRestDay: true) == "休息")

        let repeatWed = WeeklyPlanEntry(
            weekStartKey: "2026-12-28",
            weekday: 3,
            repeatsWeekly: true,
            title: "背 + 二头",
            templateKey: "tpl-preset-pull"
        )
        let clearThisWedOnly = WeeklyPlanEntry(
            weekStartKey: "2026-12-28",
            weekday: 3,
            repeatsWeekly: false,
            title: "",
            templateKey: nil,
            isRestDay: false
        )

        // Single-week explicit clear suppresses repeating plan ONLY for 2026-12-28 week
        #expect(WorkoutPlanResolver.resolveWeeklyEntry(for: wedDec30, entries: [repeatWed, clearThisWedOnly]) == nil)
        // Next week's Wednesday still inherits the repeating plan
        #expect(WorkoutPlanResolver.resolveWeeklyEntry(for: nextWedJan6, entries: [repeatWed, clearThisWedOnly])?.title == "背 + 二头")

        // Unified volume converts lb to kg and ignores timed logs
        let kgLog = WorkoutSetLog(performedAt: monDec28, equipmentKey: "eq-chest-press-machine", equipmentNameSnapshot: "坐姿推胸机", categoryKeySnapshot: "cat-chest", phase: .strength, weight: 50, unit: "kg", reps: 10)
        let lbLog = WorkoutSetLog(performedAt: wedDec30, equipmentKey: "eq-chest-press-machine", equipmentNameSnapshot: "坐姿推胸机", categoryKeySnapshot: "cat-chest", phase: .strength, weight: 100, unit: "lb", reps: 10)
        #expect(kgLog.volumeInKg == 500.0)
        #expect(abs(lbLog.volumeInKg - 453.59237) < 0.01)

        // PR recomputation updates flags cleanly when weights change
        let set1 = WorkoutSetLog(performedAt: monDec28, equipmentKey: "eq-leg-press", equipmentNameSnapshot: "倒蹬机", categoryKeySnapshot: "cat-legs", phase: .strength, weight: 80, unit: "kg", reps: 10)
        let set2 = WorkoutSetLog(performedAt: wedDec30, equipmentKey: "eq-leg-press", equipmentNameSnapshot: "倒蹬机", categoryKeySnapshot: "cat-legs", phase: .strength, weight: 100, unit: "kg", reps: 10)
        WorkoutPlanResolver.recomputePRFlags(for: "eq-leg-press", unit: "kg", in: [set1, set2])
        #expect(set1.isPR == false)
        #expect(set2.isPR == true)

        // Calendar-week muscle load isolates Monday..Sunday accurately
        let calWeekLoads = WorkoutAnalytics.calendarWeekMuscleLoad(logs: [kgLog], referenceDate: wedDec30)
        #expect(calWeekLoads.first { $0.categoryKey == "cat-chest" }?.setsCount == 1)
    }

    @Test("AI Assistant exposes all 22 read/write tools and enforces per-module permissions and provider isolation")
    func testAIAssistantToolDefinitionsAndProviderIsolation() {
        let fullScope = AIAssistantDataScope(allowTrain: true, allowBody: true, allowMeals: true, allowSpend: true)
        let fullTools = NornirAIToolDefinitions.tools(for: fullScope)
        #expect(fullTools.count == 22)
        #expect(NornirAIToolDefinitions.allToolNames.count == 22)

        let trainOnlyScope = AIAssistantDataScope(allowTrain: true, allowBody: false, allowMeals: false, allowSpend: false)
        let trainTools = NornirAIToolDefinitions.tools(for: trainOnlyScope)
        #expect(trainTools.count == 13)

        // OpenAI preset is first-class and isolated from DeepSeek/Custom by provider + host
        #expect(AIProviderPreset.openai.defaultBaseURL == "https://api.openai.com/v1")
        #expect(AIProviderPreset.openai.defaultModelName == "gpt-4.1-mini")

        let openaiAccount = AIConfigStore.keychainAccount(for: .openai, baseURL: "https://api.openai.com/v1")
        let deepseekAccount = AIConfigStore.keychainAccount(for: .deepseek, baseURL: "https://api.deepseek.com/v1")
        let customProxyA = AIConfigStore.keychainAccount(for: .custom, baseURL: "https://proxy-a.example.com/v1")
        let customProxyB = AIConfigStore.keychainAccount(for: .custom, baseURL: "https://proxy-b.example.com/v1")
        #expect(openaiAccount != deepseekAccount)
        #expect(customProxyA != customProxyB)

        let chatConsentKey = AIConfigStore.consentStorageKey(purpose: .assistantChat, provider: .openai, baseURL: "https://api.openai.com/v1")
        let mealConsentKey = AIConfigStore.consentStorageKey(purpose: .mealPhoto, provider: .openai, baseURL: "https://api.openai.com/v1")
        let deepseekChatKey = AIConfigStore.consentStorageKey(purpose: .assistantChat, provider: .deepseek, baseURL: "https://api.deepseek.com/v1")
        #expect(chatConsentKey != mealConsentKey)
        #expect(chatConsentKey != deepseekChatKey)
    }

    @Test("Chinese equipment matcher resolves common aliases and disambiguates cardio vs strength")
    @MainActor
    func testChineseEquipmentFuzzyMatcher() throws {
        let container = NornirModelContainer.makePreviewContainer()
        let context = container.mainContext
        EquipmentCatalogService.seedIfNeeded(in: context)
        let equipments = try context.fetch(FetchDescriptor<GymEquipment>())

        if case .matched(let eq1) = NornirEquipmentMatcher.match(query: "坐姿推胸", equipments: equipments, preferTimed: false) {
            #expect(eq1.remoteKey == "eq-chest-press-machine")
        } else {
            Issue.record("Expected 坐姿推胸 to match eq-chest-press-machine")
        }

        if case .matched(let eq2) = NornirEquipmentMatcher.match(query: "跑步机", equipments: equipments, preferTimed: true) {
            #expect(eq2.remoteKey == "eq-treadmill")
        } else {
            Issue.record("Expected 跑步机 to match eq-treadmill")
        }

        if case .matched(let cardioRow) = NornirEquipmentMatcher.match(query: "划船机", equipments: equipments, preferTimed: true) {
            #expect(cardioRow.remoteKey == "eq-rowing-erg")
        } else {
            Issue.record("Expected timed 划船机 to match eq-rowing-erg")
        }

        if case .matched(let strengthRow) = NornirEquipmentMatcher.match(query: "划船机", equipments: equipments, preferTimed: false) {
            #expect(strengthRow.remoteKey == "eq-seated-cable-row")
        } else {
            Issue.record("Expected strength 划船机 to match eq-seated-cable-row")
        }
    }

    @Test("训练助手保留周计划，按 ID 独立管理同日多场并禁止并行开练")
    @MainActor
    func testAssistantSameDaySessions() async throws {
        let container = NornirModelContainer.makePreviewContainer()
        let context = container.mainContext
        WorkoutTemplateSeeder.seedIfNeeded(in: context)
        let day = try #require(DayKeyFormatter.date(from: "2026-12-28"))
        let scope = AIAssistantDataScope(allowTrain: true, allowBody: false, allowMeals: false, allowSpend: false)
        func call(_ name: String, _ args: String) async -> AssistantToolExecutionOutcome {
            await NornirAIToolExecutor.execute(toolName: name, argumentsJSON: args, in: context, scope: scope, selectedDate: day)
        }
        let weekly = await call("set_weekly_plan", #"{"weekStart":"2026-12-28","scope":"repeatsWeekly","days":[{"weekday":1,"action":"workout","title":"晨练","templateKey":"tpl-preset-push"}]}"#)
        let duplicate = await call("set_weekly_plan", #"{"weekStart":"2026-12-28","days":[{"weekday":1,"action":"clear"},{"weekday":1,"action":"rest"}]}"#)
        #expect(weekly.succeeded && !duplicate.succeeded)
        let extra = await call("save_workout_plan_task", #"{"day":"2026-12-28","title":"晚练","templateKey":"tpl-preset-push","additional":true}"#)
        let sessions = try context.fetch(FetchDescriptor<WorkoutSession>())
        #expect(extra.succeeded && sessions.count == 2)
        let entries = try context.fetch(FetchDescriptor<WeeklyPlanEntry>())
        let nextWeek = try #require(DayKeyFormatter.date(from: "2027-01-04"))
        #expect(WorkoutPlanResolver.resolveWeeklyEntry(for: day, entries: entries) == nil)
        #expect(WorkoutPlanResolver.resolveWeeklyEntry(for: nextWeek, entries: entries)?.title == "晨练")
        let first = try #require(sessions.first { $0.title == "晨练" })
        let second = try #require(sessions.first { $0.title == "晚练" })
        #expect(first.templateKey == second.templateKey && first.id != second.id)
        #expect(first.plannedItems.count > 1 && extra.resultJSON.contains(second.id.uuidString))

        let started = await call("update_workout_session", #"{"sessionId":"\#(first.id)","action":"start"}"#)
        let third = await call("save_workout_plan_task", #"{"day":"2026-12-28","title":"拉伸"}"#)
        let renamed = await call("save_workout_plan_task", #"{"sessionId":"\#(second.id)","day":"2026-12-28","title":"晚间跑步"}"#)
        let blocked = await call("update_workout_session", #"{"sessionId":"\#(second.id)","action":"start"}"#)
        #expect(started.succeeded && third.succeeded && renamed.succeeded && !blocked.succeeded)
        #expect(first.status == .inProgress && first.title == "晨练")
        #expect(second.status == .planned && second.title == "晚间跑步")
        #expect(try context.fetchCount(FetchDescriptor<WorkoutSession>()) == 3)

        let item = try #require(first.plannedItems.first)
        for index in 1...51 {
            context.insert(WorkoutSetLog(performedAt: day, equipmentKey: item.equipmentKey, equipmentNameSnapshot: item.equipmentName,
                                         categoryKeySnapshot: item.categoryKey, setIndex: index, weight: 20, reps: 8,
                                         sessionId: first.id, sessionItemId: item.id))
        }
        try context.save()
        let finished = await call("update_workout_session", #"{"sessionId":"\#(first.id)","action":"finish"}"#)
        let next = await call("update_workout_session", #"{"sessionId":"\#(second.id)","action":"start"}"#)
        #expect(finished.succeeded && next.succeeded && first.status == .completed && second.status == .inProgress)
        let read = await call("get_workouts", #"{"id":"\#(first.id)"}"#)
        let result = try #require(JSONSerialization.jsonObject(with: Data(read.resultJSON.utf8)) as? [String: Any])
        #expect((result["logs"] as? [[String: Any]])?.count == 51)
        #expect(!read.resultJSON.contains(second.id.uuidString))
        let request = await call("delete_workout_record", #"{"kind":"session","id":"\#(second.id)"}"#)
        let confirmation = try #require(request.pendingDelete)
        _ = await NornirAIToolExecutor.executeConfirmedDelete(confirmation, in: context)
        let remaining = try context.fetch(FetchDescriptor<WorkoutSession>())
        #expect(remaining.count == 2 && remaining.contains { $0.id == first.id })
        #expect(try context.fetchCount(FetchDescriptor<WorkoutSetLog>()) == 51)
    }

    @Test("训练助手保留进行中场次的组和动作关联，完成后拒绝跨单位改组")
    @MainActor
    func testAssistantProtectsWorkoutProgressAndUnits() async throws {
        let container = NornirModelContainer.makePreviewContainer()
        let context = container.mainContext
        EquipmentCatalogService.seedIfNeeded(in: context)
        let day = try #require(DayKeyFormatter.date(from: "2026-12-29"))
        let item = WorkoutSessionItem(
            equipmentKey: "eq-chest-press-machine", equipmentName: "坐姿推胸机", categoryKey: "cat-chest",
            phaseRaw: WorkoutPhase.strength.rawValue, unit: "kg", rows: [WorkoutSessionRow(weight: 20, reps: 10)]
        )
        let session = WorkoutSession(dayKey: "2026-12-29", title: "胸部", templateKey: "chest", status: .inProgress, plannedItems: [item])
        let log = WorkoutSetLog(
            performedAt: day, equipmentKey: item.equipmentKey, equipmentNameSnapshot: item.equipmentName,
            categoryKeySnapshot: item.categoryKey, weight: 20, reps: 10, isPR: true, sessionId: session.id, sessionItemId: item.id
        )
        context.insert(session)
        context.insert(log)
        try context.save()

        func run(_ tool: String, _ fields: String) async -> AssistantToolExecutionOutcome {
            await NornirAIToolExecutor.execute(
                toolName: tool, argumentsJSON: #"{"sessionId":"\#(session.id)",\#(fields)}"#,
                in: context, scope: AIAssistantDataScope(allowTrain: true, allowBody: false, allowMeals: false, allowSpend: false),
                selectedDate: day
            )
        }
        let exercises = #""exercises":[{"equipment":"坐姿推胸","work":{"unit":"lb","sets":[{"weight":45,"reps":8}]}}]"#
        for (tool, fields) in [
            ("log_completed_workout", #""day":"2026-12-29",\#(exercises)"#),
            ("save_workout_plan_task", #""title":"替换","day":"2026-12-29",\#(exercises)"#),
            ("save_workout_plan_task", #""title":"改期","day":"2026-12-30""#),
            ("update_workout_session", #""action":"edit",\#(exercises)"#)
        ] {
            let result = await run(tool, fields)
            #expect(!result.succeeded && result.resultJSON.contains("session_has_logs"))
        }
        #expect(session.status == .inProgress && session.title == "胸部" && session.dayKey == log.dayKey)
        let renamed = await run("save_workout_plan_task", #""title":"推胸","day":"2026-12-29""#)
        #expect(renamed.succeeded && session.title == "推胸" && session.templateKey == "chest")
        let finished = await run("update_workout_session", #""action":"finish""#)
        #expect(finished.succeeded && session.status == .completed)
        let edit = await run("update_workout_session", #""action":"edit","logId":"\#(log.id)",\#(exercises)"#)
        #expect(!edit.succeeded && edit.resultJSON.contains("unit_mismatch"))
        #expect(log.weight == 20 && log.reps == 10 && log.unit == "kg" && log.isPR)
        #expect(session.plannedItems == [item] && log.sessionItemId == item.id)
        #expect(try context.fetchCount(FetchDescriptor<WorkoutSetLog>()) == 1)
    }

    @Test("AI tool log_completed_workout saves 60m chest+treadmill atomically, supports undo, and gates deletes on confirmation")
    @MainActor
    func testAIAssistantEndToEndReadWriteAndSafetyGates() async throws {
        let container = NornirModelContainer.makePreviewContainer()
        let context = container.mainContext
        EquipmentCatalogService.seedIfNeeded(in: context)
        WorkoutTemplateSeeder.seedIfNeeded(in: context)

        let fullScope = AIAssistantDataScope(allowTrain: true, allowBody: true, allowMeals: true, allowSpend: true)
        let targetDate = DayKeyFormatter.date(from: "2026-12-29")!

        // 1. One-sentence completed workout: 60 min, 坐姿推胸 50kg 4x10, 跑步机 20 min
        let workoutArgs = """
        {
          "day": "2026-12-29",
          "title": "胸部力量 + 有氧",
          "durationMinutes": 60,
          "exercises": [
            {
              "equipment": "坐姿推胸",
              "work": {
                "unit": "kg",
                "sets": [{"weight": 50, "reps": 10, "count": 4}]
              }
            },
            {
              "equipment": "跑步机",
              "work": {
                "phase": "cardio",
                "minutes": 20
              }
            }
          ]
        }
        """

        let outcome = await NornirAIToolExecutor.execute(
            toolName: "log_completed_workout",
            argumentsJSON: workoutArgs,
            in: context,
            scope: fullScope,
            selectedDate: targetDate
        )
        #expect(outcome.succeeded == true)
        #expect(outcome.actionCard != nil)

        let sessions = try context.fetch(FetchDescriptor<WorkoutSession>())
        let logs = try context.fetch(FetchDescriptor<WorkoutSetLog>())
        #expect(sessions.count == 1)
        #expect(sessions[0].status == .completed)
        #expect(sessions[0].durationSeconds == 3600)
        #expect(logs.count == 5)
        #expect(logs.filter { $0.phase == .strength }.count == 4)
        #expect(logs.filter { $0.phase == .cardio }.count == 1)
        let totalVol = logs.reduce(0.0) { $0 + $1.volumeInKg }
        #expect(totalVol == 2000.0)

        // 2. Completed workout strictly locks structure: appending new exercises is rejected,
        //    while editing mistaken weight/reps on an existing exercise succeeds and updates volume!
        let sid = sessions[0].id.uuidString
        let appendBlocked = await NornirAIToolExecutor.execute(
            toolName: "update_workout_session",
            argumentsJSON: """
            {"sessionId":"\(sid)","action":"append","exercises":[{"equipment":"高位下拉","work":{"unit":"kg","sets":[{"weight":45,"reps":10,"count":3}]}}]}
            """,
            in: context,
            scope: fullScope,
            selectedDate: targetDate
        )
        #expect(appendBlocked.succeeded == false)

        let editExistingOK = await NornirAIToolExecutor.execute(
            toolName: "update_workout_session",
            argumentsJSON: """
            {"sessionId":"\(sid)","action":"edit","durationMinutes":55,"exercises":[{"equipment":"坐姿推胸","work":{"unit":"kg","sets":[{"weight":55,"reps":10,"count":4}]}}]}
            """,
            in: context,
            scope: fullScope,
            selectedDate: targetDate
        )
        #expect(editExistingOK.succeeded == true)
        let editedLogs = try context.fetch(FetchDescriptor<WorkoutSetLog>())
        #expect(editedLogs.count == 5)
        #expect(editedLogs.reduce(0.0) { $0 + $1.volumeInKg } == 2200.0)
        #expect((try context.fetch(FetchDescriptor<WorkoutSession>()))[0].durationSeconds == 3300)

        let second = try #require(editedLogs.first { $0.phase == .strength && $0.setIndex == 2 })
        let group = await NornirAIToolExecutor.execute(
            toolName: "get_workouts", argumentsJSON: #"{"id":"\#(second.id)"}"#,
            in: context, scope: fullScope, selectedDate: targetDate
        )
        #expect(group.resultJSON.contains(second.id.uuidString))
        let item = try #require(second.sessionItemId)
        #expect(group.resultJSON.contains(item.uuidString))
        let plan = await NornirAIToolExecutor.execute(
            toolName: "get_workouts", argumentsJSON: #"{"id":"\#(item)"}"#,
            in: context, scope: fullScope, selectedDate: targetDate
        )
        let detail = try #require(JSONSerialization.jsonObject(with: Data(plan.resultJSON.utf8)) as? [String: Any])
        let session = try #require((detail["sessions"] as? [[String: Any]])?.first)
        let items = try #require(session["items"] as? [[String: Any]])
        #expect(items.count == 1 && items.first?["unit"] as? String == "kg")
        let rows = try #require(items.first?["rows"] as? [[String: Any]])
        #expect(rows.count == 4 && rows.first?["weight"] as? Double == 55 && rows.first?["reps"] as? Int == 10)
        let singleEdit = await NornirAIToolExecutor.execute(
            toolName: "update_workout_session",
            argumentsJSON: """
            {"sessionId":"\(sid)","action":"edit","logId":"\(second.id)","exercises":[{"equipment":"坐姿推胸","work":{"sets":[{"weight":60,"reps":8}]}}]}
            """,
            in: context, scope: fullScope, selectedDate: targetDate
        )
        #expect(singleEdit.succeeded && second.weight == 60 && second.reps == 8)
        #expect(editedLogs.filter { $0.weight == 55 }.count == 3)
        #expect(sessions[0].plannedItems.first?.rows.count == 4)

        // 3. Delete tool MUST NEVER delete immediately; it returns a PendingDeleteConfirmation
        let deleteArgs = """
        {"kind": "session", "id": "\(sid)"}
        """
        let delReq = await NornirAIToolExecutor.execute(
            toolName: "delete_workout_record",
            argumentsJSON: deleteArgs,
            in: context,
            scope: fullScope,
            selectedDate: targetDate
        )
        #expect(delReq.pendingDelete != nil)
        #expect((try context.fetch(FetchDescriptor<WorkoutSession>())).count == 1)

        // 3. Undo removes created session + all 5 logs cleanly
        if let undo = outcome.actionCard?.undoPayload {
            let undone = await NornirAIToolExecutor.performUndo(undo, in: context)
            #expect(undone == true)
            #expect((try context.fetch(FetchDescriptor<WorkoutSession>())).isEmpty)
            #expect((try context.fetch(FetchDescriptor<WorkoutSetLog>())).isEmpty)
        } else {
            Issue.record("Expected undoPayload on workout actionCard")
        }

        // 4. Multi-domain write: lunch 520 kcal + ¥38 dining expense
        let mealOutcome = await NornirAIToolExecutor.execute(
            toolName: "log_meal",
            argumentsJSON: #"{"occurredAt":"2026-12-29T12:15:00+08:00","title":"鸡胸肉沙拉","mealType":"lunch","kcal":520,"proteinG":42}"#,
            in: context,
            scope: fullScope,
            selectedDate: targetDate
        )
        let spendOutcome = await NornirAIToolExecutor.execute(
            toolName: "log_expense",
            argumentsJSON: #"{"occurredAt":"2026-12-29T12:15:00+08:00","amountFen":3800,"category":"dining","isIncome":false,"merchant":"鸡胸肉沙拉午餐"}"#,
            in: context,
            scope: fullScope,
            selectedDate: targetDate
        )
        #expect(mealOutcome.succeeded == true)
        #expect(spendOutcome.succeeded == true)
        #expect((try context.fetch(FetchDescriptor<MealRecord>())).first?.effectiveCalories == 520)
        #expect((try context.fetch(FetchDescriptor<ExpenseRecord>())).first?.amount == 38.0)

        // 5. Permission gate blocks spend tools when allowSpend is false
        let restrictedScope = AIAssistantDataScope(allowTrain: true, allowBody: true, allowMeals: true, allowSpend: false)
        let blocked = await NornirAIToolExecutor.execute(
            toolName: "get_expenses",
            argumentsJSON: #"{"from":"2026-12-01","to":"2026-12-31"}"#,
            in: context,
            scope: restrictedScope,
            selectedDate: targetDate
        )
        #expect(blocked.succeeded == false)

        // 6. Full AI exercise catalog CRUD: add (with Chinese category & default unit) -> update -> delete confirmation -> execute
        let addEq = await NornirAIToolExecutor.execute(
            toolName: "add_custom_equipment",
            argumentsJSON: #"{"name":"保加利亚分腿蹲","categoryKey":"腿部","aliases":["单腿蹲","分腿蹲"]}"#,
            in: context,
            scope: fullScope,
            selectedDate: targetDate
        )
        #expect(addEq.succeeded == true)
        let createdEq = (try context.fetch(FetchDescriptor<GymEquipment>())).first { $0.name == "保加利亚分腿蹲" }
        #expect(createdEq != nil)
        #expect(createdEq?.categoryKey == "cat-legs")
        #expect(createdEq?.defaultUnit == "kg")

        let updateEq = await NornirAIToolExecutor.execute(
            toolName: "manage_equipment_catalog",
            argumentsJSON: #"{"action":"update","equipmentKey":"保加利亚分腿蹲","name":"哑铃保加利亚分腿蹲","unit":"lb"}"#,
            in: context,
            scope: fullScope,
            selectedDate: targetDate
        )
        #expect(updateEq.succeeded == true)
        #expect((try context.fetch(FetchDescriptor<GymEquipment>())).first { $0.remoteKey == createdEq?.remoteKey }?.name == "哑铃保加利亚分腿蹲")
        #expect((try context.fetch(FetchDescriptor<GymEquipment>())).first { $0.remoteKey == createdEq?.remoteKey }?.defaultUnit == "lb")

        let deleteEqReq = await NornirAIToolExecutor.execute(
            toolName: "manage_equipment_catalog",
            argumentsJSON: #"{"action":"delete","equipmentKey":"哑铃保加利亚分腿蹲"}"#,
            in: context,
            scope: fullScope,
            selectedDate: targetDate
        )
        #expect(deleteEqReq.pendingDelete != nil)
        if let pending = deleteEqReq.pendingDelete {
            let receipt = await NornirAIToolExecutor.executeConfirmedDelete(pending, in: context)
            #expect(receipt.contains("删除"))
            #expect((try context.fetch(FetchDescriptor<GymEquipment>())).first { $0.remoteKey == createdEq?.remoteKey } == nil)
        }
    }

    @Test("失效模板和不存在的日期不能覆盖周计划或新增模板")
    @MainActor
    func testAssistantRejectsStalePlans() async throws {
        let container = NornirModelContainer.makePreviewContainer()
        let context = container.mainContext
        let scope = AIAssistantDataScope(allowTrain: true, allowBody: false, allowMeals: false, allowSpend: false)
        let day = DayKeyFormatter.date(from: "2026-12-14")!
        func call(_ name: String, _ args: String) async -> AssistantToolExecutionOutcome {
            await NornirAIToolExecutor.execute(toolName: name, argumentsJSON: args, in: context, scope: scope, selectedDate: day)
        }
        let initial = await call("set_weekly_plan", #"{"weekStart":"2026-12-14","scope":"thisWeek","days":[{"weekday":1,"action":"rest"}]}"#)
        #expect(initial.succeeded)
        let badDate = await call("set_weekly_plan", #"{"weekStart":"2026-02-31","scope":"thisWeek","days":[{"weekday":1,"action":"clear"}]}"#)
        let missing = await call("set_weekly_plan", #"{"weekStart":"2026-12-14","scope":"thisWeek","days":[{"weekday":1,"action":"clear"},{"weekday":2,"action":"workout","templateKey":"gone"}]}"#)
        #expect(!badDate.succeeded && !missing.succeeded)
        let entries = try context.fetch(FetchDescriptor<WeeklyPlanEntry>())
        #expect(entries.count == 1 && entries.first?.isRestDay == true)
        let count = try context.fetchCount(FetchDescriptor<WorkoutTemplate>())
        let edit = await call("create_template", #"{"templateKey":"gone","name":"肩部","exercises":[{"equipment":"哑铃侧平举","work":{"sets":[{"weight":10,"reps":12}]}}]}"#)
        #expect(!edit.succeeded)
        #expect(try context.fetchCount(FetchDescriptor<WorkoutTemplate>()) == count)
    }

    @Test("Assistant edits by original ID and preserves unrelated data, refuses stale IDs and confirms deletes")
    @MainActor
    func testAssistantRecordEdits() async throws {
        let container = NornirModelContainer.makePreviewContainer()
        let context = container.mainContext
        let scope = AIAssistantDataScope(allowTrain: true, allowBody: true, allowMeals: true, allowSpend: true)
        let day = DayKeyFormatter.date(from: "2026-12-20")!
        func call(_ tool: String, _ args: String) async -> AssistantToolExecutionOutcome {
            await NornirAIToolExecutor.execute(toolName: tool, argumentsJSON: args, in: context, scope: scope, selectedDate: day)
        }
        let time = day.addingTimeInterval(-13729)
        let body = BodyMetricRecord(recordedAt: time, weightKg: 61, bodyFatPercent: 16, estimationMethod: .aiPhoto,
                                    note: "晚间", waistCm: 73, syncedToHealthKit: true, photoData: Data([1, 2]))
        context.insert(body)
        try context.save()
        let created = await call("log_body_metric", #"{"recordedAt":"2026-12-20","weightKg":65}"#)
        #expect(created.actionCard?.undoPayload != nil)
        let id = body.id.uuidString
        let target = #"{"id":"\#(id)"}"#
        let query = await call("get_body_metrics", target)
        let result = try #require(JSONSerialization.jsonObject(with: Data(query.resultJSON.utf8)) as? [String: Any])
        #expect(result["count"] as? Int == 1)
        #expect(result["latestWeightId"] as? String == body.id.uuidString)
        let edit = await call("log_body_metric", #"{"id":"\#(body.id)","weightKg":62.35}"#)
        #expect(edit.succeeded && edit.actionCard?.undoPayload == nil)
        #expect(body.weightKg == 62.35 && body.recordedAt == time && !body.syncedToHealthKit)
        #expect(body.note == "晚间" && body.bodyFatPercent == 16 && body.waistCm == 73)
        #expect(body.photoData == Data([1, 2]) && body.estimationMethod == .aiPhoto)
        let locked = await call("log_body_metric", #"{"id":"\#(body.id)","bodyFatPercent":20,"weightKg":67}"#)
        #expect(!locked.succeeded && body.weightKg == 62.35 && body.bodyFatPercent == 16)
        let invalidTime = await call("log_body_metric", #"{"id":"\#(id)","recordedAt":"2026-02-31","weightKg":71}"#)
        #expect(!invalidTime.succeeded && body.weightKg == 62.35 && body.recordedAt == time)
        let dayOnly = await call("log_body_metric", #"{"id":"\#(id)","recordedAt":"\#(body.dayKey)","note":"修改后"}"#)
        #expect(dayOnly.succeeded && body.recordedAt == time && body.note == "修改后")
        let request = await call("delete_body_metric", target)
        let confirmation = try #require(request.pendingDelete)
        #expect(try context.fetchCount(FetchDescriptor<BodyMetricRecord>()) == 2)
        _ = await NornirAIToolExecutor.executeConfirmedDelete(confirmation, in: context)
        let stale = await call("log_body_metric", #"{"id":"\#(id)","weightKg":72}"#)
        #expect(!stale.succeeded)
        #expect(try context.fetchCount(FetchDescriptor<BodyMetricRecord>()) == 1)

        let meal = MealRecord(occurredAt: time, mealType: .dinner, title: "牛排", baseCalories: 330, baseProtein: 30, portionMultiplier: 1.5)
        meal.syncedToHealthKit = true
        context.insert(meal)
        try context.save()
        let changeMeal = await call("log_meal", #"{"id":"\#(meal.id)","title":"菲力"}"#)
        #expect(changeMeal.succeeded && meal.title == "菲力" && meal.mealType == .dinner)
        #expect(meal.occurredAt == time && meal.effectiveCalories == 495 && meal.effectiveProtein == 45)
        #expect(meal.syncedToHealthKit)
        let changePortion = await call("log_meal", #"{"id":"\#(meal.id)","portionMultiplier":2}"#)
        #expect(changePortion.succeeded && !meal.syncedToHealthKit && meal.effectiveCalories == 660)
        let expense = await call("log_expense", #"{"occurredAt":"2026-12-20","amountFen":5000,"merchant":"A","isIncome":false,"category":"fitness","note":"年卡"}"#)
        #expect(expense.succeeded)
        let bill = try #require(context.fetch(FetchDescriptor<ExpenseRecord>()).first)
        let changeBill = await call("log_expense", #"{"id":"\#(bill.id)","amountFen":5500}"#)
        #expect(changeBill.succeeded && changeBill.actionCard?.footerNote == nil)
        #expect(bill.amount == 55 && bill.merchant == "A" && bill.note == "年卡" && bill.category == .fitness)
    }

    @Test("AI vision lenient JSON parsing, visionModelName routing, and safe history window")
    func testAIVisionLenientParsingAndSafeHistoryWindow() throws {
        // 1. Balanced brace extraction ignores earlier prose braces and markdown fences
        let noisyOutput = """
        思考摘要 {注意份量}：
        ```json
        {
          "title": "红烧牛肉面",
          "items": [
            {
              "name": "卤牛肉",
              "estimated_grams": "120g",
              "calories": "240 kcal",
              "protein": 28.5,
              "carbs": "2",
              "fat": 12
            },
            {
              "name": "面条与青菜",
              "estimatedGrams": 250.4,
              "calories": 360,
              "proteinGrams": 11,
              "carbsGrams": 68,
              "fatGrams": 4.5
            }
          ]
        }
        ```
        """
        let meal = try AIVisionService.parseMealAnalysis(from: noisyOutput)
        #expect(meal.title == "红烧牛肉面")
        #expect(meal.items.count == 2)
        #expect(meal.items[0].estimatedGrams == 120)
        #expect(meal.items[0].calories == 240.0)
        #expect(meal.items[1].estimatedGrams == 250)
        #expect(meal.totalCalories == 600.0)

        // 2. Lenient body fat parsing with percentage string & snake_case
        let bfRaw = #"{"estimated_percent": "18.4%", "visual_observations": "腹部线条初现"}"#
        let bf = try AIVisionService.parseBodyFatAnalysis(from: bfRaw, sex: .male)
        #expect(abs(bf.estimatedPercent - 18.4) < 0.01)
        #expect(bf.visualObservations == "腹部线条初现")

        // 3. Separate visionModelName routing
        let defaultSnap = AIConfigurationSnapshot(provider: .openai, baseURL: "https://api.openai.com/v1", modelName: "gpt-5-mini", apiKey: "sk-test")
        #expect(defaultSnap.forVision().modelName == "gpt-5-mini")
        let splitSnap = AIConfigurationSnapshot(provider: .deepseek, baseURL: "https://proxy.example.com/v1", modelName: "deepseek-chat", apiKey: "sk-test", visionModelName: "gpt-4.1-mini")
        #expect(splitSnap.forVision().modelName == "gpt-4.1-mini")

        // 4. Safe history window never starts with orphan `tool` or `assistant` messages
        let rawHistory: [[String: Any]] = [
            ["role": "tool", "tool_call_id": "call_old", "content": "{}"],
            ["role": "assistant", "content": "old reply"],
            ["role": "user", "content": "hello"],
            ["role": "assistant", "content": "hi"]
        ]
        let windowed = AssistantConversationStore.safeHistoryWindow(from: rawHistory, maxMessages: 4)
        #expect(windowed.count == 2)
        #expect((windowed.first?["role"] as? String) == "user")
    }

    @Test("NornirLogStore enforces memory/disk caps, privacy redaction, export, and signed .shortcut bundles exist")
    func testLogStoreBudgetsRedactionAndSignedShortcuts() throws {
        let baseTmp = URL(fileURLWithPath: NSTemporaryDirectory(), isDirectory: true)
            .appendingPathComponent("nornir-log-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: baseTmp) }

        let store = NornirLogStore(
            baseCachesDirectory: baseTmp.appendingPathComponent("caches", isDirectory: true),
            baseTempDirectory: baseTmp.appendingPathComponent("tmp", isDirectory: true)
        )

        // 1. Privacy redaction + truncation
        let dirty = "Authorization: Bearer sk-1234567890abcdef token=sk-abcdefghijklmno123 img=data:image/jpeg;base64,ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890 " + String(repeating: "x", count: 700)
        let sanitized = NornirLogStore.sanitizeAndTruncate(dirty)
        #expect(!sanitized.contains("sk-1234567890abcdef"))
        #expect(!sanitized.contains("sk-abcdefghijklmno123"))
        #expect(!sanitized.contains("ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890"))
        #expect(sanitized.contains("[REDACTED]"))
        #expect(sanitized.contains("[IMAGE_BASE64_OMITTED]"))
        #expect(sanitized.count <= NornirLogStore.maxMessageLength + 1)

        // 2. Blast >700 KB across 1,500 lines: verify RAM <= 300 entries and disk <= 512 KB hard cap
        let padding = String(repeating: "A", count: 460)
        for i in 0..<1500 {
            store.info(.ai, "stress-line-\(i) \(padding)")
        }
        let stats = store.storageStats()
        #expect(stats.memoryEntryCount == NornirLogStore.maxMemoryEntries)
        #expect(stats.diskBytesUsed > 0)
        #expect(stats.diskBytesUsed <= NornirLogStore.maxTotalDiskBytes)
        #expect(stats.fileCount <= 2)

        // 3. Export produces a shareable .txt bundle
        let exported = store.createShareableLogFile()
        #expect(exported != nil)
        if let exported {
            let text = try String(contentsOf: exported, encoding: .utf8)
            #expect(text.contains("Nornir 诊断日志报告"))
        }

        // 4. Clear releases memory & disk cleanly to 0
        store.clearAllLogs()
        let afterClear = store.storageStats()
        #expect(afterClear.memoryEntryCount == 0)
        #expect(afterClear.diskBytesUsed == 0)

        // 5. Verify both Apple-signed AEA1 .shortcut files are bundled inside Nornir.app
        for resName in ["NornirBackTapScreenshot", "NornirBankSMSAuto"] {
            let url = Bundle.main.url(forResource: resName, withExtension: "shortcut")
            #expect(url != nil)
            if let url {
                let bytes = try Data(contentsOf: url)
                #expect(bytes.count > 1024)
                #expect(String(data: bytes.prefix(4), encoding: .ascii) == "AEA1")
            }
        }

        // 6. Verify Apple Pay localized currency parsing & transit card auto-categorization
        #expect(LogTransactionIntent.parseCurrencyAmount("¥19.90") == 19.9)
        #expect(LogTransactionIntent.parseCurrencyAmount("CN¥ 1,280.50") == 1280.5)
        #expect(LogTransactionIntent.parseCurrencyAmount("$12.50") == 12.5)
        #expect(LogTransactionIntent.parseCurrencyAmount("0") == nil)
        #expect(LogTransactionIntent.inferApplePayCategory(merchant: "", cardName: "京津冀互联互通卡", note: "") == .transport)
    }

    @Test("Tab bar order normalization, all 6 permutations, and launch tab preference resolution")
    func testTabOrderNormalizationAndLaunchPreference() {
        // 1. Corrupt / empty / duplicate / unknown persistence normalization
        #expect(NornirTab.parseOrder(nil) == [.train, .meals, .spend])
        #expect(NornirTab.parseOrder("") == [.train, .meals, .spend])
        #expect(NornirTab.parseOrder("unknown,foo") == [.train, .meals, .spend])
        #expect(NornirTab.parseOrder("spend,spend,train") == [.spend, .train, .meals])
        #expect(NornirTab.parseOrder("meals,unknown") == [.meals, .train, .spend])

        // 2. All 6 permutations serialize & parse cleanly
        let permutations: [[NornirTab]] = [
            [.train, .meals, .spend],
            [.train, .spend, .meals],
            [.meals, .train, .spend],
            [.meals, .spend, .train],
            [.spend, .train, .meals],
            [.spend, .meals, .train]
        ]
        for order in permutations {
            let serialized = NornirTab.serializeOrder(order)
            #expect(NornirTab.parseOrder(serialized) == order)
            #expect(LaunchTabPreference.first.resolveInitialTab(tabOrder: order, lastSelectedTab: .spend) == order.first)
        }

        // 3. All 5 launch strategies
        let customOrder: [NornirTab] = [.meals, .spend, .train]
        #expect(LaunchTabPreference.first.resolveInitialTab(tabOrder: customOrder, lastSelectedTab: .train) == .meals)
        #expect(LaunchTabPreference.last.resolveInitialTab(tabOrder: customOrder, lastSelectedTab: .spend) == .spend)
        #expect(LaunchTabPreference.last.resolveInitialTab(tabOrder: customOrder, lastSelectedTab: nil) == .meals)
        #expect(LaunchTabPreference.train.resolveInitialTab(tabOrder: customOrder, lastSelectedTab: .spend) == .train)
        #expect(LaunchTabPreference.meals.resolveInitialTab(tabOrder: customOrder, lastSelectedTab: .train) == .meals)
        #expect(LaunchTabPreference.spend.resolveInitialTab(tabOrder: customOrder, lastSelectedTab: .train) == .spend)
    }

    @Test("Warmup and stretch combined logs sync to individual catalog equipment items")
    func testWarmupAndStretchEquipmentMatching() {
        let combinedWarmup = WorkoutSetLog(
            equipmentKey: "eq-warmup-shoulder",
            equipmentNameSnapshot: "肩袖与上肢激活 · 热身泡沫轴放松",
            categoryKeySnapshot: "cat-warmup",
            phase: .warmup,
            weight: 8,
            unit: "min",
            reps: 1
        )
        #expect(combinedWarmup.matchesEquipment(remoteKey: "eq-warmup-shoulder", name: "肩袖与上肢激活"))
        #expect(combinedWarmup.matchesEquipment(remoteKey: "eq-warmup-foam", name: "热身泡沫轴放松"))
        #expect(!combinedWarmup.matchesEquipment(remoteKey: "eq-warmup-hips", name: "动态开髋与下肢激活"))
    }

    @Test("Adaptive mealtime learner, widget state priority, milestone tiers, and interactive mutations")
    func testWidgetMealtimeLearnerAndInteractiveMutations() {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(secondsFromGMT: 8 * 3600)!
        func makeDate(day: Int, hour: Int, minute: Int) -> Date {
            cal.date(from: DateComponents(year: 2026, month: 12, day: day, hour: hour, minute: minute))!
        }

        // 1. Learn custom lunch (~13:10) & dinner (~19:40) from photo timestamps
        let samples = [
            MealTimeSample(mealTypeRaw: "午餐", occurredAt: makeDate(day: 25, hour: 13, minute: 0)),
            MealTimeSample(mealTypeRaw: "午餐", occurredAt: makeDate(day: 26, hour: 13, minute: 10)),
            MealTimeSample(mealTypeRaw: "午餐", occurredAt: makeDate(day: 27, hour: 13, minute: 20)),
            MealTimeSample(mealTypeRaw: "晚餐", occurredAt: makeDate(day: 26, hour: 19, minute: 30)),
            MealTimeSample(mealTypeRaw: "晚餐", occurredAt: makeDate(day: 27, hour: 19, minute: 50))
        ]
        let learned = LearnedMealSchedule.learn(from: samples, calendar: cal)
        #expect(learned.isLearned(for: .lunch))
        #expect(learned.lunchMinute == 13 * 60 + 10)
        #expect(learned.isLearned(for: .dinner))
        #expect(learned.dinnerMinute == 19 * 60 + 40)
        #expect(!learned.isLearned(for: .breakfast))

        // Active nudge at 13:05 when lunch not logged, auto-cleared once lunch is logged
        let check1305 = makeDate(day: 29, hour: 13, minute: 5)
        let nudge = learned.activeMealNudge(at: check1305, loggedMealTypesToday: [], calendar: cal)
        #expect(nudge?.slot == .lunch)
        #expect(learned.activeMealNudge(at: check1305, loggedMealTypesToday: ["午餐"], calendar: cal) == nil)

        // 2. Milestone tiers by cumulative training days
        #expect(NonoMilestoneTier.forTrainingDays(0) == .starter)
        #expect(NonoMilestoneTier.forTrainingDays(4) == .spark)
        #expect(NonoMilestoneTier.forTrainingDays(9) == .fire)
        #expect(NonoMilestoneTier.forTrainingDays(18) == .legend)

        // 3. Widget priority & optimistic interactive buttons (+1 set, +30s rest, skip rest, 400ms debounce)
        let suiteName = "nornir.test.widget.\(UUID().uuidString)"
        let testDefaults = UserDefaults(suiteName: suiteName)!
        defer { testDefaults.removePersistentDomain(forName: suiteName) }

        let now = makeDate(day: 29, hour: 13, minute: 5)
        let snap = NornirWidgetSnapshot(
            updatedAt: now,
            dayKey: "2026-12-29",
            mealSchedule: learned,
            loggedMealTypesToday: [],
            todayCalories: 400,
            dailyCalorieGoal: 2100,
            workoutMode: .planned,
            sessionId: UUID().uuidString,
            planTitle: "胸肩训练",
            exercises: [
                WidgetExerciseProgress(
                    id: "item-1",
                    equipmentKey: "eq-bench",
                    equipmentName: "杠铃平板卧推",
                    categoryKey: "cat-chest",
                    phaseRaw: WorkoutPhase.strength.rawValue,
                    unit: "kg",
                    targetWeight: 60,
                    targetReps: 10,
                    isTimed: false,
                    completedSets: 0,
                    totalSets: 2
                )
            ],
            restEndsAt: nil,
            defaultRestSeconds: 90,
            todayCompletedSets: 0,
            todayTotalVolumeKg: 0,
            totalTrainingDays: 7,
            currentStreakDays: 3,
            trainedDaysThisWeek: 3,
            trainedWeekdaysMask: 0b0000111
        )
        NornirWidgetStore.saveSnapshot(snap, to: testDefaults, reloadWidgets: false)

        // When planned during lunch window, mealtime nudge takes precedence over planned workout
        let plannedAtLunch = NornirWidgetDisplayState.resolve(snapshot: snap, at: now, calendar: cal)
        #expect(plannedAtLunch.pose == .hungry)

        // Start workout -> active workout takes priority even during lunch window!
        let started = NornirWidgetStore.applyStartPlannedWorkout(sessionId: snap.sessionId, now: now, in: testDefaults, reloadWidgets: false)
        #expect(started.workoutMode == .inProgress)
        let activeState = NornirWidgetDisplayState.resolve(snapshot: started, at: now, calendar: cal)
        #expect(activeState.kind == .workoutActive)

        // Tap +1 set -> increments sets, computes volume, auto-starts 90s rest
        let afterSet1 = NornirWidgetStore.applyCompleteNextSet(sessionId: snap.sessionId, now: now.addingTimeInterval(1), in: testDefaults, reloadWidgets: false)
        #expect(afterSet1.completedPlannedSets == 1)
        #expect(afterSet1.todayTotalVolumeKg == 600)
        #expect(afterSet1.restEndsAt != nil)

        // Rapid double-tap within 200ms is debounced (still 1 set!)
        let debounced = NornirWidgetStore.applyCompleteNextSet(sessionId: snap.sessionId, now: now.addingTimeInterval(1.2), in: testDefaults, reloadWidgets: false)
        #expect(debounced.completedPlannedSets == 1)

        // Extend rest +30s
        let extended = NornirWidgetStore.applyExtendRest(addedSeconds: 30, sessionId: snap.sessionId, now: now.addingTimeInterval(2), in: testDefaults, reloadWidgets: false)
        #expect(extended.restEndsAt!.timeIntervalSince(afterSet1.restEndsAt!) >= 29)

        // Skip rest
        let skipped = NornirWidgetStore.applySkipRest(sessionId: snap.sessionId, now: now.addingTimeInterval(3), in: testDefaults, reloadWidgets: false)
        #expect(skipped.restEndsAt == nil)
        #expect(NornirWidgetStore.loadPendingActions(from: testDefaults).count == 4)
    }

    @Test("Barcode lookup never fabricates macros and converts kJ nutrition labels accurately")
    func testBarcodeLookupAndNutritionLabelConversion() throws {
        let notFoundData = Data(#"{"code":"6938309713465","status":0,"status_verbose":"product not found"}"#.utf8)
        #expect(BarcodeFoodLookupService.parseOpenFoodFactsResponse(barcode: "6938309713465", data: notFoundData) == nil)

        let cocaData = Data(#"""
        {
          "code": "5449000000996",
          "status": 1,
          "product": {
            "brands": "Coca-Cola",
            "product_name": "Original Taste",
            "quantity": "330 ml",
            "serving_size": "330 ml",
            "nutriments": {
              "energy-kcal_serving": 145,
              "proteins_serving": 0,
              "carbohydrates_serving": 36,
              "fat_serving": 0
            }
          }
        }
        """#.utf8)
        let product = BarcodeFoodLookupService.parseOpenFoodFactsResponse(barcode: "5449000000996", data: cocaData)
        #expect(product != nil)
        #expect(product?.calories == 145)
        #expect(product?.carbsGrams == 36)

        // 34 kJ/100mL & 2g carbs/100mL * 500mL => 41 kcal & 10g carbs
        let converted = BarcodeFoodLookupService.computeFromNutritionLabel(
            energyPer100: 34,
            energyIsKj: true,
            proteinPer100: 0,
            carbsPer100: 2,
            fatPer100: 0,
            netAmount: 500
        )
        #expect(converted.calories == 41)
        #expect(converted.carbsGrams == 10)
    }

    @Test("AIChatToolCall preserves raw Gemini thought_signature payload")
    func testGeminiThoughtSignaturePreserved() throws {
        let rawObj: [String: Any] = [
            "id": "call_1",
            "type": "function",
            "function": ["name": "log_completed_workout", "arguments": "{}"],
            "extra_content": ["google": ["thought_signature": "sig_test_999"]]
        ]
        let rawData = try JSONSerialization.data(withJSONObject: rawObj)
        let call = AIChatToolCall(id: "call_1", name: "log_completed_workout", argumentsJSON: "{}", rawObjectData: rawData)
        let decoded = try JSONSerialization.jsonObject(with: try #require(call.rawObjectData)) as? [String: Any]
        let extra = decoded?["extra_content"] as? [String: Any]
        let google = extra?["google"] as? [String: Any]
        #expect(google?["thought_signature"] as? String == "sig_test_999")
    }

    @Test("ExpenseParserService never misclassifies payment deductions as income (+) despite footer refund/cashback/arrival UI text")
    func testExpenseDeductionSignNotFlippedByReceiptNoise() async {
        // 1. WeChat Pay payment receipt with explicit minus sign AND footer "申请退款" / "金币已到账"
        let wechatWithFooter = """
        12:34
        支付成功
        微信支付有优惠 满10减2
        瑞幸咖啡
        -¥27.50
        收款方 瑞幸咖啡
        付款方式 微信支付 零钱(剩余¥320.50)
        申请退款 · 联系商户退款
        支付有礼 金币已到账
        """
        let wx = ExpenseParserService.parsePaymentText(wechatWithFooter)
        #expect(wx != nil)
        #expect(wx?.amount == 27.50)
        #expect(wx?.isIncome == false)
        #expect(wx?.category == .dining)

        // 2. Alipay receipt without minus sign but with "付款成功" + "笔笔返现" + "余额宝转入" + "申请退款" + "蚂蚁积分+2"
        let alipayWithPromo = """
        付款成功
        ¥38.50
        收款方：滴滴出行
        付款方式：花呗
        申请退款
        笔笔返现 · 蚂蚁积分+2 · 余额宝转入
        """
        let ali = ExpenseParserService.parsePaymentText(alipayWithPromo)
        #expect(ali != nil)
        #expect(ali?.amount == 38.50)
        #expect(ali?.isIncome == false)
        #expect(ali?.category == .transport)

        // 3. WeChat Pay auto-debit notice ("扣费凭证") containing "收款商户" & "申请退款"
        let autoDebit = """
        扣费凭证
        付款金额 ¥6.00
        扣费服务 地铁乘车码
        收款商户 深圳通
        如非本人操作可申请退款
        """
        let debit = ExpenseParserService.parsePaymentText(autoDebit)
        #expect(debit != nil)
        #expect(debit?.amount == 6.0)
        #expect(debit?.isIncome == false)

        // 4. Bank debit SMS containing "消费已入账" and balance
        let debitSMS = "【招商银行】您尾号8821的信用卡在瑞幸咖啡消费人民币27.50元，消费已入账，当前余额12500.00元。"
        let smsParsed = await ExpenseParserService.parseBankDebitSMS(debitSMS, allowRemoteAIFallback: false)
        #expect(smsParsed != nil)
        #expect(smsParsed?.amount == 27.50)
        #expect(smsParsed?.isIncome == false)

        // 5. Genuine income and genuine completed refund STILL classify as income (+)
        let realIncome = """
        收款成功
        +¥500.00
        已存入零钱
        """
        let inc = ExpenseParserService.parsePaymentText(realIncome)
        #expect(inc != nil)
        #expect(inc?.amount == 500.0)
        #expect(inc?.isIncome == true)

        let realRefund = """
        当前状态 已全额退款
        -¥38.50
        退款已到账
        """
        let ref = ExpenseParserService.parsePaymentText(realRefund)
        #expect(ref != nil)
        #expect(ref?.amount == 38.50)
        #expect(ref?.isIncome == true)
    }

    @Test("NutritionLabelOCRParser computes exact kJ->kcal & net-weight scaling and parseMealAnalysis auto-corrects kJ mistakes")
    func testMealOCRLabelMathAndKJAutoCorrection() throws {
        // 1. Chinese packaged bread nutrition label: 1480 kJ/100g, net weight 65g -> 354 kcal/100g, 230 kcal whole piece
        let ocr = """
        高钙水牛乳豆乳餐包
        净含量：65g
        营养成分表
        项目 每100克(g) NRV%
        能量 1480 千焦(kJ) 18%
        蛋白质 8.5克 14%
        脂肪 14.0克 23%
        碳水化合物 48.0克 16%
        """
        let summary = NutritionLabelOCRParser.parse(ocr)
        #expect(summary.hasNutritionTable == true)
        #expect(summary.energyValue == 1480)
        #expect(summary.energyIsKj == true)
        #expect(summary.netWeightAmount == 65)
        #expect(summary.basisAmount == 100)
        #expect(summary.promptReference.contains("354 kcal"))
        #expect(summary.promptReference.contains("230 kcal"))

        // 2. Multi-pack detection: 60g×6 -> single unit 60g, total 360g
        let multiPack = NutritionLabelOCRParser.parse("豆乳餐包 净含量 360g (60g×6) 每100g 能量 1500kJ")
        #expect(multiPack.singleUnitAmount == 60)
        #expect(multiPack.netWeightAmount == 360)

        // 3. parseMealAnalysis detects kJ mistakenly placed in calories field (1155 vs ~275 kcal from macros)
        let kjBugJSON = """
        {
          "title": "高钙水牛乳豆乳餐包",
          "summary": "奶香浓郁",
          "confidenceNote": "按100g估算",
          "items": [
            {
              "name": "高钙水牛乳豆乳餐包",
              "estimatedGrams": 100,
              "calories": 1155,
              "proteinGrams": 8,
              "carbsGrams": 46,
              "fatGrams": 6.5
            }
          ]
        }
        """
        let fixed = try AIVisionService.parseMealAnalysis(from: kjBugJSON)
        #expect(fixed.totalCalories == 276)
        #expect(fixed.confidenceNote.contains("千焦"))

        // 4. Explicit energyUnit = kJ converts cleanly
        let explicitKjJSON = """
        {
          "title": "燕麦牛奶",
          "energyUnit": "kJ",
          "items": [{"name": "燕麦牛奶", "estimatedGrams": 250, "calories": 628, "proteinGrams": 8, "carbsGrams": 18, "fatGrams": 5}]
        }
        """
        let fixedUnit = try AIVisionService.parseMealAnalysis(from: explicitKjJSON)
        #expect(fixedUnit.totalCalories == 150)

        // 5. Alcoholic beverage preserves alcohol kcal (not stripped by macro sum)
        let beerJSON = """
        {
          "title": "精酿啤酒",
          "items": [{"name": "精酿啤酒", "estimatedGrams": 500, "calories": 220, "proteinGrams": 2, "carbsGrams": 15, "fatGrams": 0}]
        }
        """
        let beer = try AIVisionService.parseMealAnalysis(from: beerJSON)
        #expect(beer.totalCalories == 220)
    }

    @Test("Strict 5-gate bank transaction SMS parser handles both 扣款(-) and 加款(+) while blocking chat/personal/OTP/repayment/promo noise")
    func testStrictBankTransactionSMSDebitAndCredit() {
        // 1. Bank deductions (扣款 -)
        let cmbDebit = ExpenseParserService.parseBankTransactionSMS(
            "【招商银行】您账户8821于12月30日18:20在瑞幸咖啡消费人民币27.50元，当前余额12500.00元。",
            senderTitle: "95555"
        )
        #expect(cmbDebit != nil)
        #expect(cmbDebit?.amount == 27.50)
        #expect(cmbDebit?.isIncome == false)
        #expect(cmbDebit?.merchant == "瑞幸咖啡")
        #expect(cmbDebit?.category == .dining)

        let timestampOnlyDebit = ExpenseParserService.parseBankTransactionSMS(
            "【招商银行】您账户8821于12月30日18:20消费人民币27.50元，当前余额12500.00元。",
            senderTitle: "95555"
        )
        #expect(timestampOnlyDebit != nil)
        #expect(timestampOnlyDebit?.amount == 27.50)
        #expect(timestampOnlyDebit?.isIncome == false)
        #expect(timestampOnlyDebit?.merchant == "招商银行扣款")

        let abcNeg = ExpenseParserService.parseBankTransactionSMS(
            "【农业银行】您尾号4321账户12月30日14:30完成微信支付交易人民币-80.00，余额1234.56。"
        )
        #expect(abcNeg != nil)
        #expect(abcNeg?.amount == 80.0)
        #expect(abcNeg?.isIncome == false)

        // 2. Bank credits / salary / transfer-in / refund (加款 +)
        let salary = ExpenseParserService.parseBankTransactionSMS(
            "【招商银行】您账户8821于12月30日10:00工资入账人民币15000.00元，当前余额27500.00元。"
        )
        #expect(salary != nil)
        #expect(salary?.amount == 15000.0)
        #expect(salary?.isIncome == true)
        #expect(salary?.category == .income)

        let transferIn = ExpenseParserService.parseBankTransactionSMS(
            "【工商银行】您尾号1234卡12月30日15:20转入(支付宝提现)2000.00元，余额11800.00元。"
        )
        #expect(transferIn != nil)
        #expect(transferIn?.amount == 2000.0)
        #expect(transferIn?.isIncome == true)
        #expect(transferIn?.merchant == "支付宝提现")

        let refund = ExpenseParserService.parseBankTransactionSMS(
            "【建设银行】您尾号5566信用卡消费退款人民币38.50元，已退回账户。"
        )
        #expect(refund != nil)
        #expect(refund?.amount == 38.50)
        #expect(refund?.isIncome == true)

        // 3. Chat, personal texts, OTPs with amounts, repayments, failed debits, promos, telecom, points MUST ALL BE REJECTED
        let blockedSamples: [(String, String)] = [
            ("张三", "昨天买蛋白粉消费80"),
            ("13800138000", "昨晚吃饭消费80元，转我一下"),
            ("95555", "【招商银行】动态码 123456，您正在进行消费人民币100.00元支付验证，请勿告知他人。"),
            ("95555", "【招商银行】您尾号8821信用卡还款人民币3200.00元已入账。"),
            ("95555", "【招商银行】您12月账单已出，本期应还款人民币3200.00元。"),
            ("95588", "【工商银行】您尾号1234卡余额不足，扣款80.00元失败。"),
            ("95555", "【招商银行】消费满100元最高返现80元，退订回TD。"),
            ("10086", "【中国移动】您本月已消费流量80MB，剩余20GB。"),
            ("95555", "【招商银行】您尾号8821信用卡积分增加80分，当前积分2800。")
        ]
        for (sender, body) in blockedSamples {
            #expect(
                ExpenseParserService.parseBankTransactionSMS(body, senderTitle: sender) == nil,
                "Expected non-transaction SMS to be rejected: \(body)"
            )
        }
    }

    @Test("Equipment-aware cardio specs use 阻尼 for elliptical and WorkoutCalorieEstimator computes accurate burn for Meals link")
    func testCardioEquipmentSpecAndCalorieEstimator() {
        // 1. Elliptical uses 阻尼 (resistance), NEVER incline or speed
        let ellipticalSpec = CardioEquipmentSpec.resolve(equipmentKey: "eq-elliptical", equipmentName: "椭圆机")
        let ellipticalKinds = ellipticalSpec.fields.map(\.kind)
        #expect(ellipticalKinds == [.resistance, .distance, .calories])
        #expect(ellipticalSpec.fields.first?.shortLabel == "阻尼 档")
        #expect(!ellipticalKinds.contains(.incline))
        #expect(!ellipticalKinds.contains(.speed))

        // 2. StairMaster uses 速度档 + 消耗, NEVER incline
        let stairSpec = CardioEquipmentSpec.resolve(equipmentKey: "eq-stairmaster", equipmentName: "爬楼机")
        #expect(stairSpec.fields.map(\.kind) == [.resistance, .calories])

        // 3. Treadmill keeps 坡度 + 速度 + 距离 + 消耗
        let treadmillSpec = CardioEquipmentSpec.resolve(equipmentKey: "eq-treadmill", equipmentName: "跑步机")
        #expect(treadmillSpec.fields.map(\.kind) == [.incline, .speed, .distance, .calories])

        // 4. Elliptical cardioMetricsTags prints "阻尼 8 档"
        let ellipticalLog = WorkoutSetLog(
            equipmentKey: "eq-elliptical",
            equipmentNameSnapshot: "椭圆机",
            categoryKeySnapshot: "cat-cardio",
            phase: .cardio,
            weight: 30,
            unit: "min",
            reps: 1,
            resistanceLevel: 8
        )
        #expect(ellipticalLog.cardioMetricsTags.contains("阻尼 8 档"))

        // 5. Realistic MET & ACSM calorie burn math
        let ellipDefault = WorkoutCalorieEstimator.estimateCardioCalories(
            equipmentKey: "eq-elliptical",
            equipmentName: "椭圆机",
            durationMinutes: 30,
            bodyWeightKg: 70
        )
        let ellipLevel8 = WorkoutCalorieEstimator.estimateCardioCalories(
            equipmentKey: "eq-elliptical",
            equipmentName: "椭圆机",
            durationMinutes: 30,
            bodyWeightKg: 70,
            resistanceLevel: 8
        )
        let ellipLevel12 = WorkoutCalorieEstimator.estimateCardioCalories(
            equipmentKey: "eq-elliptical",
            equipmentName: "椭圆机",
            durationMinutes: 30,
            bodyWeightKg: 70,
            resistanceLevel: 12
        )
        #expect(ellipDefault == 193)
        #expect(ellipLevel8 == 225)
        #expect(ellipLevel12 > ellipLevel8)

        let treadmillIncline = WorkoutCalorieEstimator.estimateCardioCalories(
            equipmentKey: "eq-treadmill",
            equipmentName: "跑步机",
            durationMinutes: 30,
            bodyWeightKg: 70,
            inclinePercent: 12,
            speedKmh: 4.5
        )
        #expect(treadmillIncline >= 265 && treadmillIncline <= 280)

        // 6. Daily burn summary combines explicit cardio, auto-estimated cardio (caloriesBurned == 0), and clamped strength sets
        let session = WorkoutSession(dayKey: "2026-12-30", title: "有氧 + 力量", status: .completed, durationSeconds: 5 * 3600)
        let cardioAuto = WorkoutSetLog(
            equipmentKey: "eq-elliptical",
            equipmentNameSnapshot: "椭圆机",
            categoryKeySnapshot: "cat-cardio",
            phase: .cardio,
            weight: 30,
            unit: "min",
            reps: 1,
            sessionId: session.id,
            resistanceLevel: 8,
            caloriesBurned: 0
        )
        let stairExplicit = WorkoutSetLog(
            equipmentKey: "eq-stairmaster",
            equipmentNameSnapshot: "爬楼机",
            categoryKeySnapshot: "cat-cardio",
            phase: .cardio,
            weight: 20,
            unit: "min",
            reps: 1,
            sessionId: session.id,
            caloriesBurned: 210
        )
        let strengthSets = (1...4).map { idx in
            WorkoutSetLog(
                equipmentKey: "eq-bench-press",
                equipmentNameSnapshot: "杠铃卧推",
                categoryKeySnapshot: "cat-chest",
                phase: .strength,
                setIndex: idx,
                weight: 60,
                unit: "kg",
                reps: 10,
                sessionId: session.id
            )
        }
        let summary = WorkoutCalorieEstimator.dailyBurnSummary(
            logs: [cardioAuto, stairExplicit] + strengthSets,
            sessions: [session],
            bodyWeightKg: 70
        )
        #expect(summary.hasWorkout)
        #expect(summary.cardioKcal == 435) // 225 (auto elliptical lvl 8) + 210 (explicit stairmaster)
        // 4 bench sets (60kg x 10 @ 70kg) clamped cleanly despite 5-hour runaway session timer
        #expect(summary.strengthKcal >= 45 && summary.strengthKcal <= 85)
        #expect(summary.totalBurnedKcal == summary.cardioKcal + summary.strengthKcal)

        // 7. All cardio machines & muscle-group strength METs work (rowing, spin bike, jump rope, legs > arms)
        let rowingKcal = WorkoutCalorieEstimator.estimateCardioCalories(equipmentKey: "eq-rowing-erg", equipmentName: "风阻划船机", durationMinutes: 20, bodyWeightKg: 70, resistanceLevel: 6)
        let bikeKcal = WorkoutCalorieEstimator.estimateCardioCalories(equipmentKey: "eq-spin-bike", equipmentName: "动感单车 / 健身车", durationMinutes: 30, bodyWeightKg: 70, resistanceLevel: 8)
        let jumpRopeKcal = WorkoutCalorieEstimator.estimateCardioCalories(equipmentKey: "eq-jump-rope", equipmentName: "跳绳 / 自由有氧", durationMinutes: 15, bodyWeightKg: 70)
        #expect(rowingKcal > 150)
        #expect(bikeKcal > 200)
        #expect(jumpRopeKcal > 140)

        let legSet = WorkoutCalorieEstimator.estimateStrengthSetCalories(categoryKey: "cat-legs", equipmentName: "史密斯深蹲", weight: 80, unit: "kg", reps: 10, bodyWeightKg: 70)
        let armSet = WorkoutCalorieEstimator.estimateStrengthSetCalories(categoryKey: "cat-arms", equipmentName: "牧师凳弯举机", weight: 15, unit: "kg", reps: 10, bodyWeightKg: 70)
        #expect(legSet > armSet)
    }

    @Test("4-language localization (zh-Hans, zh-Hant, en, ja), equipment translation, currency, and global bank SMS")
    func testFourLanguageLocalizationAndGlobalBankSMS() {
        let prevLang = L10n.preferredLanguage
        let prevCurr = L10n.preferredCurrency
        defer { L10n.update(language: prevLang, currency: prevCurr) }

        L10n.update(language: .en, currency: .usd)
        #expect(L10n.t("训练") == "Train")
        #expect(L10n.t("饮食") == "Meals")
        #expect(L10n.t("账单") == "Spend")
        #expect(L10n.equipmentName(key: "eq-elliptical", fallback: "椭圆机") == "Elliptical")
        #expect(L10n.currencySymbol == "$")

        L10n.update(language: .ja, currency: .jpy)
        #expect(L10n.t("训练") == "トレ")
        #expect(L10n.equipmentName(key: "eq-elliptical", fallback: "椭圆机") == "クロストレーナー")
        #expect(L10n.currencySymbol == "¥")

        L10n.update(language: .zhHant, currency: .twd)
        #expect(L10n.t("训练") == "訓練")
        #expect(L10n.equipmentName(key: "eq-elliptical", fallback: "椭圆机") == "橢圓機")
        #expect(L10n.currencySymbol == "NT$")

        // English & Japanese bank SMS parsing
        let usBank = ExpenseParserService.parseBankTransactionSMS(
            "Chase: Your card ending in 8821 was charged $18.50 at Starbucks.",
            senderTitle: "Chase"
        )
        #expect(usBank != nil)
        #expect(usBank?.amount == 18.50)
        #expect(usBank?.isIncome == false)

        let jpBank = ExpenseParserService.parseBankTransactionSMS(
            "【三井住友カード】ご利用のお知らせ：カード末尾8821にて 1,280円 のご利用がありました。",
            senderTitle: "SMBC"
        )
        #expect(jpBank != nil)
        #expect(jpBank?.amount == 1280.0)
        #expect(jpBank?.isIncome == false)
    }

    @Test("Workout deletion checks the exact target and leaves the source template intact")
    @MainActor
    func testAssistantDeleteLastWorkoutItem() async throws {
        let container = NornirModelContainer.makePreviewContainer()
        let context = container.mainContext
        let template = WorkoutTemplate(name: "上肢")
        let item = WorkoutSessionItem(
            equipmentKey: "press", equipmentName: "推胸", categoryKey: "cat-chest",
            phaseRaw: "strength", unit: "kg", rows: [WorkoutSessionRow(weight: 20, reps: 10)]
        )
        let session = WorkoutSession(dayKey: "2026-12-29", title: template.name,
                                     templateKey: template.remoteKey, plannedItems: [item])
        context.insert(template)
        context.insert(session)
        try context.save()

        func request(_ kind: String, _ id: UUID) async -> AssistantToolExecutionOutcome {
            await NornirAIToolExecutor.execute(
                toolName: "delete_workout_record", argumentsJSON: #"{"kind":"\#(kind)","id":"\#(id)"}"#,
                in: context, scope: AIAssistantDataScope(allowTrain: true, allowBody: false, allowMeals: false, allowSpend: false),
                selectedDate: Date()
            )
        }
        let wrongItem = await request("item", session.id)
        let wrongSet = await request("set", item.id)
        #expect(!wrongItem.succeeded && wrongItem.pendingDelete == nil)
        #expect(!wrongSet.succeeded && wrongSet.pendingDelete == nil)
        let valid = await request("item", item.id)
        let confirmation = try #require(valid.pendingDelete)
        #expect(confirmation.title.contains(item.equipmentName) && confirmation.detail.contains(session.dayKey))
        #expect(session.plannedItems.count == 1 && session.templateKey == template.remoteKey)
        _ = await NornirAIToolExecutor.executeConfirmedDelete(confirmation, in: context)
        #expect(session.plannedItems.isEmpty && session.templateKey == nil)
        let templates = try context.fetch(FetchDescriptor<WorkoutTemplate>())
        #expect(templates.contains { $0.id == template.id })
    }
}
