import Foundation
import SwiftData
import Testing
@testable import Nornir

struct NornirCoreTests {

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
        let started = NornirWidgetStore.applyStartPlannedWorkout(now: now, in: testDefaults, reloadWidgets: false)
        #expect(started.workoutMode == .inProgress)
        let activeState = NornirWidgetDisplayState.resolve(snapshot: started, at: now, calendar: cal)
        #expect(activeState.kind == .workoutActive)

        // Tap +1 set -> increments sets, computes volume, auto-starts 90s rest
        let afterSet1 = NornirWidgetStore.applyCompleteNextSet(now: now.addingTimeInterval(1), in: testDefaults, reloadWidgets: false)
        #expect(afterSet1.completedPlannedSets == 1)
        #expect(afterSet1.todayTotalVolumeKg == 600)
        #expect(afterSet1.restEndsAt != nil)

        // Rapid double-tap within 200ms is debounced (still 1 set!)
        let debounced = NornirWidgetStore.applyCompleteNextSet(now: now.addingTimeInterval(1.2), in: testDefaults, reloadWidgets: false)
        #expect(debounced.completedPlannedSets == 1)

        // Extend rest +30s
        let extended = NornirWidgetStore.applyExtendRest(addedSeconds: 30, now: now.addingTimeInterval(2), in: testDefaults, reloadWidgets: false)
        #expect(extended.restEndsAt!.timeIntervalSince(afterSet1.restEndsAt!) >= 29)

        // Skip rest
        let skipped = NornirWidgetStore.applySkipRest(now: now.addingTimeInterval(3), in: testDefaults, reloadWidgets: false)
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
}
