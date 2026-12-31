package com.nornir.app

import com.nornir.app.data.backup.LocalBackupManager
import com.nornir.app.data.local.AIConsentPurpose
import com.nornir.app.data.local.AIProviderPreset
import com.nornir.app.data.local.BodyFatEstimationMethod
import com.nornir.app.data.local.BodyMetricDao
import com.nornir.app.data.local.BodyMetricRecordEntity
import com.nornir.app.data.local.BodySex
import com.nornir.app.data.local.EquipmentCatalogSeeder
import com.nornir.app.data.local.EquipmentCategoryEntity
import com.nornir.app.data.local.ExpenseCategory
import com.nornir.app.data.local.ExpenseDao
import com.nornir.app.data.local.ExpenseRecordEntity
import com.nornir.app.data.local.GymEquipmentEntity
import com.nornir.app.data.local.MealFoodItem
import com.nornir.app.data.local.MealRecordEntity
import com.nornir.app.data.local.MerchantCategoryRuleEntity
import com.nornir.app.data.local.PaymentSource
import com.nornir.app.data.local.WeeklyPlanEntryEntity
import com.nornir.app.data.local.WorkoutPhase
import com.nornir.app.data.local.WorkoutSessionEntity
import com.nornir.app.data.local.WorkoutSessionItem
import com.nornir.app.data.local.WorkoutSessionRow
import com.nornir.app.data.local.WorkoutSessionStatus
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.data.prefs.AIConfigurationSnapshot
import com.nornir.app.data.prefs.AIAssistantDataScope
import com.nornir.app.data.prefs.ConfigStore
import com.nornir.app.data.prefs.LaunchTabPreference
import com.nornir.app.data.prefs.NornirConfig
import com.nornir.app.domain.AIVisionClient
import com.nornir.app.domain.AppCurrency
import com.nornir.app.domain.AppLanguage
import com.nornir.app.domain.AssistantConversationStore
import com.nornir.app.domain.BodyCompositionAdvisor
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.domain.EquipmentMatchOutcome
import com.nornir.app.domain.ExpenseParser
import com.nornir.app.domain.L10n
import com.nornir.app.domain.NornirAIToolDefinitions
import com.nornir.app.domain.NornirAIToolExecutor
import com.nornir.app.domain.NornirEquipmentMatcher
import com.nornir.app.domain.NornirWidgetSnapshotBuilder
import com.nornir.app.domain.ParsedExpense
import com.nornir.app.domain.WorkoutAnalytics
import com.nornir.app.domain.CardioEquipmentSpec
import com.nornir.app.domain.CardioMetricKind
import com.nornir.app.domain.WorkoutCalorieEstimator
import com.nornir.app.domain.WorkoutFlowAdvisor
import com.nornir.app.domain.WorkoutPlanResolver
import com.nornir.app.domain.WorkoutTemplateSeeder
import com.nornir.app.system.CalendarSyncManager
import com.nornir.app.system.NornirLogCategory
import com.nornir.app.system.NornirLogStore
import com.nornir.app.ui.train.parseWeightKg
import com.nornir.app.ui.train.DayPlanDraft
import com.nornir.app.ui.train.sessionsToConfirm
import com.nornir.app.ui.train.weeklyDayLocked
import com.nornir.app.ui.train.workoutSessionProgress
import com.nornir.app.ui.train.workoutTaskSummary
import com.nornir.app.ui.train.updatedWeight
import com.nornir.app.ui.train.weightEntryText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.Charset

/**
 * 1:1 port of iOS NornirCoreTests.swift plus Android notification, GB18030 CSV,
 * 4-phase workout lifecycle, calendar summary formatting, and v1 backup compatibility tests.
 */
class NornirCoreTests {

    @Test
    fun weeklyPreviewIsSavedOnceOnlyWhenConfirmingTheDay() {
        val preview = WorkoutSessionEntity(dayKey = "2026-12-31", title = "胸 + 三头")
        val adjusted = preview.copy(title = "调整后的胸部训练")
        val extra = WorkoutSessionEntity(dayKey = preview.dayKey, title = "背 + 二头")
        assertEquals(listOf(adjusted), sessionsToConfirm(preview, adjusted))
        assertEquals(listOf(preview, extra), sessionsToConfirm(preview, extra))
        assertEquals(listOf(extra), sessionsToConfirm(null, extra))
    }

    @Test
    fun widgetDoesNotAutostartOneOfSeveralPlansOrWriteToAnotherSession() {
        val date = java.time.LocalDate.of(2026, 12, 31)
        val a = WorkoutSessionEntity(dayKey = date.toString(), title = "甲")
        val b = WorkoutSessionEntity(dayKey = a.dayKey, title = "乙")
        val builder = NornirWidgetSnapshotBuilder
        val snapshot = builder.build(
            allMeals = emptyList(), allLogs = emptyList(), allSessions = listOf(a, b),
            allTemplates = emptyList(), allEquipments = emptyList(), allWeeklyEntries = emptyList(),
            today = date, dailyCalorieGoal = 2100, defaultRestSeconds = 90
        )
        assertTrue(snapshot.needsSessionPicker)
        assertNull(snapshot.sessionId)
        assertNull(builder.actionSession(listOf(a, b), a.id, a.dayKey))
        assertNull(builder.actionSession(listOf(b), a.id, a.dayKey))
        assertEquals(a, builder.actionSession(listOf(a), a.id, a.dayKey))
        val live = b.copy(statusRaw = WorkoutSessionStatus.IN_PROGRESS.rawValue)
        assertNull(builder.actionSession(listOf(a, live), a.id, a.dayKey))
        assertNull(builder.actionSession(listOf(a, live), a.id))
        assertEquals(live, builder.actionSession(listOf(a, live), b.id))
    }

    @Test
    fun widgetUsesActualMissingSetAndIgnoresLogsFromOtherSessionsToday() {
        val date = java.time.LocalDate.of(2026, 12, 31)
        val exercise = WorkoutSessionItem(
            equipmentKey = "press", equipmentName = "卧推", categoryKey = "cat-chest",
            rows = listOf(WorkoutSessionRow(20.0, 12), WorkoutSessionRow(25.0, 10), WorkoutSessionRow(30.0, 8))
        )
        val session = WorkoutSessionEntity(
            dayKey = date.toString(), statusRaw = WorkoutSessionStatus.IN_PROGRESS.rawValue,
            plannedItemsJson = WorkoutSessionEntity.encodeItems(listOf(exercise))
        )
        val log = WorkoutSetLogEntity(
            dayKey = session.dayKey, equipmentKey = exercise.equipmentKey, equipmentNameSnapshot = exercise.equipmentName,
            categoryKeySnapshot = exercise.categoryKey, sessionId = session.id, sessionItemId = exercise.id, setIndex = 3
        )
        val snapshot = NornirWidgetSnapshotBuilder.build(
            allMeals = emptyList(), allSessions = listOf(session), allTemplates = emptyList(),
            allEquipments = emptyList(), allWeeklyEntries = emptyList(), today = date,
            allLogs = listOf(log, log.copy(id = "duplicate"), log.copy(sessionId = "other", setIndex = 1)),
            dailyCalorieGoal = 2100, defaultRestSeconds = 90
        )
        assertEquals(1, snapshot.completedPlannedSets)
        assertEquals(3, snapshot.totalPlannedSets)
        val target = snapshot.currentExercise!!
        assertEquals(1, target.nextSetIndex)
        assertEquals(20.0, target.targetWeight, 0.0)
        assertEquals(12, target.targetReps)
    }

    @Test
    fun weeklyPlanningLocksIndependentSessionsWithoutReplacingRepeatingPlans() {
        val date = java.time.LocalDate.of(2026, 12, 31)
        val first = WorkoutSessionEntity(dayKey = date.toString(), title = "胸")
        val second = WorkoutSessionEntity(dayKey = date.toString(), title = "背")
        assertTrue(weeklyDayLocked(listOf(first, second), hasLogs = false, repeating = false))
        assertFalse(weeklyDayLocked(listOf(first, second), hasLogs = false, repeating = true))
        assertFalse(weeklyDayLocked(listOf(first), hasLogs = false, repeating = false))
        assertTrue(weeklyDayLocked(listOf(first.copy(statusRaw = WorkoutSessionStatus.IN_PROGRESS.rawValue)), false, false))
        val weekly = DayPlanDraft("腿", "legs").entry(date, true, emptyList())
        val single = DayPlanDraft("推胸", "push").entry(date, false, listOf(weekly))
        val clear = DayPlanDraft().entry(date, false, listOf(weekly, single))
        assertEquals(single.id, clear.id)
        assertFalse(weekly.id == clear.id)
        assertNull(WorkoutPlanResolver.resolveWeeklyEntry(date, listOf(weekly, clear)))
        assertEquals(weekly, WorkoutPlanResolver.resolveWeeklyEntry(date.plusWeeks(1), listOf(weekly, clear)))
    }

    @Test
    fun sessionProgressCountsOnlyDistinctSetsFromTheMatchingSessionAndExercise() {
        val day = "2026-12-31"
        val first = WorkoutSessionItem(
            equipmentKey = "bench", equipmentName = "卧推", categoryKey = "chest",
            rows = List(3) { WorkoutSessionRow(22.25, 8) }
        )
        val second = first.copy(id = "another-exercise")
        val session = WorkoutSessionEntity(dayKey = day, statusRaw = WorkoutSessionStatus.IN_PROGRESS.rawValue)
        val log = WorkoutSetLogEntity(
            dayKey = day, equipmentKey = first.equipmentKey, equipmentNameSnapshot = first.equipmentName,
            categoryKeySnapshot = first.categoryKey, sessionId = session.id, sessionItemId = first.id, setIndex = 3
        )
        val progress = workoutSessionProgress(session, listOf(first, second), listOf(
            log, log.copy(id = "duplicate"), log.copy(sessionId = "other", setIndex = 1), log.copy(setIndex = 4)
        ))
        assertEquals(mapOf(first.id to 1, second.id to 0), progress)
    }

    @Test
    fun taskPrescriptionsOnlySummarizeEqualLoadsAndRepsAsOneTarget() {
        val row = WorkoutSessionRow(22.25, 8)
        val item = WorkoutSessionItem(
            equipmentKey = "bench", equipmentName = "卧推", categoryKey = "chest",
            rows = listOf(row, row, row)
        )
        assertTrue(item.compactTargetLabel.contains("22.25 kg"))
        assertTrue(item.compactTargetLabel.contains("× 8"))
        for (last in listOf(row.copy(weight = 25.0), row.copy(reps = 6))) {
            val mixed = item.copy(rows = listOf(row, row, last))
            assertTrue(mixed.compactTargetLabel.startsWith("3 "))
            assertFalse(mixed.compactTargetLabel.contains("×"))
        }
        val timed = item.copy(unit = "min", rows = listOf(WorkoutSessionRow(15.0, 1)))
        assertEquals(listOf("2", "3", "15"), workoutTaskSummary(listOf(item, timed)).split(" · ").map { it.substringBefore(' ') })
    }

