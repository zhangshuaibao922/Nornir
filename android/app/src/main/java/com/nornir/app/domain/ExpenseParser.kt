package com.nornir.app.domain

import com.nornir.app.data.local.ExpenseCategory
import com.nornir.app.data.local.ExpenseDao
import com.nornir.app.data.local.ExpenseRecordEntity
import com.nornir.app.data.local.MerchantCategoryRuleEntity
import com.nornir.app.data.local.PaymentSource
import com.nornir.app.data.prefs.AIConfigurationSnapshot
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

data class ParsedExpense(
    val amount: Double,
    val isIncome: Boolean,
    val merchant: String,
    val category: ExpenseCategory,
    val source: PaymentSource,
    val occurredAt: Long = System.currentTimeMillis(),
    val note: String = "",
    val rawSnippet: String = ""
)

data class SaveExpenseOutcome(
    val record: ExpenseRecordEntity,
    val isDuplicate: Boolean
)

/**
 * 1:1 Kotlin port of iOS ExpenseParserService.swift:
 * - Deterministic zero-latency Chinese receipt / bank SMS / payment notification / voice parser
 * - Strict debit-only bank & notification filtering (ignores income, refunds, balance increases, OTPs)
 * - 5-minute deduplication fingerprint & learned merchant category memory
 * - WeChat Pay & Alipay CSV bill importer (UTF-8 + GB18030)
 */
object ExpenseParser {

    private val bankNonDebitMarkers = listOf(
        "消费退款", "消费退货", "消费撤销", "消费返现",
        "退款", "退货", "退回", "撤销", "冲正", "返现",
        "入账", "收入", "转入", "存入", "到账", "收款",
        "工资", "代发", "结息", "分红", "还款", "增加",
        "获赠", "验证码", "动态码", "校验码", "应还款", "账单已出"
    )

    private val bankDebitMarkers = listOf(
        "支出", "扣款", "扣费", "消费", "付款", "支付",
        "转出", "取款", "取现", "代扣", "扣划", "扣除",
        "划扣", "刷卡", "缴费", "购买", "paid", "spent", "charged", "purchase"
    )

    private val balanceClauseRegex = Regex(
        """(?:当前|活期|账户|卡内|可用)?(?:余额|额度)\s*(?:为|[:：])?\s*(?:人民币|RMB|CNY|¥|￥)?\s*[0-9,]+(?:\.[0-9]{1,2})?\s*元?"""
    )

    private val amountPatterns = listOf(
        Regex("""(?:[-+]\s*)?[¥$]\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE),
        Regex("""(?:人民币|RMB|CNY|USD|金额|实付|合计|消费|支出|扣款|付款|花了|花费|paid|spent|charged)\s*[:：]?\s*[¥$]?\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE),
        Regex("""([0-9]{1,6}(?:\.[0-9]{1,2})?)\s*(?:元|块|RMB|CNY)""", RegexOption.IGNORE_CASE),
        Regex("""^[-+]?\s*([0-9]{1,6}\.[0-9]{2})$""", setOf(RegexOption.MULTILINE))
    )

    private val trailingNumberRegex = Regex("""([0-9]{1,5}(?:\.[0-9]{1,2})?)""")

    private val labeledMerchantPatterns = listOf(
        Regex("""(?:收款方|商户全称|商户名称|商品说明|交易对方|商家)\s*[:：]?\s*([^\n]{2,32})"""),
        Regex("""向\s*([^\n支付付款]{2,24})\s*(?:付款|支付)"""),
        Regex("""(?:在|于)\s*([^\n消费支出]{2,24}?)\s*(?:消费|支出|扣款)"""),
        Regex("""(?:at|to)\s+([A-Za-z0-9 &'\-.]{2,28})""", RegexOption.IGNORE_CASE)
    )

    private val trailingAmountStripRegex = Regex(
        """(?:花了|花费|消费|付了)?\s*¥?\s*[0-9]+(?:\.[0-9]{1,2})?\s*(?:元|块)?"""
    )

