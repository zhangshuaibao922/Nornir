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

    private val bankHardNonDebitMarkers = listOf(
        "消费退款", "消费退货", "消费撤销", "消费返现",
        "退款", "退货", "退回", "撤销", "冲正", "返现",
        "收入", "转入", "存入", "收款", "来账", "汇入",
        "工资", "代发", "结息", "分红", "还款",
        "余额增加", "额度增加", "增加至",
        "获赠", "验证码", "动态码", "校验码", "应还款", "账单已出"
    )

    private val bankDebitMarkers = listOf(
        "支出", "支取", "扣款", "扣费", "消费", "付款", "支付",
        "转出", "取款", "取现", "代扣", "扣划", "扣除",
        "划扣", "刷卡", "缴费", "出账", "购买", "paid", "spent", "charged", "purchase"
    )

    // Strict 5-gate financial SMS markers (supports BOTH 扣款 - and 加款 + while blocking chats/OTPs/ads/repayments)
    private val smsHardRejectMarkers = listOf(
        // OTP / security verification
        "验证码", "动态码", "校验码", "动态密码", "短信口令", "支付密码", "授权码", "切勿泄露", "请勿告知", "支付验证",
        // Failed / upcoming (not executed)
        "扣款失败", "支付失败", "交易失败", "付款失败", "转账失败", "余额不足", "未能扣款", "即将扣款", "预约扣款",
        // Bill statements / internal credit-card repayments / credit limit changes / loans
        "账单已出", "本期账单", "电子账单", "应还款", "最低还款", "最后还款日", "还款提醒", "到期还款",
        "信用卡还款", "自动还款", "已还清", "还款人民币", "还款金额", "还款成功",
        "提额", "临时额度", "固定额度", "可用额度增加", "额度调整", "授信额度", "备用金", "贷款额度", "可借额度", "年化利率", "分期申请",
        // Ads / promos / express / telecom
        "退订回", "回复td", "回复t", "回复n", "回复r", "拒收回", "点击申请", "立即申请", "点击领取", "立即领取",
        "最高可享", "最高返现", "满减", "立减金", "优惠券", "大促", "抢购",
        "取件码", "快递", "快件", "驿站", "流量", "话费余额", "通话分钟"
    )

    private val bankSenderKeywords = listOf(
        "银行", "銀行", "招行", "工行", "建行", "农行", "中行", "交行", "邮储", "中信", "浦发",
        "民生", "光大", "平安", "兴业", "广发", "华夏", "浙商", "渤海", "微众", "网商",
        "银联", "云闪付", "农商行", "信用社", "储蓄卡", "信用卡", "借记卡", "贷记卡",
        "bank", "visa", "mastercard", "amex", "chase", "hsbc", "citi", "カード", "クレジット"
    )

    private val bankAccountStructureMarkers = listOf(
        "尾号", "尾號", "账户", "帳戶", "账号", "卡号", "储蓄卡", "信用卡", "借记卡", "贷记卡",
        "活期", "一卡通", "银行卡", "本行", "他行",
        "ending in", "card", "acct", "account", "カード", "口座"
    )

    private val bankShortcodeRegex = Regex("""^(?:1069\d{4,}|95[1356]\d{2,3})$""")
    private val maskedAccountRegex = Regex("""(?:\*{2,}\d{4}|您\d{4}|卡\d{4}|账户\d{4})""")
    private val bankHeaderBracketRegex = Regex("""[【\[]([^】\]]{2,16})[】\]]""")
    private val parenMerchantRegex = Regex("""(?:支出|消费|扣款|付款|支付|转入|转出|入账|来账)\s*[（(]([^）)\n]{2,26})[）)]""")

    private val smsCurrencyAmountPatterns = listOf(
        Regex("""(?:人民币|RMB|CNY|USD|HKD|TWD|JPY|EUR|GBP|NT\$|HK\$)\s*([-+])?\s*[¥￥$€£]?\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)\s*(?:元|円)?""", RegexOption.IGNORE_CASE),
        Regex("""([-+])?\s*(?:HK\$|NT\$|[¥￥$€£])\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)"""),
        Regex("""([-+])?\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)\s*(?:元|円)""")
    )

    private val smsRefundCreditMarkers = listOf(
        "消费退款", "消费退货", "消费撤销", "消费返现",
        "退款", "退货", "退回", "冲正", "撤销"
    )

    private val smsStrongCreditMarkers = listOf(
        "工资", "代发", "薪资", "奖金", "报销", "收入", "转入", "存入",
        "他行来账", "来账", "收款", "收到转账", "结息", "分红", "股息", "返现",
        "提现到账", "汇入", "加款", "余额增加"
    )

    private val smsWeakCreditMarkers = listOf("入账", "到账", "增加")

    private val smsStrictDebitMarkers = listOf(
        "支出", "支取", "扣款", "扣费", "消费", "消費", "付款", "支付",
        "转出", "轉出", "取款", "取现", "代扣", "扣划", "扣除", "划扣",
        "刷卡", "缴费", "出账", "引き落とし", "ご利用", "お支払い", "決済",
        "charged", "spent", "debited", "purchase", "payment", "paid"
    )

    private val balanceClauseRegex = Regex(
        """(?:当前|活期|账户|卡内|可用|交易后|账面|最新|剩余)?(?:余额|额度)\s*(?:为|增至|增加至|变更为|[:：])?\s*(?:人民币|RMB|CNY|¥|￥)?\s*[-+]?[0-9,]+(?:\.[0-9]{1,2})?\s*元?"""
    )

    private val heroSignedAmountPatterns = listOf(
        Regex("""^([-+])\s*[¥$]\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)$"""),
        Regex("""^([-+])\s*([0-9]{1,7}(?:,[0-9]{3})*\.[0-9]{2})$""")
    )

    private val amountPatterns = listOf(
        Regex("""([-+])?\s*[¥$]\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE),
        Regex("""(?:实付款|实付|付款金额|支付金额|扣款金额|扣费金额|交易金额|消费金额|支出金额|人民币|RMB|CNY|USD|金额|合计|消费|支出|扣款|扣费|代扣|付款|花了|花费|paid|spent|charged)\s*[:：]?\s*([-+])?\s*[¥$]?\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE),
        Regex("""([-+])?\s*([0-9]{1,6}(?:\.[0-9]{1,2})?)\s*(?:元|块|RMB|CNY)""", RegexOption.IGNORE_CASE),
        Regex("""^([-+])?\s*([0-9]{1,6}\.[0-9]{2})$""", setOf(RegexOption.MULTILINE))
    )

    private val uiNoisePhrases = listOf(
        "申请退款", "发起退款", "极速退款", "退款说明", "退款规则", "退款进度", "退款记录", "退款政策",
        "售后/退款", "退换/售后", "联系商户退款", "可申请退款", "联系客服退款", "无理由退货", "7天无理由退货",
        "支持退换", "笔笔返现", "消费金", "立减金", "优惠券", "微信支付有优惠",
        "金币", "蚂蚁积分", "积分", "能量", "芝麻粒", "零钱通", "余额宝", "昨日收益",
        "收款方", "收款商户", "收款人", "商户收款"
    )

    private val completedRefundMarkers = listOf(
        "消费退款", "消费退货", "消费撤销", "消费返现",
        "已全额退款", "已部分退款", "退款成功", "退款到账", "退款已到账",
        "已退回", "退回零钱", "退回银行卡", "退回账户", "退回原支付方式",
        "已撤销", "冲正"
    )

    private val strongExpenseMarkers = listOf(
        "支付成功", "付款成功", "扣款成功", "扣费成功", "扣费凭证", "扣款通知",
        "自动扣款", "免密支付", "快捷支付", "刷卡消费", "消费支出",
        "付款金额", "支付金额", "实付", "实付款", "扣款金额", "扣费金额",
        "付款方式", "支付方式", "扣款", "扣费", "代扣", "扣划", "划扣", "扣除",
        "支出", "消费", "转出", "取款", "取现", "缴费", "花了", "买了", "付了", "付款"
    )

    private val incomeMarkers = listOf(
        "收款成功", "收款到账", "已收款", "已存入零钱", "收到转账", "转账收款",
        "二维码收款", "红包收款", "收到红包", "工资", "代发",
        "收入", "入账", "转入", "存入", "到账", "结息", "分红", "返现", "报销",
        "退回", "退款", "增加"
    )

    private val primaryAmountLabels = listOf(
        "实付", "付款金额", "支付金额", "扣款金额", "扣费金额", "交易金额", "消费金额", "支出金额"
    )

    private val nonTransactionLineMarkers = listOf(
        "余额", "额度", "优惠", "立减", "红包", "满", "折扣", "省", "返现", "金币", "积分", "能量", "芝麻粒", "收益"
    )

    private val trailingNumberRegex = Regex("""([0-9]{1,5}(?:\.[0-9]{1,2})?)""")

    private val labeledMerchantPatterns = listOf(
        Regex("""(?:收款方|商户全称|商户名称|商品说明|交易对方|商家)\s*[:：]?\s*([^\n,，。]{2,32})"""),
        Regex("""向\s*([^\n,，。支付付款]{2,24})\s*(?:付款|支付)"""),
        Regex("""在\s*([^\n,，。消费支出扣款在]{2,24}?)\s*(?:消费|支出|扣款)"""),
        Regex("""于\s*([^\n,，。消费支出扣款在\d年月日时分:：]{2,24}?)\s*(?:消费|支出|扣款)"""),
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

    /**
     * Payment screenshot pipeline (WeChat Pay / Alipay / Google Wallet / Receipts):
     * Prefers user-configured BYOK Vision + OCR AI when configured and consented for maximum accuracy
     * on merchant names & deduction vs. refund signs, and always falls back to offline OCR + deterministic rules.
     */
    suspend fun parsePaymentScreenshot(
        imageBytes: ByteArray?,
        ocrText: String,
        aiConfig: AIConfigurationSnapshot? = null,
        allowRemoteAI: Boolean = true
    ): ParsedExpense? {
        if (allowRemoteAI && aiConfig != null && aiConfig.isConfigured && imageBytes != null && imageBytes.isNotEmpty()) {
            val aiParsed = runCatching {
                AIVisionClient.extractExpenseFromScreenshot(imageBytes, ocrText, aiConfig)
            }.getOrNull()
            if (aiParsed != null && aiParsed.amount > 0.0) {
                return aiParsed
            }
        }
        val trimmed = ocrText.trim()
        if (trimmed.isEmpty()) return null
        return parseIntelligently(
            rawText = trimmed,
            hintSource = null,
            aiConfig = aiConfig,
            allowRemoteAIFallback = allowRemoteAI
        )
    }

    // MARK: - Bank Debit-Only SMS & Notification Pipeline

    fun isNonDebitBankSMS(rawText: String): Boolean {
        val text = rawText.trim()
        if (text.isEmpty()) return true
        val lower = text.lowercase(Locale.ROOT)
        if (smsHardRejectMarkers.any { lower.contains(it.lowercase(Locale.ROOT)) }) return true
        if (bankHardNonDebitMarkers.any { text.contains(it) }) return true
        return bankDebitMarkers.none { lower.contains(it.lowercase(Locale.ROOT)) }
    }

    /**
     * Strict 5-gate financial SMS parser supporting BOTH outgoing deductions (扣款 -)
     * and incoming bank credits/refunds/salary (加款 +).
     * Never matches chat messages, personal SMS, OTPs, credit-card repayments, ads, or bare numbers.
     */
    fun parseBankTransactionSMS(
        rawText: String,
        senderTitle: String = ""
    ): ParsedExpense? {
        val body = rawText
            .replace("￥", "¥")
            .replace("，", ",")
            .replace("－", "-")
            .replace("−", "-")
            .replace("＋", "+")
            .trim()
        val header = senderTitle.trim()
        if (body.isEmpty()) return null

        val combined = if (header.isNotEmpty()) "$header\n$body" else body
        val lowerCombined = combined.lowercase(Locale.ROOT)

        // Gate 1: Hard rejection of OTPs, failed debits, repayments, bill statements, limit changes, ads, express, telecom
        if (smsHardRejectMarkers.any { lowerCombined.contains(it) }) return null
        val hasCurrencyUnit = combined.contains("元") || combined.contains("¥") ||
            combined.contains("人民币") || lowerCombined.contains("rmb") || lowerCombined.contains("cny")
        if (combined.contains("积分") && !hasCurrencyUnit) return null

        // Gate 2: Require verified bank/financial sender + card/account transaction structure
        val hasBankIdentity = bankSenderKeywords.any { lowerCombined.contains(it) } ||
            bankShortcodeRegex.matches(header.replace(" ", "").replace("-", ""))
        val lowerBody = body.lowercase(Locale.ROOT)
        val hasAccountStructure = bankAccountStructureMarkers.any { lowerBody.contains(it) } ||
            maskedAccountRegex.containsMatchIn(body)
        if (!hasBankIdentity || !hasAccountStructure) return null

        // Gate 3: Strip balance/limit clauses and require an EXPLICIT currency amount (never bare numbers like "80")
        val sanitized = stripBalanceClauses(body).trim()
        val extracted = extractStrictSmsCurrencyAmount(sanitized) ?: return null
        val (amount, explicitSign) = extracted
        if (amount <= 0.0 || amount >= 10_000_000.0) return null

        // Gate 4: Strict direction classification (扣款 - vs 加款 +); reject if no financial action verb exists.
        // Strip parenthetical counterparty/memo and brand noun "支付宝" before checking action verbs so
        // "转入(支付宝提现)" is not misclassified by the substring "支付".
        val actionText = sanitized
            .replace(Regex("""[（(][^）)\n]{1,36}[）)]"""), " ")
            .replace("支付宝", " ")
        val lowerAction = actionText.lowercase(Locale.ROOT)
        val isRefund = smsRefundCreditMarkers.any { sanitized.lowercase(Locale.ROOT).contains(it) }
        val hasStrongCredit = smsStrongCreditMarkers.any { lowerAction.contains(it) }
        val hasWeakCredit = smsWeakCreditMarkers.any { lowerAction.contains(it) }
        val hasDebit = smsStrictDebitMarkers.any { lowerAction.contains(it) }

        val isIncome: Boolean = when {
            isRefund -> true
            explicitSign < 0 -> false
            explicitSign > 0 -> true
            hasStrongCredit && !hasDebit -> true
            hasDebit -> false
            hasStrongCredit || hasWeakCredit -> true
            else -> return null
        }

        // Gate 5: Clean bank/merchant extraction
        val merchant = extractBankSmsMerchant(sanitized, header, isIncome, isRefund)
        val category = if (isIncome) ExpenseCategory.INCOME else inferCategory(merchant, sanitized)

        return ParsedExpense(
            amount = amount,
            isIncome = isIncome,
            merchant = merchant,
            category = category,
            source = PaymentSource.BANK_SMS,
            occurredAt = System.currentTimeMillis(),
            note = if (isRefund) "银行退款" else "",
            rawSnippet = body.take(240)
        )
    }

    private fun extractStrictSmsCurrencyAmount(text: String): Pair<Double, Int>? {
        for (pattern in smsCurrencyAmountPatterns) {
            for (match in pattern.findAll(text)) {
                val sign = parseSign(match.groupValues.getOrNull(1))
                val rawNum = match.groupValues.getOrNull(2)?.replace(",", "") ?: continue
                val value = rawNum.toDoubleOrNull()
                if (value != null && value > 0.0 && value < 10_000_000.0) {
                    return value to sign
                }
            }
        }
        return null
    }

    private fun extractBankSmsMerchant(sanitizedBody: String, senderTitle: String, isIncome: Boolean, isRefund: Boolean): String {
        val bankName = bankHeaderBracketRegex.find(sanitizedBody)?.groupValues?.getOrNull(1)?.trim()
            ?: bankSenderKeywords.firstOrNull { senderTitle.contains(it) }?.let { senderTitle.trim() }

        // Check explicit merchant phrases: "在瑞幸咖啡消费", "支出(财付通-美团)", "转入(支付宝提现)"
        for (pattern in labeledMerchantPatterns) {
            val candidate = pattern.find(sanitizedBody)?.groupValues?.getOrNull(1)?.trim()
            if (candidate != null && candidate.length >= 2 && !isSystemNoiseLine(candidate)) {
                return candidate
            }
        }
        parenMerchantRegex.find(sanitizedBody)?.groupValues?.getOrNull(1)?.trim()?.let { inner ->
            if (inner.length >= 2 && !isSystemNoiseLine(inner)) {
                return inner
            }
        }

        if (isRefund) {
            return if (!bankName.isNullOrBlank()) "${bankName}退款" else "银行退款"
        }
        if (isIncome) {
            val tag = when {
                sanitizedBody.contains("工资") || sanitizedBody.contains("代发") || sanitizedBody.contains("薪资") -> "工资入账"
                sanitizedBody.contains("报销") -> "报销入账"
                sanitizedBody.contains("结息") -> "结息入账"
                sanitizedBody.contains("分红") -> "分红入账"
                sanitizedBody.contains("转入") || sanitizedBody.contains("来账") -> "转账入账"
                sanitizedBody.contains("存入") -> "现金存入"
                else -> "银行入账"
            }
            return if (!bankName.isNullOrBlank() && !tag.startsWith("银行")) "$bankName · $tag" else tag
        }

        return if (!bankName.isNullOrBlank()) "${bankName}扣款" else "银行扣款"
    }

    suspend fun parseBankDebitSMS(
        rawText: String,
        aiConfig: AIConfigurationSnapshot? = null,
        allowRemoteAIFallback: Boolean = true
    ): ParsedExpense? {
        if (isNonDebitBankSMS(rawText)) return null
        parseBankTransactionSMS(rawText)?.let { parsed ->
            return if (!parsed.isIncome && parsed.amount > 0.0) parsed else null
        }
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
     * Strict notification parser: ONLY parses verified bank/financial SMS or bank app transaction notifications
     * (supporting both 扣款 - and 加款 +). Permanently rejects chat apps (WeChat/QQ/etc.), personal SMS,
     * OTPs, credit-card repayments, credit-limit changes, promos, and bare numbers.
     */
    fun parsePaymentNotification(
        packageName: String,
        title: String,
        body: String
    ): ParsedExpense? {
        if (packageName in com.nornir.app.data.prefs.ConfigStore.BLOCKED_CHAT_PACKAGES) return null
        val cleanTitle = title.trim()
        val cleanBody = body.trim()
        if (cleanBody.isEmpty()) return null
        return parseBankTransactionSMS(rawText = cleanBody, senderTitle = cleanTitle)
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
        val extracted = extractAmountWithSign(normalized, lines) ?: return null
        val (amount, explicitSign) = extracted
        if (amount <= 0.0) return null

        val isIncome = detectIsIncome(normalized, explicitSign)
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

    private fun sanitizePaymentPageNoise(text: String): String {
        var cleaned = text
        for (phrase in uiNoisePhrases) {
            cleaned = cleaned.replace(phrase, " ")
        }
        return cleaned
    }

    private fun detectIsIncome(text: String, explicitSign: Int = 0): Boolean {
        val cleaned = sanitizePaymentPageNoise(text)
        if (completedRefundMarkers.any { cleaned.contains(it) }) return true
        if (explicitSign < 0) return false
        if (explicitSign > 0) return true
        if (strongExpenseMarkers.any { cleaned.contains(it) }) return false
        if (incomeMarkers.any { cleaned.contains(it) }) return true
        return false
    }

    private fun isNonTransactionAmountLine(line: String): Boolean {
        if (primaryAmountLabels.any { line.contains(it) }) return false
        return nonTransactionLineMarkers.any { line.contains(it) }
    }

    private fun parseSign(token: String?): Int = when (token?.trim()) {
        "-", "－", "−" -> -1
        "+", "＋" -> 1
        else -> 0
    }

    private fun extractAmountWithSign(text: String, lines: List<String>): Pair<Double, Int>? {
        val normText = text.replace("－", "-").replace("−", "-").replace("＋", "+")
        val normLines = lines.map { it.replace("－", "-").replace("−", "-").replace("＋", "+") }

        // Priority 1: Standalone hero signed line (e.g. "-¥27.50", "-27.50", "+¥500.00")
        for (line in normLines) {
            if (isNonTransactionAmountLine(line)) continue
            for (pattern in heroSignedAmountPatterns) {
                val match = pattern.find(line) ?: continue
                val sign = parseSign(match.groupValues.getOrNull(1))
                val value = match.groupValues.getOrNull(2)?.replace(",", "")?.toDoubleOrNull()
                if (value != null && value > 0.0 && value < 1_000_000.0) {
                    return value to sign
                }
            }
        }

        val textNoBalance = stripBalanceClauses(normText)
        val nonPromoText = stripBalanceClauses(normLines.filterNot { isNonTransactionAmountLine(it) }.joinToString("\n"))
        val candidates = listOf(nonPromoText, textNoBalance).filter { it.isNotBlank() }

        // Priority 2: Explicit currency symbol or labeled amount
        for (candidate in candidates) {
            for (pattern in amountPatterns) {
                for (match in pattern.findAll(candidate)) {
                    val sign = parseSign(match.groupValues.getOrNull(1))
                    val rawNum = match.groupValues.getOrNull(2)?.replace(",", "") ?: continue
                    val value = rawNum.toDoubleOrNull()
                    if (value != null && value > 0.0 && value < 1_000_000.0) {
                        return value to sign
                    }
                }
            }
        }

        // Priority 3: Standalone decimal line (e.g. "-38.50" or "25.00")
        for (line in normLines) {
            if (isNonTransactionAmountLine(line)) continue
            val sign = when {
                line.startsWith("-") -> -1
                line.startsWith("+") -> 1
                else -> 0
            }
            val cleaned = line.replace(",", "").replace("-", "").replace("+", "").trim()
            val value = cleaned.toDoubleOrNull()
            if (value != null && value > 0.0 && value < 500_000.0 && cleaned.contains(".")) {
                return value to sign
            }
        }

        // Priority 4: Natural voice phrase trailing number (e.g. "咖啡 19.9" or "打车28")
        val lastMatch = trailingNumberRegex.findAll(textNoBalance).lastOrNull()
        val lastVal = lastMatch?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        if (lastVal != null && lastVal > 0.0 && lastVal < 100_000.0) {
            return lastVal to 0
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