    @Test
    fun latestSetsAreScopedToOneSession() {
        val first = WorkoutSetLogEntity(
            dayKey = "2026-12-31", performedAt = 100L, equipmentKey = "eq-leg-press",
            equipmentNameSnapshot = "倒蹬机", categoryKeySnapshot = "cat-legs",
            phaseRaw = WorkoutPhase.STRENGTH.rawValue, sessionId = "morning"
        )
        val second = first.copy(id = "2", performedAt = 200L, sessionId = "evening", setIndex = 2)
        val third = second.copy(id = "3", performedAt = 300L, setIndex = 1)
        val tomorrow = first.copy(id = "6", dayKey = "2027-01-01", performedAt = 100000L)
        val free = first.copy(id = "4", performedAt = 400L, sessionId = null)
        val last = free.copy(id = "5", performedAt = 500L)
        fun latest(logs: List<WorkoutSetLogEntity>, excluding: String? = null) =
            WorkoutPlanResolver.latestSessionLogs("eq-leg-press", WorkoutPhase.STRENGTH, logs, excluding, first.dayKey)
        assertEquals(listOf(third, second), latest(listOf(third, tomorrow, first, second)))
        assertEquals(listOf(first), latest(listOf(first, third, second), "evening"))
        assertEquals(listOf(free, last), latest(listOf(first, last, third, free)))
    }

    @Test
    fun testWeChatPayParsing() {
        val ocr = """
            12:34
            支付成功
            瑞幸咖啡
            -¥19.90
            付款方式 微信支付 零钱
            完成
        """.trimIndent()
        val parsed = ExpenseParser.parsePaymentText(ocr)
        assertNotNull(parsed)
        assertEquals(19.90, parsed!!.amount, 0.001)
        assertEquals("瑞幸咖啡", parsed.merchant)
        assertEquals(PaymentSource.WECHAT_PAY, parsed.source)
        assertEquals(ExpenseCategory.DINING, parsed.category)
        assertFalse(parsed.isIncome)
    }

    @Test
    fun testAlipayParsing() {
        val ocr = """
            付款成功
            ¥38.50
            收款方：滴滴出行
            支付宝 · 花呗
        """.trimIndent()
        val parsed = ExpenseParser.parsePaymentText(ocr)
        assertNotNull(parsed)
        assertEquals(38.50, parsed!!.amount, 0.001)
        assertEquals("滴滴出行", parsed.merchant)
        assertEquals(PaymentSource.ALIPAY, parsed.source)
        assertEquals(ExpenseCategory.TRANSPORT, parsed.category)
    }

    @Test
    fun testBankSMSParsingExtractsDeductionAndIgnoresBalance() = runTest {
        val sms = "【招商银行】您尾号8821的信用卡在乐刻健身消费人民币199.00元，当前余额12500.00元。"
        val parsed = ExpenseParser.parseBankDebitSMS(sms, allowRemoteAIFallback = false)
        assertNotNull(parsed)
        assertEquals(199.0, parsed!!.amount, 0.001)
        assertFalse(parsed.isIncome)
        assertEquals(ExpenseCategory.FITNESS, parsed.category)
        assertEquals(PaymentSource.BANK_SMS, parsed.source)
    }

    @Test
    fun testBankDebitSMSIgnoresIncreasesRefundsAndOTPs() = runTest {
        val ignoredMessages = listOf(
            "【招商银行】您尾号8821账户收入人民币5000.00元，当前余额18200.00元。",
            "【工商银行】您尾号1234卡转入2000.00元，余额增加至9800.00元。",
            "【建设银行】您尾号5566信用卡消费退款人民币38.50元，已退回账户。",
            "【中信银行】您尾号3312信用卡消费返现10.00元已到账。",
            "【招商银行】您尾号8821信用卡还款人民币3200.00元已入账。",
            "【交通银行】验证码 684920，您正在登录手机银行。"
        )
        for (msg in ignoredMessages) {
            val parsed = ExpenseParser.parseBankDebitSMS(msg, allowRemoteAIFallback = false)
            assertNull("Expected non-debit SMS to be ignored: $msg", parsed)
        }
    }

    @Test
    fun testPaymentNotificationParsingAndFiltering() {
        // 1. WeChat notifications (including chat messages mentioning "80" + 支付/消费/购买) MUST ALWAYS BE BLOCKED!
        assertNull(
            ExpenseParser.parsePaymentNotification(
                packageName = "com.tencent.mm",
                title = "张三",
                body = "昨天买蛋白粉消费80"
            )
        )
        assertNull(
            ExpenseParser.parsePaymentNotification(
                packageName = "com.tencent.mm",
                title = "健身群",
                body = "张三: 帮我支付80元吧"
            )
        )
        assertNull(
            ExpenseParser.parsePaymentNotification(
                packageName = "com.tencent.mm",
                title = "微信支付",
                body = "向星巴克付款¥32.00"
            )
        )
        assertFalse("com.tencent.mm" in ConfigStore.DEFAULT_MONITORED_PACKAGES)
        assertTrue("com.android.mms" in ConfigStore.DEFAULT_MONITORED_PACKAGES)

        // 2. Bank SMS deductions (扣款 -) via Android SMS app parse accurately
        val bankDebit = ExpenseParser.parsePaymentNotification(
            packageName = "com.android.mms",
            title = "95555",
            body = "【招商银行】您账户8821于12月30日18:20在瑞幸咖啡消费人民币27.50元，当前余额12500.00元。"
        )
        assertNotNull(bankDebit)
        assertEquals(27.50, bankDebit!!.amount, 0.001)
        assertFalse(bankDebit.isIncome)
        assertEquals("瑞幸咖啡", bankDebit.merchant)
        assertEquals(PaymentSource.BANK_SMS, bankDebit.source)
        assertEquals(ExpenseCategory.DINING, bankDebit.category)

        val timestampOnlyDebit = ExpenseParser.parsePaymentNotification(
            packageName = "com.android.mms",
            title = "95555",
            body = "【招商银行】您账户8821于12月30日18:20消费人民币27.50元，当前余额12500.00元。"
        )
        assertNotNull(timestampOnlyDebit)
        assertEquals(27.50, timestampOnlyDebit!!.amount, 0.001)
        assertFalse(timestampOnlyDebit.isIncome)
        assertEquals("招商银行扣款", timestampOnlyDebit.merchant)

        val abcNegDebit = ExpenseParser.parsePaymentNotification(
            packageName = "com.meizu.mms",
            title = "95599",
            body = "【农业银行】您尾号4321账户12月30日14:30完成微信支付交易人民币-80.00，余额1234.56。"
        )
        assertNotNull(abcNegDebit)
        assertEquals(80.0, abcNegDebit!!.amount, 0.001)
        assertFalse(abcNegDebit.isIncome)

        // 3. Bank SMS credits / salary / transfer-in / refund (加款 +) parse accurately as income (+)
        val salaryCredit = ExpenseParser.parsePaymentNotification(
            packageName = "com.android.mms",
            title = "95555",
            body = "【招商银行】您账户8821于12月30日10:00工资入账人民币15000.00元，当前余额27500.00元。"
        )
        assertNotNull(salaryCredit)
        assertEquals(15000.0, salaryCredit!!.amount, 0.001)
        assertTrue(salaryCredit.isIncome)
        assertEquals(ExpenseCategory.INCOME, salaryCredit.category)

        val transferIn = ExpenseParser.parsePaymentNotification(
            packageName = "com.android.mms",
            title = "95588",
            body = "【工商银行】您尾号1234卡12月30日15:20转入(支付宝提现)2000.00元，余额11800.00元。"
        )
        assertNotNull(transferIn)
        assertEquals(2000.0, transferIn!!.amount, 0.001)
        assertTrue(transferIn.isIncome)
        assertEquals("支付宝提现", transferIn.merchant)

        val refundCredit = ExpenseParser.parsePaymentNotification(
            packageName = "com.android.mms",
            title = "95533",
            body = "【建设银行】您尾号5566信用卡消费退款人民币38.50元，已退回账户。"
        )
        assertNotNull(refundCredit)
        assertEquals(38.50, refundCredit!!.amount, 0.001)
        assertTrue(refundCredit.isIncome)

        // 4. Personal SMS, OTPs with amounts, credit-card repayments, bill reminders, limit increases, ads, telecom MUST BE REJECTED
        val noisySmsCases = listOf(
            "13800138000" to "昨晚吃饭消费80元，转我一下",
            "95555" to "【招商银行】动态码 123456，您正在进行消费人民币100.00元支付验证，请勿告知他人。",
            "95555" to "【招商银行】您尾号8821信用卡还款人民币3200.00元已入账。",
            "95555" to "【招商银行】您12月账单已出，本期应还款人民币3200.00元。",
            "95588" to "【工商银行】您尾号1234卡余额不足，扣款80.00元失败。",
            "95555" to "【招商银行】消费满100元最高返现80元，退订回TD。",
            "10086" to "【中国移动】您本月已消费流量80MB，剩余20GB。",
            "95555" to "【招商银行】您已成功提额，当前可用额度增加至50000元。",
            "95555" to "【招商银行】您尾号8821信用卡积分增加80分，当前积分2800。"
        )
        for ((sender, body) in noisySmsCases) {
            assertNull(
                "Expected non-transaction SMS to be ignored: $sender -> $body",
                ExpenseParser.parsePaymentNotification("com.android.mms", sender, body)
            )
        }
    }

    @Test
    fun testVoiceExpenseParsing() {
        val phrase = "刚吃午饭花了 35.5 元"
        val parsed = ExpenseParser.parsePaymentText(phrase, hintSource = PaymentSource.VOICE)
        assertNotNull(parsed)
        assertEquals(35.5, parsed!!.amount, 0.001)
        assertEquals(ExpenseCategory.DINING, parsed.category)
    }

    @Test
    fun testCSVImportParsingAndGB18030Decoding() {
        val csv = """
            交易时间,交易类型,交易对方,商品,收/支,金额(元)
            2026-12-28 08:40:12,商户消费,星巴克咖啡,拿铁,支出,¥32.00
            2026-12-28 18:10:00,转账,公司财务,报销,收入,¥500.00
        """.trimIndent()

        val gbBytes = csv.toByteArray(Charset.forName("GB18030"))
        val decoded = ExpenseParser.decodeCsvBytes(gbBytes)
        val items = ExpenseParser.parseBillCSV(decoded)
        assertEquals(2, items.size)
        assertEquals(32.0, items[0].amount, 0.001)
        assertFalse(items[0].isIncome)
        assertEquals(ExpenseCategory.DINING, items[0].category)
        assertEquals(500.0, items[1].amount, 0.001)
        assertTrue(items[1].isIncome)
        assertEquals(ExpenseCategory.INCOME, items[1].category)
    }