    private val timeOnlyRegex = Regex("""^\d{2}:\d{2}$""")
    private val numberOnlyRegex = Regex("""^[-+]?\d+(?:\.\d{1,2})?$""")

    private val noiseWords = setOf(
        "支付成功", "付款成功", "微信支付", "支付宝", "完成", "账单详情",
        "付款方式", "当前状态", "支付时间", "交易单号", "商户单号", "零钱", "花呗", "优惠"
    )

    private val strictRefundOrIncomeMarkers = listOf(
        "消费退款", "消费退货", "消费撤销", "消费返现",
        "收款成功", "已存入零钱", "入账", "收入", "工资",
        "退款", "退回", "转入", "存入", "到账", "增加", "返现", "结息"
    )

    private val expenseMarkers = listOf(
        "支付成功", "付款成功", "消费", "支出", "扣款", "扣费", "代扣", "花了", "买了"
    )

    private val categoryRules: List<Pair<ExpenseCategory, List<String>>> = listOf(
        ExpenseCategory.DINING to listOf(
            "咖啡", "瑞幸", "星巴克", "luckin", "starbucks", "奶茶", "喜茶", "霸王茶姬",
            "麦当劳", "肯德基", "美团", "饿了么", "餐", "饭", "面", "粉", "烧烤", "火锅",
            "早餐", "午饭", "午餐", "晚饭", "晚餐", "外卖", "食堂", "便利店", "7-11", "全家", "罗森", "盒马"
        ),
        ExpenseCategory.TRANSPORT to listOf(
            "滴滴", "打车", "地铁", "公交", "高铁", "12306", "出行", "加油", "中石化", "中石油",
            "充电", "停车", "高速", "航空", "机票", "单车", "哈啰", "青桔", "uber", "transit"
        ),
        ExpenseCategory.FITNESS to listOf(
            "健身", "乐刻", "超级猩猩", "蛋白粉", "肌酸", "迪卡侬", "lululemon", "nike",
            "gym", "私教", "游泳", "羽毛球", "网球"
        ),
        ExpenseCategory.GROCERIES to listOf(
            "超市", "山姆", "沃尔玛", "永辉", "叮咚", "买菜", "菜市场", "水果", "生鲜", "日用", "屈臣氏"
        ),
        ExpenseCategory.SHOPPING to listOf(
            "淘宝", "天猫", "京东", "拼多多", "苹果", "apple store", "优衣库", "服饰", "鞋",
            "数码", "百货", "商场", "亚马逊", "amazon"
        ),
        ExpenseCategory.ENTERTAINMENT to listOf(
            "电影", "猫眼", "淘票票", "steam", "游戏", "spotify", "音乐", "视频", "会员",
            "ktv", "演出", "酒吧", "咖啡馆"
        ),
        ExpenseCategory.HOUSING to listOf(
            "房租", "物业", "水费", "电费", "燃气", "宽带", "话费", "联通", "移动", "电信"
        ),
        ExpenseCategory.HEALTH to listOf(
            "医院", "药房", "大药房", "诊所", "体检", "牙科", "挂号", "医疗"
        )
    )

    // MARK: - Smart Hybrid Pipeline (Local Deterministic -> Optional BYOK AI)

    suspend fun parseIntelligently(
        rawText: String,
        hintSource: PaymentSource? = null,
        aiConfig: AIConfigurationSnapshot? = null,
        allowRemoteAIFallback: Boolean = true
    ): ParsedExpense? {
        parsePaymentText(rawText, hintSource)?.let { return it }

        if (allowRemoteAIFallback && aiConfig != null && aiConfig.isConfigured) {
            val remote = runCatching {
                AIVisionClient.extractExpenseFromText(rawText, aiConfig)
            }.getOrNull()
            if (remote != null) {
                return if (hintSource != null) remote.copy(source = hintSource) else remote
            }
        }
        return null
    }