    @Test
    fun testMerchantRuleAndFiveMinuteDeduplication() = runTest {
        val fakeDao = InMemoryExpenseDao()
        ExpenseParser.rememberMerchantCategory("山姆会员店", ExpenseCategory.GROCERIES, fakeDao)

        val now = System.currentTimeMillis()
        val parsed = ParsedExpense(
            amount = 268.0,
            isIncome = false,
            merchant = "山姆会员店",
            category = ExpenseCategory.OTHER,
            source = PaymentSource.GOOGLE_WALLET,
            occurredAt = now
        )

        val first = ExpenseParser.saveParsedExpense(parsed, fakeDao)
        assertFalse(first.isDuplicate)
        assertEquals(ExpenseCategory.GROCERIES, first.record.category)

        val second = ExpenseParser.saveParsedExpense(parsed, fakeDao)
        assertTrue(second.isDuplicate)
    }

    @Test
    fun testMealPortionScaling() {
        val items = listOf(
            MealFoodItem(name = "米饭", estimatedGrams = 200, calories = 230.0, proteinGrams = 5.0, carbsGrams = 50.0, fatGrams = 0.5),
            MealFoodItem(name = "鸡胸肉", estimatedGrams = 150, calories = 210.0, proteinGrams = 42.0, carbsGrams = 0.0, fatGrams = 4.5)
        )
        val meal = MealRecordEntity(
            title = "减脂套餐",
            baseCalories = 440.0,
            baseProtein = 47.0,
            baseCarbs = 50.0,
            baseFat = 5.0,
            portionMultiplier = 0.5,
            itemsJson = MealRecordEntity.encodeItems(items)
        )
        assertEquals(220.0, meal.effectiveCalories, 0.001)
        assertEquals(23.5, meal.effectiveProtein, 0.001)
    }

    @Test
    fun testJSONFenceExtraction() {
        val wrapped = """
            这是识别结果：
            ```json
            {"title": "牛肉面", "items": []}
            ```
        """.trimIndent()
        val clean = AIVisionClient.extractJsonObject(wrapped)
        assertEquals("""{"title": "牛肉面", "items": []}""", clean)
    }

    @Test
    fun testSharedGymEquipmentSeedJsonParsesCleanly() {
        val seedFile = File("../Nornir/Resources/GymEquipmentSeed.json")
            .takeIf { it.exists() }
            ?: File("../../Nornir/Resources/GymEquipmentSeed.json")
        assertTrue("Shared GymEquipmentSeed.json should exist", seedFile.exists())
        val parsed = EquipmentCatalogSeeder.parseSeedJson(seedFile.readText())
        assertTrue(parsed.version >= 2)
        assertEquals(9, parsed.categories.size)
        assertTrue(parsed.equipments.size >= 45)
        val catIds = parsed.categories.map { it.id }.toSet()
        assertTrue("cat-warmup" in catIds)
        assertTrue("cat-stretch" in catIds)
        assertTrue(parsed.equipments.all { it.categoryId in catIds })

        // Verify strength category helper excludes warmup/cardio/stretch
        assertFalse(EquipmentCategoryEntity(remoteKey = "cat-warmup", name = "热身").isStrengthCategory)
        assertFalse(EquipmentCategoryEntity(remoteKey = "cat-cardio", name = "有氧").isStrengthCategory)
        assertFalse(EquipmentCategoryEntity(remoteKey = "cat-stretch", name = "拉伸").isStrengthCategory)
        assertTrue(EquipmentCategoryEntity(remoteKey = "cat-chest", name = "胸部").isStrengthCategory)
    }

    @Test
    fun testWorkoutPhasesLegacyInferenceAndCardioFormatting() {
        // Legacy strength record with empty phaseRaw
        val legacyStrength = WorkoutSetLogEntity(
            dayKey = "2026-12-29",
            equipmentKey = "eq-chest-press-machine",
            equipmentNameSnapshot = "坐姿推胸机",
            categoryKeySnapshot = "cat-chest",
            phaseRaw = "",
            weight = 50.0,
            unit = "kg",
            reps = 12
        )
        assertEquals(WorkoutPhase.STRENGTH, legacyStrength.phase)

        // Legacy cardio record with empty phaseRaw
        val legacyCardio = WorkoutSetLogEntity(
            dayKey = "2026-12-29",
            equipmentKey = "eq-treadmill",
            equipmentNameSnapshot = "跑步机",
            categoryKeySnapshot = "cat-cardio",
            phaseRaw = "",
            weight = 30.0,
            unit = "min",
            reps = 1
        )
        assertEquals(WorkoutPhase.CARDIO, legacyCardio.phase)

        // Treadmill explicitly logged under warmup stays warmup and never bleeds into cardio
        val warmupTreadmill = WorkoutSetLogEntity(
            dayKey = "2026-12-29",
            equipmentKey = "eq-treadmill",
            equipmentNameSnapshot = "跑步机",
            categoryKeySnapshot = "cat-warmup",
            phaseRaw = WorkoutPhase.WARMUP.rawValue,
            weight = 8.0,
            unit = "min",
            reps = 1
        )
        assertEquals(WorkoutPhase.WARMUP, warmupTreadmill.phase)
        assertEquals("8 分钟", warmupTreadmill.formattedSummary)

        // Check-in only stretch (0 minutes) displays cleanly as 已打卡
        val checkInStretch = WorkoutSetLogEntity(
            dayKey = "2026-12-29",
            equipmentKey = "eq-stretch-general",
            equipmentNameSnapshot = "全身拉伸打卡",
            categoryKeySnapshot = "cat-stretch",
            phaseRaw = WorkoutPhase.STRETCH.rawValue,
            weight = 0.0,
            unit = "min",
            reps = 1
        )
        assertEquals("已打卡", checkInStretch.formattedWeight)
        assertEquals("已打卡", checkInStretch.formattedSummary)

        // Cardio with optional incline, speed, distance, resistance, and calories
        val inclineWalk = WorkoutSetLogEntity(
            dayKey = "2026-12-29",
            equipmentKey = "eq-treadmill",
            equipmentNameSnapshot = "跑步机",
            categoryKeySnapshot = "cat-cardio",
            phaseRaw = WorkoutPhase.CARDIO.rawValue,
            weight = 30.0,
            unit = "min",
            reps = 1,
            inclinePercent = 12.0,
            speedKmh = 4.5,
            caloriesBurned = 260.0
        )
        assertEquals("30 分钟 · 坡度 12% · 速度 4.5 · 260 kcal", inclineWalk.formattedSummary)
    }

    @Test
    fun testWorkoutFlowAdvisorAndCalendarFourPhaseSummary() {
        val baseTime = 1_766_976_000_000L
        assertEquals(WorkoutPhase.WARMUP, WorkoutFlowAdvisor.suggestedNextPhase(emptyList()))

        val warmup = WorkoutSetLogEntity(
            dayKey = "2026-12-29",
            performedAt = baseTime,
            equipmentKey = "eq-warmup-dynamic",
            equipmentNameSnapshot = "全身动态热身",
            categoryKeySnapshot = "cat-warmup",
            phaseRaw = WorkoutPhase.WARMUP.rawValue,
            weight = 6.0,
            unit = "min",
            reps = 1,
            note = "肩袖激活"
        )
        assertEquals(WorkoutPhase.STRENGTH, WorkoutFlowAdvisor.suggestedNextPhase(listOf(warmup)))

        val bench = WorkoutSetLogEntity(
            dayKey = "2026-12-29",
            performedAt = baseTime + 600_000L,
            equipmentKey = "eq-chest-press-machine",
            equipmentNameSnapshot = "坐姿推胸机",
            categoryKeySnapshot = "cat-chest",
            phaseRaw = WorkoutPhase.STRENGTH.rawValue,
            weight = 50.0,
            unit = "kg",
            reps = 12
        )
        assertEquals(WorkoutPhase.STRENGTH, WorkoutFlowAdvisor.suggestedNextPhase(listOf(warmup, bench)))

        val cardio = WorkoutSetLogEntity(
            dayKey = "2026-12-29",
            performedAt = baseTime + 3_600_000L,
            equipmentKey = "eq-stairmaster",
            equipmentNameSnapshot = "爬楼机",
            categoryKeySnapshot = "cat-cardio",
            phaseRaw = WorkoutPhase.CARDIO.rawValue,
            weight = 25.0,
            unit = "min",
            reps = 1,
            resistanceLevel = 8
        )
        assertEquals(WorkoutPhase.STRETCH, WorkoutFlowAdvisor.suggestedNextPhase(listOf(warmup, bench, cardio)))

        val stretch = WorkoutSetLogEntity(
            dayKey = "2026-12-29",
            performedAt = baseTime + 5_200_000L,
            equipmentKey = "eq-stretch-chest",
            equipmentNameSnapshot = "胸部拉伸",
            categoryKeySnapshot = "cat-stretch",
            phaseRaw = WorkoutPhase.STRETCH.rawValue,
            weight = 10.0,
            unit = "min",
            reps = 1
        )
        assertEquals(WorkoutPhase.STRETCH, WorkoutFlowAdvisor.suggestedNextPhase(listOf(warmup, bench, cardio, stretch)))

        val recommended = WorkoutFlowAdvisor.recommendedStretchKeys(listOf(warmup, bench, cardio))
        assertTrue("eq-stretch-chest" in recommended)
        assertTrue("eq-stretch-shoulder" in recommended)
        assertTrue("eq-stretch-legs" in recommended)
        assertTrue("eq-stretch-calves" in recommended)

        // Calendar four-phase summary formatting
        assertNull(CalendarSyncManager.formatWorkoutSummary(emptyList()))
        val summary = CalendarSyncManager.formatWorkoutSummary(listOf(warmup, bench, cardio))
        assertNotNull(summary)
        assertEquals("🏋️ 训练 · 1组 · 600kg", summary!!.title)
        assertTrue(summary.notes.contains("总览：3 个动作 · 1 组力量 · 容量 600 kg"))
        assertTrue(summary.notes.contains("【热身】"))
        assertTrue(summary.notes.contains("（肩袖激活）"))
        assertTrue(summary.notes.contains("【力量】"))
        assertTrue(summary.notes.contains("坐姿推胸机：50kg × 12"))
        assertTrue(summary.notes.contains("【有氧】"))
        assertTrue(summary.notes.contains("8 档"))
        assertFalse(summary.notes.contains("【拉伸】"))

        val titledSummary = CalendarSyncManager.formatWorkoutSummary(
            listOf(warmup, bench, cardio),
            sessionTitle = "胸背训练",
            durationSeconds = 2700
        )
        assertEquals("🏋️ 胸背训练 · 1组 · 600kg", titledSummary?.title)
        assertTrue(titledSummary?.notes?.contains("时长 45 分钟") == true)
    }

    @Test
    fun testLegacyV1JsonBackupDeserializesCleanly() {
        val legacyBackupJson = """
            {
              "schemaVersion": 1,
              "exportedAt": 1766900000000,
              "workouts": [
                {
                  "id": "legacy-1",
                  "dayKey": "2026-12-28",
                  "performedAt": 1766900000000,
                  "equipmentKey": "eq-chest-press-machine",
                  "equipmentNameSnapshot": "坐姿推胸机",
                  "categoryKeySnapshot": "cat-chest",
                  "setIndex": 1,
                  "weight": 60.0,
                  "unit": "kg",
                  "reps": 10,
                  "note": "",
                  "isPR": false,
                  "calendarEventId": ""
                },
                {
                  "id": "legacy-2",
                  "dayKey": "2026-12-28",
                  "performedAt": 1766903600000,
                  "equipmentKey": "eq-treadmill",
                  "equipmentNameSnapshot": "跑步机",
                  "categoryKeySnapshot": "cat-cardio",
                  "setIndex": 1,
                  "weight": 20.0,
                  "unit": "min",
                  "reps": 1,
                  "note": "",
                  "isPR": false,
                  "calendarEventId": ""
                }
              ]
            }
        """.trimIndent()

        val payload = LocalBackupManager.decodePayload(legacyBackupJson)
        assertEquals(2, payload.workouts.size)

        val w1 = payload.workouts[0]
        assertEquals("", w1.phaseRaw)
        assertEquals(WorkoutPhase.STRENGTH, w1.phase)
        assertEquals(0.0, w1.inclinePercent, 0.001)
        assertEquals(0, w1.resistanceLevel)

        val w2 = payload.workouts[1]
        assertEquals("", w2.phaseRaw)
        assertEquals(WorkoutPhase.CARDIO, w2.phase)
        assertEquals(20.0, w2.durationMinutes, 0.001)
        assertTrue(payload.bodyMetrics.isEmpty())
        assertTrue(payload.workoutTemplates.isEmpty())
    }

    @Test
    fun editWeightPreservesOriginalMeasurement() {
        val original = BodyMetricRecordEntity(
            recordedAt = 1797984000000L, dayKey = "2026-12-23", weightKg = 73.0,
            estimationMethodRaw = BodyFatEstimationMethod.AI_PHOTO.rawValue,
            bodyFatRangeLabel = "16%~18%", bodyFatTierTitle = "健康理想状态",
            bodyFatPercent = 17.8, waistCm = 86.0, note = "晨起", photoPath = "body.jpg"
        )
        val kg = parseWeightKg("144,7", isJin = true)!!
        val edited = original.updatedWeight(kg, original.recordedAt, original.note, original.bodyFatPercent, BodySex.MALE)
        assertEquals(original.copy(weightKg = 72.35), edited)
        assertEquals("72.35 kg", edited.formattedWeight("kg"))
        assertEquals("144.7 斤", edited.formattedWeight("jin"))
        assertEquals(73.0, original.weightKg, 0.0)
    }

    @Test
    fun correctOneOfTwoSameDayMeasurements() {
        val day = DayKeyFormatter.startOfDayMillis(DayKeyFormatter.dateFromDayKey("2026-12-21")!!)
        val first = BodyMetricRecordEntity(recordedAt = day + 3600000L, weightKg = 72.5)
        val second = BodyMetricRecordEntity(recordedAt = day + 7200000L, weightKg = 73.2)
        val corrected = first.updatedWeight(71.5, day - 3600000L, " 空腹 ", 17.5, BodySex.MALE)
        assertEquals(first.id, corrected.id)
        assertFalse(second.id == corrected.id)
        assertEquals("2026-12-20", corrected.dayKey)
        assertEquals("空腹", corrected.note)
        assertEquals("16%~18%", corrected.bodyFatRangeLabel)
        val points = BodyCompositionAdvisor.buildTrendPoints(listOf(corrected, second), { it.weightKg })
        assertEquals(listOf(71.5, 73.2), points.map { it.value })
    }

    @Test
    fun weightInputUsesCurrentTextAndUnit() {
        assertEquals("360.2", weightEntryText(180.0, isJin = true, delta = 0.2))
        assertEquals("700.0", weightEntryText(350.0, isJin = true, delta = 0.2))
        assertEquals("40.0", weightEntryText(20.0, isJin = true, delta = -0.2))
        assertEquals(72.35, parseWeightKg("72.35", isJin = false)!!, 0.0)
        for (text in listOf("", " ", "0", "0.001", "-2", ".", "70.2.7", "NaN", "Infinity", "75kg")) {
            assertNull(text, parseWeightKg(text, isJin = false))
        }
    }

    @Test
    fun testBodyCompositionAdvisor() {
        assertEquals(9, BodyCompositionAdvisor.tiers(BodySex.MALE).size)
        assertEquals(9, BodyCompositionAdvisor.tiers(BodySex.FEMALE).size)

        val maleTier = BodyCompositionAdvisor.matchedTier(17.2, BodySex.MALE)
        assertEquals("16%~18%", maleTier.rangeLabel)
        assertEquals("健康理想状态", maleTier.title)

        val navyMale = BodyCompositionAdvisor.navyBodyFatPercent(BodySex.MALE, 178.0, 38.0, 84.0)
        assertNotNull(navyMale)
        assertTrue(navyMale!! > 10.0 && navyMale < 25.0)

        val navyFemale = BodyCompositionAdvisor.navyBodyFatPercent(BodySex.FEMALE, 165.0, 32.0, 68.0, 94.0)
        assertNotNull(navyFemale)
        assertTrue(navyFemale!! > 15.0 && navyFemale < 35.0)

        assertEquals(23.5, BodyCompositionAdvisor.bmi(72.0, 175.0)!!, 0.001)
        assertEquals("正常", BodyCompositionAdvisor.bmiStatusText(23.5))

        val day1 = DayKeyFormatter.startOfDayMillis(DayKeyFormatter.dateFromDayKey("2026-12-20")!!)
        val day2 = DayKeyFormatter.startOfDayMillis(DayKeyFormatter.dateFromDayKey("2026-12-21")!!)
        val day3 = DayKeyFormatter.startOfDayMillis(DayKeyFormatter.dateFromDayKey("2026-12-22")!!)
        val records = listOf(
            BodyMetricRecordEntity(recordedAt = day1, dayKey = "2026-12-20", weightKg = 75.0),
            BodyMetricRecordEntity(recordedAt = day2, dayKey = "2026-12-21", weightKg = 74.0),
            BodyMetricRecordEntity(recordedAt = day3, dayKey = "2026-12-22", weightKg = 73.0)
        )
        val pts = BodyCompositionAdvisor.buildTrendPoints(records, { it.weightKg }, windowDays = 7)
        assertEquals(3, pts.size)
        assertEquals(75.0, pts[0].movingAverage, 0.001)
        assertEquals(74.5, pts[1].movingAverage, 0.001)
        assertEquals(74.0, pts[2].movingAverage, 0.001)
    }

    @Test
    fun testWorkoutAnalyticsAndStarterTemplates() {
        assertEquals(100.0, WorkoutAnalytics.estimated1RM(100.0, 1), 0.001)
        assertEquals(80.0, WorkoutAnalytics.estimated1RM(60.0, 10), 0.001)

        val today = java.time.LocalDate.now()
        val earlier = today.minusDays(3)
        val logs = listOf(
            WorkoutSetLogEntity(
                dayKey = DayKeyFormatter.dayKey(earlier),
                performedAt = DayKeyFormatter.startOfDayMillis(earlier) + 36_000_000L,
                equipmentKey = "eq-chest-press-machine",
                equipmentNameSnapshot = "坐姿推胸机",
                categoryKeySnapshot = "cat-chest",
                phaseRaw = WorkoutPhase.STRENGTH.rawValue,
                weight = 50.0,
                unit = "kg",
                reps = 10
            ),
            WorkoutSetLogEntity(
                dayKey = DayKeyFormatter.dayKey(today),
                performedAt = DayKeyFormatter.startOfDayMillis(today) + 36_000_000L,
                equipmentKey = "eq-chest-press-machine",
                equipmentNameSnapshot = "坐姿推胸机",
                categoryKeySnapshot = "cat-chest",
                phaseRaw = WorkoutPhase.STRENGTH.rawValue,
                weight = 60.0,
                unit = "kg",
                reps = 10
            ),
            WorkoutSetLogEntity(
                dayKey = DayKeyFormatter.dayKey(today),
                performedAt = DayKeyFormatter.startOfDayMillis(today) + 39_600_000L,
                equipmentKey = "eq-lat-pulldown",
                equipmentNameSnapshot = "高位下拉机",
                categoryKeySnapshot = "cat-back",
                phaseRaw = WorkoutPhase.STRENGTH.rawValue,
                weight = 45.0,
                unit = "kg",
                reps = 12
            )
        )

        val loads = WorkoutAnalytics.weeklyMuscleLoad(logs, today)
        assertEquals(2, loads.first { it.categoryKey == "cat-chest" }.setsCount)
        assertEquals(0, loads.first { it.categoryKey == "cat-legs" }.setsCount)

        val progression = WorkoutAnalytics.exerciseProgression(logs, "eq-chest-press-machine")
        assertEquals(2, progression.size)
        assertEquals(50.0, progression.first().maxWeight, 0.001)
        assertEquals(60.0, progression.last().maxWeight, 0.001)
        assertEquals(80.0, progression.last().estimated1RM, 0.001)

        val starter = WorkoutTemplateSeeder.starterTemplates()
        assertEquals(6, starter.size)
        assertEquals("tpl-preset-beginner-fullbody", starter.first().remoteKey)
        assertTrue(starter.all { it.decodedItems().isNotEmpty() })
    }