    // MARK: - Bank Debit-Only SMS & Notification Pipeline

    fun isNonDebitBankSMS(rawText: String): Boolean {
        val text = rawText.trim()
        if (text.isEmpty()) return true
        val lower = text.lowercase(Locale.ROOT)
        if (bankNonDebitMarkers.any { text.contains(it) }) return true
        return bankDebitMarkers.none { lower.contains(it.lowercase(Locale.ROOT)) }
    }

    suspend fun parseBankDebitSMS(
        rawText: String,
        aiConfig: AIConfigurationSnapshot? = null,
        allowRemoteAIFallback: Boolean = true
    ): ParsedExpense? {
        if (isNonDebitBankSMS(rawText)) return null
        val sanitized = stripBalanceClauses(rawText)
        val parsed = parseIntelligently(
            rawText = sanitized,
            hintSource = PaymentSource.BANK_SMS,
            aiConfig = aiConfig,
            allowRemoteAIFallback = allowRemoteAIFallback
        ) ?: return null
        if (parsed.isIncome || parsed.amount <= 0.0) return null
        return parsed
    }

    /**
     * Strict parser for Android payment notifications (WeChat, Alipay, Google Wallet, banks, SMS).
     * Never records income, refunds, OTPs, chat messages, or balance figures.
     */
    fun parsePaymentNotification(
        packageName: String,
        title: String,
        body: String
    ): ParsedExpense? {
        val combined = listOf(title.trim(), body.trim()).filter { it.isNotEmpty() }.joinToString("\n")
        if (combined.isEmpty()) return null
        if (isNonDebitBankSMS(combined)) return null

        val hintSource = when (packageName) {
            "com.tencent.mm" -> PaymentSource.WECHAT_PAY
            "com.eg.android.AlipayGphone" -> PaymentSource.ALIPAY
            "com.google.android.apps.walletnfcrel" -> PaymentSource.GOOGLE_WALLET
            "com.google.android.apps.messaging",
            "com.android.mms",
            "com.samsung.android.messaging" -> PaymentSource.BANK_SMS
            else -> detectSource(combined)
        }

        val sanitized = stripBalanceClauses(combined)
        val parsed = parsePaymentText(sanitized, hintSource = hintSource) ?: return null
        if (parsed.isIncome || parsed.amount <= 0.0) return null
        return parsed
    }

    fun stripBalanceClauses(text: String): String =
        balanceClauseRegex.replace(text, "")

    // MARK: - Deterministic Chinese Payment Receipt, Bank SMS & Voice Parser

    fun parsePaymentText(rawText: String, hintSource: PaymentSource? = null): ParsedExpense? {
        val normalized = rawText
            .replace("￥", "¥")
            .replace("，", ",")
            .trim()
        if (normalized.isEmpty()) return null

        val lines = normalized
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val detectedSource = hintSource ?: detectSource(normalized)
        val isIncome = detectIsIncome(normalized)

        val amount = extractAmount(normalized, lines) ?: return null
        if (amount <= 0.0) return null

        val merchant = extractMerchant(normalized, lines, detectedSource)
        val category = if (isIncome) ExpenseCategory.INCOME else inferCategory(merchant, normalized)

        return ParsedExpense(
            amount = amount,
            isIncome = isIncome,
            merchant = merchant,
            category = category,
            source = detectedSource,
            occurredAt = System.currentTimeMillis(),
            note = "",
            rawSnippet = normalized.take(240)
        )
    }