    @Test
    fun testWeeklyPlanResolutionVolumeConversionAndPRRecomputation() {
        val mon = java.time.LocalDate.of(2026, 12, 28)
        val wed = java.time.LocalDate.of(2026, 12, 30)
        val nextWed = java.time.LocalDate.of(2027, 1, 6)

        assertEquals("2026-12-28", DayKeyFormatter.weekStartKey(wed))
        assertEquals("胸臂", WorkoutPlanResolver.shortBadge("胸 + 三头", "tpl-preset-push"))
        assertEquals("休息", WorkoutPlanResolver.shortBadge("", isRestDay = true))

        val repeatWed = WeeklyPlanEntryEntity(
            weekStartKey = "2026-12-28",
            weekday = 3,
            repeatsWeekly = true,
            title = "背 + 二头",
            templateKey = "tpl-preset-pull"
        )
        val clearThisWedOnly = WeeklyPlanEntryEntity(
            weekStartKey = "2026-12-28",
            weekday = 3,
            repeatsWeekly = false,
            title = "",
            templateKey = null,
            isRestDay = false
        )

        assertNull(WorkoutPlanResolver.resolveWeeklyEntry(wed, listOf(repeatWed, clearThisWedOnly)))
        assertEquals("背 + 二头", WorkoutPlanResolver.resolveWeeklyEntry(nextWed, listOf(repeatWed, clearThisWedOnly))?.title)

        val kgLog = WorkoutSetLogEntity(
            dayKey = "2026-12-28",
            performedAt = DayKeyFormatter.startOfDayMillis(mon) + 36_000_000L,
            equipmentKey = "eq-chest-press-machine",
            equipmentNameSnapshot = "坐姿推胸机",
            categoryKeySnapshot = "cat-chest",
            phaseRaw = WorkoutPhase.STRENGTH.rawValue,
            weight = 50.0,
            unit = "kg",
            reps = 10
        )
        val lbLog = WorkoutSetLogEntity(
            dayKey = "2026-12-30",
            performedAt = DayKeyFormatter.startOfDayMillis(wed) + 36_000_000L,
            equipmentKey = "eq-chest-press-machine",
            equipmentNameSnapshot = "坐姿推胸机",
            categoryKeySnapshot = "cat-chest",
            phaseRaw = WorkoutPhase.STRENGTH.rawValue,
            weight = 100.0,
            unit = "lb",
            reps = 10
        )
        assertEquals(500.0, kgLog.volumeInKg, 0.001)
        assertEquals(453.592, lbLog.volumeInKg, 0.01)

        val set1 = WorkoutSetLogEntity(
            dayKey = "2026-12-28",
            performedAt = DayKeyFormatter.startOfDayMillis(mon) + 36_000_000L,
            equipmentKey = "eq-leg-press",
            equipmentNameSnapshot = "倒蹬机",
            categoryKeySnapshot = "cat-legs",
            phaseRaw = WorkoutPhase.STRENGTH.rawValue,
            weight = 80.0,
            unit = "kg",
            reps = 10,
            isPR = true
        )
        val set2 = WorkoutSetLogEntity(
            dayKey = "2026-12-30",
            performedAt = DayKeyFormatter.startOfDayMillis(wed) + 36_000_000L,
            equipmentKey = "eq-leg-press",
            equipmentNameSnapshot = "倒蹬机",
            categoryKeySnapshot = "cat-legs",
            phaseRaw = WorkoutPhase.STRENGTH.rawValue,
            weight = 100.0,
            unit = "kg",
            reps = 10,
            isPR = false
        )
        val prChanges = WorkoutPlanResolver.recomputedPRLogs("eq-leg-press", "kg", listOf(set1, set2))
        assertEquals(2, prChanges.size)
        assertFalse(prChanges.first { it.id == set1.id }.isPR)
        assertTrue(prChanges.first { it.id == set2.id }.isPR)

        val calLoads = WorkoutAnalytics.calendarWeekMuscleLoad(listOf(kgLog), wed)
        assertEquals(1, calLoads.first { it.categoryKey == "cat-chest" }.setsCount)
    }

    @Test
    fun testAssistantSameDaySessions() {
        val tool = NornirAIToolExecutor
        val monday = java.time.LocalDate.of(2026, 12, 28)
        val weekly = WeeklyPlanEntryEntity(weekStartKey = "2026-12-21", weekday = 1, repeatsWeekly = true, title = "晨练")
        val entries = listOf(weekly, tool.clearedWorkoutOccurrence(monday, weekly))
        assertNull(WorkoutPlanResolver.resolveWeeklyEntry(monday, entries))
        assertEquals(weekly, WorkoutPlanResolver.resolveWeeklyEntry(monday.plusWeeks(1), entries))
        val oneOff = weekly.copy(weekStartKey = "2026-12-28", repeatsWeekly = false, templateKey = "tpl-preset-push")
        val clear = tool.clearedWorkoutOccurrence(monday, oneOff)
        assertTrue(clear.id == oneOff.id && clear.isExplicitClear)
        val items = listOf("推胸", "下拉").map { name ->
            WorkoutSessionItem(equipmentKey = name, equipmentName = name, categoryKey = "cat-chest",
                rows = List(3) { WorkoutSessionRow(weight = 20.0, reps = 8) })
        }
        val first = WorkoutSessionEntity(
            dayKey = "2026-12-28", title = "晨练", statusRaw = WorkoutSessionStatus.IN_PROGRESS.rawValue,
            plannedItemsJson = WorkoutSessionEntity.encodeItems(items)
        )
        val second = WorkoutSessionEntity(dayKey = first.dayKey, title = "晚练")
        val sessions = listOf(first, second)
        assertNull(tool.validateWorkoutStart(first.id, sessions))
        assertNotNull(tool.validateWorkoutStart(second.id, sessions))
        assertNull(tool.validateWorkoutStart(second.id, listOf(first.copy(statusRaw = WorkoutSessionStatus.COMPLETED.rawValue), second)))
        val logs = List(51) { index ->
            val item = items[index % 2]
            WorkoutSetLogEntity(dayKey = first.dayKey, equipmentKey = item.equipmentKey, equipmentNameSnapshot = item.equipmentName,
                categoryKeySnapshot = item.categoryKey, setIndex = index / 2 + 1, sessionId = first.id, sessionItemId = item.id)
        }
        val day = tool.execGetWorkouts(buildJsonObject { put("from", first.dayKey); put("to", "2026-12-29") }, sessions, logs)
        val result = Json.parseToJsonElement(day.resultJson).jsonObject
        assertEquals(2, result.getValue("sessions").jsonArray.size)
        assertEquals(51, result.getValue("logs").jsonArray.size)
        val read = tool.execGetWorkouts(buildJsonObject { put("id", first.id) }, sessions, logs)
        assertFalse(read.resultJson.contains(second.id))
        assertTrue(items.all { read.resultJson.contains(it.id) })
        assertTrue(read.resultJson.contains(logs.last().id))
        val request = tool.execRequestDeleteWorkout(buildJsonObject { put("kind", "session"); put("id", second.id) }, sessions, logs)
        val confirmation = requireNotNull(request.pendingDelete)
        assertTrue(confirmation.detail.contains(second.title) && confirmation.detail.contains("删除 0 条"))
    }

    @Test
    fun testAssistantProtectsWorkoutProgressAndUnits() {
        val session = WorkoutSessionEntity(dayKey = "2026-12-29", statusRaw = WorkoutSessionStatus.IN_PROGRESS.rawValue)
        val log = WorkoutSetLogEntity(
            dayKey = session.dayKey, equipmentKey = "eq-chest-press-machine", equipmentNameSnapshot = "坐姿推胸机",
            categoryKeySnapshot = "cat-chest", sessionId = session.id, weight = 20.0, unit = "kg"
        )
        val logs = listOf(log)
        val tool = NornirAIToolExecutor
        assertTrue(tool.workoutProgressLock(session, logs)?.resultJson?.contains("session_has_logs") == true)
        assertNotNull(tool.workoutProgressLock(session, logs, replacingItems = false, dayKey = "2026-12-30"))
        assertNull(tool.workoutProgressLock(session, logs, replacingItems = false))
        assertNull(tool.workoutProgressLock(session, listOf(log.copy(sessionId = "other"))))

        val item = WorkoutSessionItem(
            equipmentKey = log.equipmentKey, equipmentName = log.equipmentNameSnapshot, categoryKey = log.categoryKeySnapshot,
            unit = "lb", rows = listOf(WorkoutSessionRow(weight = 45.0, reps = 8))
        )
        val rejected = tool.validateCompletedWorkoutEdit(listOf(item), logs)
        assertTrue(rejected?.resultJson?.contains("unit_mismatch") == true)
        assertNull(tool.validateCompletedWorkoutEdit(listOf(item.copy(unit = "kg")), logs))
        assertNotNull(tool.validateCompletedWorkoutEdit(listOf(item.copy(unit = "kg", rows = item.rows + item.rows)), logs))
    }

    @Test
    fun testAssistantEditsOriginalBodyRecord() = runTest {
        val original = BodyMetricRecordEntity(
            weightKg = 61.0, recordedAt = 1739952000123L, photoPath = "body.jpg", note = "晚间",
            bodyFatPercent = 16.0, waistCm = 73.0, estimationMethodRaw = BodyFatEstimationMethod.AI_PHOTO.rawValue
        )
        val records = mutableMapOf(original.id to original)
        val dao = object : BodyMetricDao {
            override fun observeAllRecords() = MutableStateFlow(records.values.toList())
            override suspend fun getAllRecords() = records.values.toList()
            override suspend fun upsertRecord(record: BodyMetricRecordEntity) { records[record.id] = record }
            override suspend fun upsertRecords(records: List<BodyMetricRecordEntity>) = records.forEach { upsertRecord(it) }
            override suspend fun deleteRecord(record: BodyMetricRecordEntity) { records.remove(record.id) }
        }
        val date = java.time.LocalDate.of(2026, 12, 31)
        val edited = NornirAIToolExecutor.execLogBodyMetric(buildJsonObject {
            put("id", original.id)
            put("weightKg", 62.35)
        }, dao, NornirConfig(), date)
        assertTrue(edited.succeeded)
        assertNull(edited.actionCard?.undoPayload)
        val locked = NornirAIToolExecutor.execLogBodyMetric(buildJsonObject {
            put("id", original.id)
            put("bodyFatPercent", 25)
        }, dao, NornirConfig(), date)
        assertFalse(locked.succeeded)
        val stale = NornirAIToolExecutor.execLogBodyMetric(buildJsonObject {
            put("id", "absent")
            put("weightKg", 70)
        }, dao, NornirConfig(), date)
        assertFalse(stale.succeeded)
        val invalid = NornirAIToolExecutor.execLogBodyMetric(buildJsonObject {
            put("id", original.id)
            put("recordedAt", "2026-02-31")
            put("weightKg", 75)
        }, dao, NornirConfig(), date)
        assertFalse(invalid.succeeded)
        val dayOnly = NornirAIToolExecutor.execLogBodyMetric(buildJsonObject {
            put("id", original.id)
            put("recordedAt", original.dayKey)
        }, dao, NornirConfig(), date)
        assertTrue(dayOnly.succeeded)
        assertEquals(listOf(original.copy(weightKg = 62.35)), dao.getAllRecords())
    }

    @Test
    fun testAIAssistantToolsProviderIsolationAndEquipmentMatcher() {
        val fullTools = NornirAIToolDefinitions.toolsJson(AIAssistantDataScope())
        assertEquals(22, fullTools.size)
        assertEquals(22, NornirAIToolDefinitions.allToolNames.size)

        val trainOnly = NornirAIToolDefinitions.toolsJson(
            AIAssistantDataScope(allowTrain = true, allowBody = false, allowMeals = false, allowSpend = false)
        )
        assertEquals(13, trainOnly.size)

        assertEquals("https://api.openai.com/v1", AIProviderPreset.OPENAI.defaultBaseUrl)
        assertEquals("gpt-4.1-mini", AIProviderPreset.OPENAI.defaultModelName)

        val openaiAcc = ConfigStore.keychainAccount(AIProviderPreset.OPENAI, "https://api.openai.com/v1")
        val deepseekAcc = ConfigStore.keychainAccount(AIProviderPreset.DEEPSEEK, "https://api.deepseek.com/v1")
        val customA = ConfigStore.keychainAccount(AIProviderPreset.CUSTOM, "https://a.example.com/v1")
        val customB = ConfigStore.keychainAccount(AIProviderPreset.CUSTOM, "https://b.example.com/v1")
        assertTrue(openaiAcc != deepseekAcc)
        assertTrue(customA != customB)

        val chatKey = ConfigStore.consentPrefKey(AIConsentPurpose.ASSISTANT_CHAT, AIProviderPreset.OPENAI, "https://api.openai.com/v1").name
        val mealKey = ConfigStore.consentPrefKey(AIConsentPurpose.MEAL_PHOTO, AIProviderPreset.OPENAI, "https://api.openai.com/v1").name
        assertTrue(chatKey != mealKey)

        val sampleEquipments = listOf(
            GymEquipmentEntity(remoteKey = "eq-chest-press-machine", categoryKey = "cat-chest", name = "坐姿推胸机", aliases = "推胸 固定推胸"),
            GymEquipmentEntity(remoteKey = "eq-treadmill", categoryKey = "cat-cardio", name = "跑步机", aliases = "爬坡走 跑步", defaultUnit = "min"),
            GymEquipmentEntity(remoteKey = "eq-rowing-erg", categoryKey = "cat-cardio", name = "划船机", aliases = "有氧划船", defaultUnit = "min"),
            GymEquipmentEntity(remoteKey = "eq-seated-cable-row", categoryKey = "cat-back", name = "坐姿绳索划船机", aliases = "坐姿划船 划船")
        )

        val m1 = NornirEquipmentMatcher.match("坐姿推胸", sampleEquipments, preferTimed = false)
        assertTrue(m1 is EquipmentMatchOutcome.Matched && m1.equipment.remoteKey == "eq-chest-press-machine")

        val m2 = NornirEquipmentMatcher.match("跑步机", sampleEquipments, preferTimed = true)
        assertTrue(m2 is EquipmentMatchOutcome.Matched && m2.equipment.remoteKey == "eq-treadmill")

        val mCardioRow = NornirEquipmentMatcher.match("划船机", sampleEquipments, preferTimed = true)
        assertTrue(mCardioRow is EquipmentMatchOutcome.Matched && mCardioRow.equipment.remoteKey == "eq-rowing-erg")

        val mStrengthRow = NornirEquipmentMatcher.match("划船机", sampleEquipments, preferTimed = false)
        assertTrue(mStrengthRow is EquipmentMatchOutcome.Matched && mStrengthRow.equipment.remoteKey == "eq-seated-cable-row")
    }

    @Test
    fun testAIVisionLenientParsingVisionModelRoutingAndSafeHistoryWindow() {
        val noisy = """
            思考 {说明}：
            ```json
            {
              "title": "红烧牛肉面",
              "items": [
                {"name": "卤牛肉", "estimated_grams": "120g", "calories": "240 kcal", "protein": 28.5, "carbs": "2", "fat": 12},
                {"name": "面条与青菜", "estimatedGrams": 250.4, "calories": 360, "proteinGrams": 11, "carbsGrams": 68, "fatGrams": 4.5}
              ]
            }
            ```
        """.trimIndent()
        val meal = AIVisionClient.parseMealAnalysis(noisy)
        assertEquals("红烧牛肉面", meal.title)
        assertEquals(2, meal.items.size)
        assertEquals(120, meal.items[0].estimatedGrams)
        assertEquals(240.0, meal.items[0].calories, 0.01)
        assertEquals(600.0, meal.totalCalories, 0.01)

        val bf = AIVisionClient.parseBodyFatAnalysis("""{"estimated_percent":"18.4%","visual_observations":"腹部线条初现"}""", BodySex.MALE)
        assertEquals(18.4, bf.estimatedPercent, 0.01)

        val split = AIConfigurationSnapshot(
            provider = AIProviderPreset.DEEPSEEK,
            baseUrl = "https://proxy.example.com/v1",
            modelName = "deepseek-chat",
            apiKey = "sk-test",
            visionModelName = "gpt-4.1-mini"
        )
        assertEquals("gpt-4.1-mini", split.forVision().modelName)

        val history = listOf(
            buildJsonObject { put("role", "tool"); put("tool_call_id", "c1"); put("content", "{}") },
            buildJsonObject { put("role", "assistant"); put("content", "old") },
            buildJsonObject { put("role", "user"); put("content", "hi") }
        )
        val windowed = AssistantConversationStore.safeHistoryWindow(history, maxMessages = 3)
        assertEquals(1, windowed.size)
        assertEquals("user", windowed.first()["role"]?.toString()?.trim('"'))
    }

    @Test
    fun testLogStoreEnforcesMemoryDiskCapsAndPrivacyRedaction() {
        val dirty = "Authorization: Bearer sk-1234567890abcdef key=sk-abcdefghijklmno123 img=data:image/jpeg;base64,ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890 " + "x".repeat(700)
        val clean = NornirLogStore.sanitizeAndTruncate(dirty)
        assertFalse(clean.contains("sk-1234567890abcdef"))
        assertFalse(clean.contains("sk-abcdefghijklmno123"))
        assertFalse(clean.contains("ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890"))
        assertTrue(clean.contains("[REDACTED]"))
        assertTrue(clean.contains("[IMAGE_BASE64_OMITTED]"))
        assertTrue(clean.length <= NornirLogStore.MAX_MESSAGE_LENGTH + 1)

        val baseTmp = File(System.getProperty("java.io.tmpdir"), "nornir-log-test-${java.util.UUID.randomUUID()}")
        try {
            NornirLogStore.clearAllLogs()
            NornirLogStore.initWithDirectories(File(baseTmp, "logs"), File(baseTmp, "export"))
            val pad = "A".repeat(460)
            for (i in 0 until 1500) {
                NornirLogStore.info(NornirLogCategory.AI, "stress-$i $pad")
            }
            val stats = NornirLogStore.storageStats()
            assertEquals(NornirLogStore.MAX_MEMORY_ENTRIES, stats.memoryEntryCount)
            assertTrue(stats.diskBytesUsed in 1..NornirLogStore.MAX_TOTAL_DISK_BYTES)
            assertTrue(stats.fileCount <= 2)

            val exported = NornirLogStore.createShareableLogFile()
            assertNotNull(exported)
            assertTrue(exported!!.readText().contains("Nornir 诊断日志报告"))

            NornirLogStore.clearAllLogs()
            val after = NornirLogStore.storageStats()
            assertEquals(0, after.memoryEntryCount)
            assertEquals(0L, after.diskBytesUsed)
        } finally {
            baseTmp.deleteRecursively()
        }
    }

    @Test
    fun testTabOrderNormalizationAndLaunchTabResolution() {
        assertEquals(listOf(NornirTab.TRAIN, NornirTab.MEALS, NornirTab.SPEND), NornirTab.parseOrder(null))
        assertEquals(listOf(NornirTab.TRAIN, NornirTab.MEALS, NornirTab.SPEND), NornirTab.parseOrder(""))
        assertEquals(listOf(NornirTab.TRAIN, NornirTab.MEALS, NornirTab.SPEND), NornirTab.parseOrder("unknown,bad"))
        assertEquals(listOf(NornirTab.SPEND, NornirTab.TRAIN, NornirTab.MEALS), NornirTab.parseOrder("spend,spend,train"))
        assertEquals(listOf(NornirTab.MEALS, NornirTab.TRAIN, NornirTab.SPEND), NornirTab.parseOrder("meals,unknown"))

        val permutations = listOf(
            listOf(NornirTab.TRAIN, NornirTab.MEALS, NornirTab.SPEND),
            listOf(NornirTab.TRAIN, NornirTab.SPEND, NornirTab.MEALS),
            listOf(NornirTab.MEALS, NornirTab.TRAIN, NornirTab.SPEND),
            listOf(NornirTab.MEALS, NornirTab.SPEND, NornirTab.TRAIN),
            listOf(NornirTab.SPEND, NornirTab.TRAIN, NornirTab.MEALS),
            listOf(NornirTab.SPEND, NornirTab.MEALS, NornirTab.TRAIN)
        )
        for (order in permutations) {
            val serialized = NornirTab.serializeOrder(order)
            assertEquals(order, NornirTab.parseOrder(serialized))
            assertEquals(order.first(), LaunchTabPreference.FIRST.resolveInitialTab(order, NornirTab.SPEND))
        }

        val customOrder = listOf(NornirTab.MEALS, NornirTab.SPEND, NornirTab.TRAIN)
        assertEquals(NornirTab.MEALS, LaunchTabPreference.FIRST.resolveInitialTab(customOrder, NornirTab.TRAIN))
        assertEquals(NornirTab.SPEND, LaunchTabPreference.LAST.resolveInitialTab(customOrder, NornirTab.SPEND))
        assertEquals(NornirTab.MEALS, LaunchTabPreference.LAST.resolveInitialTab(customOrder, null))
        assertEquals(NornirTab.TRAIN, LaunchTabPreference.TRAIN.resolveInitialTab(customOrder, NornirTab.SPEND))
        assertEquals(NornirTab.MEALS, LaunchTabPreference.MEALS.resolveInitialTab(customOrder, NornirTab.TRAIN))
        assertEquals(NornirTab.SPEND, LaunchTabPreference.SPEND.resolveInitialTab(customOrder, NornirTab.TRAIN))
        assertEquals(LaunchTabPreference.FIRST, LaunchTabPreference.fromRaw("corrupt_value"))
    }