    fun detectSource(text: String): PaymentSource = when {
        text.contains("支付宝") || text.contains("花呗") || text.contains("余额宝") -> PaymentSource.ALIPAY
        text.contains("微信支付") || text.contains("零钱") || text.contains("微信零钱") -> PaymentSource.WECHAT_PAY
        text.contains("Google Wallet", ignoreCase = true) || text.contains("Google Pay", ignoreCase = true) -> PaymentSource.GOOGLE_WALLET
        text.contains("Apple Pay") || text.contains("ApplePay") -> PaymentSource.APPLE_PAY
        text.contains("银行") || text.contains("尾号") || text.contains("信用卡") -> PaymentSource.BANK_SMS
        text.contains("收款方") -> PaymentSource.WECHAT_PAY
        else -> PaymentSource.SCREENSHOT
    }

    private fun detectIsIncome(text: String): Boolean {
        if (strictRefundOrIncomeMarkers.any { text.contains(it) }) return true
        if (expenseMarkers.any { text.contains(it) }) return false
        return false
    }

    private fun extractAmount(text: String, lines: List<String>): Double? {
        // Priority 1: Explicit currency symbol or labeled amount
        for (pattern in amountPatterns) {
            for (match in pattern.findAll(text)) {
                val rawNum = match.groupValues.getOrNull(1)?.replace(",", "") ?: continue
                val value = rawNum.toDoubleOrNull()
                if (value != null && value > 0.0 && value < 1_000_000.0) {
                    return value
                }
            }
        }

        // Priority 2: Standalone decimal line (e.g. "-38.50" or "25.00")
        for (line in lines) {
            val cleaned = line.replace(",", "").replace("-", "").replace("+", "").trim()
            val value = cleaned.toDoubleOrNull()
            if (value != null && value > 0.0 && value < 500_000.0 && cleaned.contains(".")) {
                return value
            }
        }

        // Priority 3: Natural voice phrase trailing number (e.g. "咖啡 19.9" or "打车28")
        val lastMatch = trailingNumberRegex.findAll(text).lastOrNull()
        val lastVal = lastMatch?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        if (lastVal != null && lastVal > 0.0 && lastVal < 100_000.0) {
            return lastVal
        }

        return null
    }

    private fun extractMerchant(text: String, lines: List<String>, source: PaymentSource): String {
        for (pattern in labeledMerchantPatterns) {
            val candidate = pattern.find(text)?.groupValues?.getOrNull(1)?.trim()
            if (candidate != null && candidate.length >= 2 && !isSystemNoiseLine(candidate)) {
                return candidate
            }
        }

        for (line in lines) {
            if (isSystemNoiseLine(line) || line in noiseWords) continue
            if (line.length in 2..26) {
                val stripped = trailingAmountStripRegex.replace(line, "").trim()
                if (stripped.length >= 2) {
                    return stripped
                }
            }
        }

        return source.title
    }

    private fun isSystemNoiseLine(line: String): Boolean {
        if (line.contains("¥") || line.contains("交易单号") || line.contains("商户单号")) return true
        if (timeOnlyRegex.matches(line)) return true
        if (numberOnlyRegex.matches(line)) return true
        if (line.contains("5G") || line.contains("4G") || line.contains("100%")) return true
        return false
    }

    fun inferCategory(merchant: String, fullText: String = ""): ExpenseCategory {
        val hay = "$merchant $fullText".lowercase(Locale.ROOT)
        for ((category, keywords) in categoryRules) {
            if (keywords.any { hay.contains(it) }) {
                return category
            }
        }
        return ExpenseCategory.OTHER
    }

    // MARK: - Persistence Helpers (Merchant Memory & 5-Min Deduplication)

    fun makeDedupFingerprint(amount: Double, merchant: String, occurredAtMillis: Long): String {
        val bucket = (occurredAtMillis / 1000L) / 300L // 5-minute window
        val normMerchant = normalizeMerchant(merchant)
        return String.format(Locale.US, "%.2f|%s|%d", abs(amount), normMerchant, bucket)
    }

    fun normalizeMerchant(merchant: String): String =
        merchant.trim().lowercase(Locale.ROOT)