    @Test
    fun testWarmupAndStretchEquipmentMatching() {
        val combinedWarmup = WorkoutSetLogEntity(
            dayKey = "2026-12-29",
            equipmentKey = "eq-warmup-shoulder",
            equipmentNameSnapshot = "肩袖与上肢激活 · 热身泡沫轴放松",
            categoryKeySnapshot = "cat-warmup",
            phaseRaw = WorkoutPhase.WARMUP.rawValue,
            weight = 8.0,
            unit = "min",
            reps = 1
        )
        assertTrue(combinedWarmup.matchesEquipment("eq-warmup-shoulder", "肩袖与上肢激活"))
        assertTrue(combinedWarmup.matchesEquipment("eq-warmup-foam", "热身泡沫轴放松"))
        assertFalse(combinedWarmup.matchesEquipment("eq-warmup-hips", "动态开髋与下肢激活"))
    }

    @Test
    fun testAdaptiveMealtimeLearnerAndWidgetPriority() {
        val zone = java.time.ZoneOffset.ofHours(8)
        fun epoch(day: Int, hour: Int, min: Int): Long =
            java.time.LocalDate.of(2026, 12, day).atTime(hour, min).atZone(zone).toInstant().toEpochMilli()

        val samples = listOf(
            com.nornir.app.domain.MealTimeSample("午餐", epoch(25, 13, 0)),
            com.nornir.app.domain.MealTimeSample("午餐", epoch(26, 13, 10)),
            com.nornir.app.domain.MealTimeSample("午餐", epoch(27, 13, 20)),
            com.nornir.app.domain.MealTimeSample("晚餐", epoch(26, 19, 30)),
            com.nornir.app.domain.MealTimeSample("晚餐", epoch(27, 19, 50))
        )
        val learned = com.nornir.app.domain.LearnedMealSchedule.learn(samples, zone)
        assertTrue(learned.isLearned(com.nornir.app.domain.MealtimeSlot.LUNCH))
        assertEquals(13 * 60 + 10, learned.lunchMinute)
        assertTrue(learned.isLearned(com.nornir.app.domain.MealtimeSlot.DINNER))
        assertEquals(19 * 60 + 40, learned.dinnerMinute)

        val check1305 = epoch(29, 13, 5)
        assertEquals(
            com.nornir.app.domain.MealtimeSlot.LUNCH,
            learned.activeMealNudge(check1305, emptySet(), zone)?.slot
        )
        assertNull(learned.activeMealNudge(check1305, setOf("午餐"), zone))

        assertEquals(com.nornir.app.domain.NonoMilestoneTier.STARTER, com.nornir.app.domain.NonoMilestoneTier.forTrainingDays(0))
        assertEquals(com.nornir.app.domain.NonoMilestoneTier.SPARK, com.nornir.app.domain.NonoMilestoneTier.forTrainingDays(5))
        assertEquals(com.nornir.app.domain.NonoMilestoneTier.FIRE, com.nornir.app.domain.NonoMilestoneTier.forTrainingDays(10))
        assertEquals(com.nornir.app.domain.NonoMilestoneTier.LEGEND, com.nornir.app.domain.NonoMilestoneTier.forTrainingDays(20))
    }

    @Test
    fun testBarcodeLookupHonestNotFoundAndLabelConversion() {
        // Unlisted Chinese barcode (e.g. Mingren soda water) must return null — never fake 450 kcal!
        val notFoundJson = """{"code":"6938309713465","status":0,"status_verbose":"product not found"}"""
        assertNull(com.nornir.app.domain.BarcodeFoodLookup.parseOpenFoodFactsResponse("6938309713465", notFoundJson))

        // Valid Open Food Facts response parses real serving nutrition accurately
        val cocaJson = """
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
        """.trimIndent()
        val parsed = com.nornir.app.domain.BarcodeFoodLookup.parseOpenFoodFactsResponse("5449000000996", cocaJson)
        assertNotNull(parsed)
        assertEquals(145.0, parsed!!.calories, 0.01)
        assertEquals(0.0, parsed.proteinGrams, 0.01)
        assertEquals(36.0, parsed.carbsGrams, 0.01)
        assertEquals(0.0, parsed.fatGrams, 0.01)

        // Nutrition label kJ -> kcal conversion: 34 kJ/100mL, 2.0g carbs/100mL, 500mL bottle => ~41 kcal, 10g carbs
        val converted = com.nornir.app.domain.BarcodeFoodLookup.computeFromNutritionLabel(
            energyPer100 = 34.0,
            energyIsKj = true,
            proteinPer100 = 0.0,
            carbsPer100 = 2.0,
            fatPer100 = 0.0,
            netAmount = 500.0
        )
        assertEquals(41.0, converted.calories, 0.01)
        assertEquals(10.0, converted.carbsGrams, 0.01)
        assertEquals(0.0, converted.proteinGrams, 0.01)
        assertEquals(0.0, converted.fatGrams, 0.01)
    }

    @Test
    fun testGeminiThoughtSignaturePreservedOnToolCall() {
        val rawCall = kotlinx.serialization.json.buildJsonObject {
            put("id", kotlinx.serialization.json.JsonPrimitive("call_gemini_1"))
            put("type", kotlinx.serialization.json.JsonPrimitive("function"))
            put("function", kotlinx.serialization.json.buildJsonObject {
                put("name", kotlinx.serialization.json.JsonPrimitive("log_completed_workout"))
                put("arguments", kotlinx.serialization.json.JsonPrimitive("{}"))
            })
            put("extra_content", kotlinx.serialization.json.buildJsonObject {
                put("google", kotlinx.serialization.json.buildJsonObject {
                    put("thought_signature", kotlinx.serialization.json.JsonPrimitive("sig_abc123"))
                })
            })
        }
        val call = com.nornir.app.domain.AIChatToolCall(
            id = "call_gemini_1",
            name = "log_completed_workout",
            argumentsJson = "{}",
            rawToolCallJson = rawCall
        )
        val sig = call.rawToolCallJson
            ?.get("extra_content")
            ?.let { it as kotlinx.serialization.json.JsonObject }
            ?.get("google")
            ?.let { it as kotlinx.serialization.json.JsonObject }
            ?.get("thought_signature")
            ?.let { (it as kotlinx.serialization.json.JsonPrimitive).content }
        assertEquals("sig_abc123", sig)
    }

    @Test
    fun testExpenseDeductionSignNotFlippedByReceiptNoise() = kotlinx.coroutines.runBlocking {
        val wechatWithFooter = """
            12:34
            支付成功
            微信支付有优惠 满10减2
            瑞幸咖啡
            -¥27.50
            收款方 瑞幸咖啡
            付款方式 微信支付 零钱(剩余¥320.50)
            申请退款 · 联系商户退款
            支付有礼 金币已到账
        """.trimIndent()
        val wx = ExpenseParser.parsePaymentText(wechatWithFooter)
        assertNotNull(wx)
        assertEquals(27.50, wx!!.amount, 0.01)
        assertFalse(wx.isIncome)

        val alipayWithPromo = """
            付款成功
            ¥38.50
            收款方：滴滴出行
            付款方式：花呗
            申请退款
            笔笔返现 · 蚂蚁积分+2 · 余额宝转入
        """.trimIndent()
        val ali = ExpenseParser.parsePaymentText(alipayWithPromo)
        assertNotNull(ali)
        assertEquals(38.50, ali!!.amount, 0.01)
        assertFalse(ali.isIncome)

        val debitSms = "【招商银行】您尾号8821的信用卡在瑞幸咖啡消费人民币27.50元，消费已入账，当前余额12500.00元。"
        val sms = ExpenseParser.parseBankDebitSMS(debitSms, allowRemoteAIFallback = false)
        assertNotNull(sms)
        assertEquals(27.50, sms!!.amount, 0.01)
        assertFalse(sms.isIncome)

        val realIncome = "收款成功\n+¥500.00\n已存入零钱"
        val inc = ExpenseParser.parsePaymentText(realIncome)
        assertNotNull(inc)
        assertTrue(inc!!.isIncome)

        val realRefund = "当前状态 已全额退款\n-¥38.50\n退款已到账"
        val ref = ExpenseParser.parsePaymentText(realRefund)
        assertNotNull(ref)
        assertTrue(ref!!.isIncome)
    }

    @Test
    fun testNutritionLabelOcrMathAndKjAutoCorrection() {
        val ocr = """
            高钙水牛乳豆乳餐包
            净含量：65g
            营养成分表
            项目 每100克(g) NRV%
            能量 1480 千焦(kJ) 18%
            蛋白质 8.5克 14%
            脂肪 14.0克 23%
            碳水化合物 48.0克 16%
        """.trimIndent()
        val summary = com.nornir.app.domain.NutritionLabelOcrParser.parse(ocr)
        assertTrue(summary.hasNutritionTable)
        assertEquals(1480.0, summary.energyValue!!, 0.01)
        assertEquals(65.0, summary.netWeightAmount!!, 0.01)
        assertTrue(summary.promptReference.contains("354 kcal"))
        assertTrue(summary.promptReference.contains("230 kcal"))

        val kjBugJson = """
            {
              "title": "高钙水牛乳豆乳餐包",
              "summary": "奶香浓郁",
              "confidenceNote": "按100g估算",
              "items": [
                {"name": "高钙水牛乳豆乳餐包", "estimatedGrams": 100, "calories": 1155, "proteinGrams": 8, "carbsGrams": 46, "fatGrams": 6.5}
              ]
            }
        """.trimIndent()
        val fixed = AIVisionClient.parseMealAnalysis(kjBugJson)
        assertEquals(276.0, fixed.totalCalories, 0.01)
        assertTrue(fixed.confidenceNote.contains("千焦"))
    }

    @Test
    fun testCardioEquipmentSpecAndCalorieEstimator() {
        // 1. Elliptical uses 阻尼 (RESISTANCE), NEVER incline or speed
        val ellipticalSpec = CardioEquipmentSpec.resolve("eq-elliptical", "椭圆机")
        val ellipticalKinds = ellipticalSpec.fields.map { it.kind }
        assertEquals(
            listOf(CardioMetricKind.RESISTANCE, CardioMetricKind.DISTANCE, CardioMetricKind.CALORIES),
            ellipticalKinds
        )
        assertEquals("阻尼 档", ellipticalSpec.fields.first().shortLabel)
        assertFalse(CardioMetricKind.INCLINE in ellipticalKinds)
        assertFalse(CardioMetricKind.SPEED in ellipticalKinds)

        // 2. StairMaster uses 速度档 + 消耗, NEVER incline
        val stairSpec = CardioEquipmentSpec.resolve("eq-stairmaster", "爬楼机")
        assertEquals(
            listOf(CardioMetricKind.RESISTANCE, CardioMetricKind.CALORIES),
            stairSpec.fields.map { it.kind }
        )

        // 3. Treadmill keeps 坡度 + 速度 + 距离 + 消耗
        val treadmillSpec = CardioEquipmentSpec.resolve("eq-treadmill", "跑步机")
        assertEquals(
            listOf(CardioMetricKind.INCLINE, CardioMetricKind.SPEED, CardioMetricKind.DISTANCE, CardioMetricKind.CALORIES),
            treadmillSpec.fields.map { it.kind }
        )

        // 4. Elliptical cardioMetricsTags prints "阻尼 8 档"
        val ellipticalLog = WorkoutSetLogEntity(
            dayKey = "2026-12-30",
            equipmentKey = "eq-elliptical",
            equipmentNameSnapshot = "椭圆机",
            categoryKeySnapshot = "cat-cardio",
            phaseRaw = WorkoutPhase.CARDIO.rawValue,
            weight = 30.0,
            unit = "min",
            reps = 1,
            resistanceLevel = 8
        )
        assertTrue(ellipticalLog.cardioMetricsTags.contains("阻尼 8 档"))

        // 5. Realistic MET & ACSM calorie burn math matching iOS 1:1
        val ellipDefault = WorkoutCalorieEstimator.estimateCardioCalories(
            equipmentKey = "eq-elliptical",
            equipmentName = "椭圆机",
            durationMinutes = 30.0,
            bodyWeightKg = 70.0
        )
        val ellipLevel8 = WorkoutCalorieEstimator.estimateCardioCalories(
            equipmentKey = "eq-elliptical",
            equipmentName = "椭圆机",
            durationMinutes = 30.0,
            bodyWeightKg = 70.0,
            resistanceLevel = 8
        )
        val ellipLevel12 = WorkoutCalorieEstimator.estimateCardioCalories(
            equipmentKey = "eq-elliptical",
            equipmentName = "椭圆机",
            durationMinutes = 30.0,
            bodyWeightKg = 70.0,
            resistanceLevel = 12
        )
        assertEquals(193.0, ellipDefault, 0.01)
        assertEquals(225.0, ellipLevel8, 0.01)
        assertTrue(ellipLevel12 > ellipLevel8)

        val treadmillIncline = WorkoutCalorieEstimator.estimateCardioCalories(
            equipmentKey = "eq-treadmill",
            equipmentName = "跑步机",
            durationMinutes = 30.0,
            bodyWeightKg = 70.0,
            inclinePercent = 12.0,
            speedKmh = 4.5
        )
        assertTrue(treadmillIncline in 265.0..280.0)

        // 6. Daily burn summary combines auto-estimated cardio, explicit cardio, and clamped strength sets
        val session = WorkoutSessionEntity(
            dayKey = "2026-12-30",
            title = "有氧 + 力量",
            statusRaw = "completed",
            durationSeconds = 5 * 3600
        )
        val cardioAuto = WorkoutSetLogEntity(
            dayKey = "2026-12-30",
            equipmentKey = "eq-elliptical",
            equipmentNameSnapshot = "椭圆机",
            categoryKeySnapshot = "cat-cardio",
            phaseRaw = WorkoutPhase.CARDIO.rawValue,
            weight = 30.0,
            unit = "min",
            reps = 1,
            sessionId = session.id,
            resistanceLevel = 8,
            caloriesBurned = 0.0
        )
        val stairExplicit = WorkoutSetLogEntity(
            dayKey = "2026-12-30",
            equipmentKey = "eq-stairmaster",
            equipmentNameSnapshot = "爬楼机",
            categoryKeySnapshot = "cat-cardio",
            phaseRaw = WorkoutPhase.CARDIO.rawValue,
            weight = 20.0,
            unit = "min",
            reps = 1,
            sessionId = session.id,
            caloriesBurned = 210.0
        )
        val strengthSets = (1..4).map { idx ->
            WorkoutSetLogEntity(
                dayKey = "2026-12-30",
                equipmentKey = "eq-bench-press",
                equipmentNameSnapshot = "杠铃卧推",
                categoryKeySnapshot = "cat-chest",
                phaseRaw = WorkoutPhase.STRENGTH.rawValue,
                setIndex = idx,
                weight = 60.0,
                unit = "kg",
                reps = 10,
                sessionId = session.id
            )
        }
        val summary = WorkoutCalorieEstimator.dailyBurnSummary(
            logs = listOf(cardioAuto, stairExplicit) + strengthSets,
            sessions = listOf(session),
            bodyWeightKg = 70.0
        )
        assertTrue(summary.hasWorkout)
        assertEquals(435.0, summary.cardioKcal, 0.01)
        assertTrue(summary.strengthKcal in 45.0..85.0)
        assertEquals(summary.cardioKcal + summary.strengthKcal, summary.totalBurnedKcal, 0.01)

        // 7. All cardio machines & muscle-group strength METs work (rowing, spin bike, jump rope, legs > arms)
        val rowingKcal = WorkoutCalorieEstimator.estimateCardioCalories("eq-rowing-erg", "风阻划船机", 20.0, 70.0, resistanceLevel = 6)
        val bikeKcal = WorkoutCalorieEstimator.estimateCardioCalories("eq-spin-bike", "动感单车 / 健身车", 30.0, 70.0, resistanceLevel = 8)
        val jumpRopeKcal = WorkoutCalorieEstimator.estimateCardioCalories("eq-jump-rope", "跳绳 / 自由有氧", 15.0, 70.0)
        assertTrue(rowingKcal > 150.0)
        assertTrue(bikeKcal > 200.0)
        assertTrue(jumpRopeKcal > 140.0)

        val legSet = WorkoutCalorieEstimator.estimateStrengthSetCalories("cat-legs", "史密斯深蹲", 80.0, "kg", 10, 70.0)
        val armSet = WorkoutCalorieEstimator.estimateStrengthSetCalories("cat-arms", "牧师凳弯举机", 15.0, "kg", 10, 70.0)
        assertTrue(legSet > armSet)
    }

    @Test
    fun testFourLanguageLocalizationAndGlobalBankSMS() {
        val prevLang = L10n.preferredLanguage
        val prevCurr = L10n.preferredCurrency
        try {
            L10n.update(AppLanguage.EN, AppCurrency.USD)
            assertEquals("Train", L10n.t("训练"))
            assertEquals("Meals", L10n.t("饮食"))
            assertEquals("Spend", L10n.t("账单"))
            assertEquals("Elliptical", L10n.equipmentName("eq-elliptical", "椭圆机"))
            assertEquals("$", L10n.currencySymbol)

            L10n.update(AppLanguage.JA, AppCurrency.JPY)
            assertEquals("トレ", L10n.t("训练"))
            assertEquals("クロストレーナー", L10n.equipmentName("eq-elliptical", "椭圆机"))
            assertEquals("¥", L10n.currencySymbol)

            L10n.update(AppLanguage.ZH_HANT, AppCurrency.TWD)
            assertEquals("訓練", L10n.t("训练"))
            assertEquals("橢圓機", L10n.equipmentName("eq-elliptical", "椭圆机"))
            assertEquals("NT$", L10n.currencySymbol)

            val usBank = ExpenseParser.parseBankTransactionSMS(
                "Chase: Your card ending in 8821 was charged $18.50 at Starbucks.",
                senderTitle = "Chase"
            )
            assertNotNull(usBank)
            assertEquals(18.50, usBank!!.amount, 0.01)
            assertFalse(usBank.isIncome)

            val jpBank = ExpenseParser.parseBankTransactionSMS(
                "【三井住友カード】ご利用のお知らせ：カード末尾8821にて 1,280円 のご利用がありました。",
                senderTitle = "SMBC"
            )
            assertNotNull(jpBank)
            assertEquals(1280.0, jpBank!!.amount, 0.01)
            assertFalse(jpBank.isIncome)
        } finally {
            L10n.update(prevLang, prevCurr)
        }
    }

    @Test
    fun assistantOnlyRequestsDeletionForAnExistingWorkoutTarget() {
        val item = WorkoutSessionItem(equipmentKey = "press", equipmentName = "推胸", categoryKey = "cat-chest")
        val session = WorkoutSessionEntity(
            dayKey = "2026-12-29", title = "上肢",
            plannedItemsJson = WorkoutSessionEntity.encodeItems(listOf(item))
        )
        val log = WorkoutSetLogEntity(
            dayKey = session.dayKey, equipmentKey = item.equipmentKey, equipmentNameSnapshot = item.equipmentName,
            categoryKeySnapshot = item.categoryKey, sessionId = session.id, sessionItemId = item.id
        )
        fun request(kind: String, id: String) = NornirAIToolExecutor.execRequestDeleteWorkout(
            buildJsonObject { put("kind", kind); put("id", id) }, listOf(session), listOf(log)
        )
        assertNull(request("item", session.id).pendingDelete)
        assertNull(request("set", item.id).pendingDelete)
        val deleteItem = requireNotNull(request("item", item.id).pendingDelete)
        assertTrue(deleteItem.title.contains(item.equipmentName))
        assertTrue(deleteItem.detail.contains(session.dayKey))
        val deleteSet = requireNotNull(request("set", log.id).pendingDelete)
        assertTrue(deleteSet.title.contains(item.equipmentName))
        assertTrue(deleteSet.detail.contains(session.dayKey))
    }
}

private class InMemoryExpenseDao : ExpenseDao {
    private val expenses = mutableListOf<ExpenseRecordEntity>()
    private val rules = mutableMapOf<String, MerchantCategoryRuleEntity>()
    private val flow = MutableStateFlow<List<ExpenseRecordEntity>>(emptyList())

    override fun observeAllExpenses(): Flow<List<ExpenseRecordEntity>> = flow
    override suspend fun getAllExpenses(): List<ExpenseRecordEntity> = expenses.toList()
    override suspend fun findByFingerprint(fingerprint: String): ExpenseRecordEntity? =
        expenses.firstOrNull { it.dedupFingerprint == fingerprint }

    override suspend fun getById(id: String): ExpenseRecordEntity? = expenses.firstOrNull { it.id == id }
    override suspend fun upsertExpense(expense: ExpenseRecordEntity) {
        expenses.removeAll { it.id == expense.id }
        expenses.add(expense)
        flow.value = expenses.toList()
    }

    override suspend fun upsertExpenses(expenses: List<ExpenseRecordEntity>) {
        expenses.forEach { upsertExpense(it) }
    }

    override suspend fun deleteById(id: String) {
        expenses.removeAll { it.id == id }
        flow.value = expenses.toList()
    }

    override suspend fun deleteExpense(expense: ExpenseRecordEntity) {
        deleteById(expense.id)
    }

    override suspend fun findMerchantRule(normalized: String): MerchantCategoryRuleEntity? = rules[normalized]
    override suspend fun getAllMerchantRules(): List<MerchantCategoryRuleEntity> = rules.values.toList()
    override suspend fun upsertMerchantRule(rule: MerchantCategoryRuleEntity) {
        rules[rule.normalizedMerchant] = rule
    }

    override suspend fun upsertMerchantRules(rules: List<MerchantCategoryRuleEntity>) {
        rules.forEach { upsertMerchantRule(it) }
    }
}