    suspend fun saveParsedExpense(
        parsed: ParsedExpense,
        expenseDao: ExpenseDao,
        skipDuplicateCheck: Boolean = false
    ): SaveExpenseOutcome {
        val fingerprint = makeDedupFingerprint(parsed.amount, parsed.merchant, parsed.occurredAt)

        if (!skipDuplicateCheck) {
            val existing = expenseDao.findByFingerprint(fingerprint)
            if (existing != null) {
                return SaveExpenseOutcome(record = existing, isDuplicate = true)
            }
        }

        val normMerchant = normalizeMerchant(parsed.merchant)
        var resolvedCategory = parsed.category
        if (!parsed.isIncome && normMerchant.isNotEmpty()) {
            val rule = expenseDao.findMerchantRule(normMerchant)
            if (rule != null) {
                resolvedCategory = rule.category
            }
        }

        val record = ExpenseRecordEntity(
            amount = abs(parsed.amount),
            isIncome = parsed.isIncome,
            merchant = parsed.merchant,
            categoryRaw = resolvedCategory.rawValue,
            sourceRaw = parsed.source.rawValue,
            occurredAt = parsed.occurredAt,
            dayKey = DayKeyFormatter.dayKey(parsed.occurredAt),
            note = parsed.note,
            rawSnippet = parsed.rawSnippet,
            dedupFingerprint = fingerprint
        )
        expenseDao.upsertExpense(record)
        return SaveExpenseOutcome(record = record, isDuplicate = false)
    }

    suspend fun rememberMerchantCategory(
        merchant: String,
        category: ExpenseCategory,
        expenseDao: ExpenseDao
    ) {
        val norm = normalizeMerchant(merchant)
        if (norm.isEmpty() || category == ExpenseCategory.INCOME) return
        val existing = expenseDao.findMerchantRule(norm)
        val rule = existing?.copy(
            categoryRaw = category.rawValue,
            updatedAt = System.currentTimeMillis()
        ) ?: MerchantCategoryRuleEntity(
            normalizedMerchant = norm,
            categoryRaw = category.rawValue
        )
        expenseDao.upsertMerchantRule(rule)
    }

    // MARK: - WeChat / Alipay CSV Bill Import

    fun decodeCsvBytes(bytes: ByteArray): String {
        val utf8Decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return runCatching {
            utf8Decoder.decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrElse {
            String(bytes, Charset.forName("GB18030"))
        }
    }

    fun parseBillCSV(content: String): List<ParsedExpense> {
        val results = mutableListOf<ParsedExpense>()
        val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
        val zone = ZoneId.systemDefault()

        for (line in content.lines()) {
            val cols = line.split(",").map { col ->
                col.trim { it == ' ' || it == '"' || it == '¥' || it == '￥' || it == '\t' || it == '\r' || it == '\uFEFF' }
            }
            if (cols.size < 6) continue

            val dateTime = runCatching { LocalDateTime.parse(cols[0], dateFmt) }.getOrNull() ?: continue
            val direction = cols.firstOrNull { it == "支出" || it == "收入" } ?: continue
            val isIncome = direction == "收入"
            val dirIdx = cols.indexOf(direction)
            if (dirIdx + 1 >= cols.size) continue

            val amount = cols[dirIdx + 1].replace("¥", "").replace("￥", "").toDoubleOrNull()
            if (amount == null || amount <= 0.0) continue

            val merchant = cols.getOrNull(2)?.takeIf { it.isNotEmpty() } ?: "账单交易"
            val note = cols.getOrNull(3).orEmpty()
            val category = if (isIncome) ExpenseCategory.INCOME else inferCategory(merchant, note)

            results.add(
                ParsedExpense(
                    amount = amount,
                    isIncome = isIncome,
                    merchant = merchant,
                    category = category,
                    source = PaymentSource.CSV_IMPORT,
                    occurredAt = dateTime.atZone(zone).toInstant().toEpochMilli(),
                    note = note,
                    rawSnippet = line.take(180)
                )
            )
        }
        return results
    }
}
