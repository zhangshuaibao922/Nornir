package com.nornir.app.domain

import com.nornir.app.data.local.BodyMetricRecordEntity
import com.nornir.app.data.local.BodySex
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.round

data class BodyFatTier(
    val index: Int,
    val rangeLabel: String,
    val low: Double,
    val high: Double,
    val title: String,
    val subtitle: String,
    val visualTraits: String,
    val colorToken: String,
    val waistFullness: Float,
    val absDefinition: Float
) {
    val midpoint: Double
        get() = round(((low + high) / 2.0) * 10.0) / 10.0
}

data class BodyTrendPoint(
    val dayKey: String,
    val epochMillis: Long,
    val value: Double,
    val movingAverage: Double
)

/**
 * 1:1 Kotlin port of iOS BodyCompositionAdvisor (9-tier visual chart, US Navy formula, BMI, 7-day trend).
 */
object BodyCompositionAdvisor {
    val maleTiers: List<BodyFatTier> = listOf(
        BodyFatTier(0, "7%~10%", 7.0, 10.0, "腹肌线条清晰", "竞技 / 极低体脂", "六块腹肌分块锐利、皮下脂肪极薄、人鱼线与前锯肌清晰可见。", "teal", 0.05f, 1.0f),
        BodyFatTier(1, "10%~12%", 10.0, 12.0, "肌肉轮廓突出", "健美精干", "腹肌清晰、肌肉分离度好、腰腹紧致，常见于长期系统撸铁状态。", "mint", 0.14f, 0.86f),
        BodyFatTier(2, "13%~15%", 13.0, 15.0, "马甲线明显", "运动精实", "上腹线条明显、腹部平坦紧实、收紧核心即可清晰看见腹肌轮廓。", "mint", 0.24f, 0.68f),
        BodyFatTier(3, "16%~18%", 16.0, 18.0, "健康理想状态", "匀称健康", "腹部整体平整，放松时线条较柔和，发力时可见浅轮廓，日常最易维持。", "sky", 0.36f, 0.45f),
        BodyFatTier(4, "19%~21%", 19.0, 21.0, "健康，线条不明显", "标准大众体型", "腹肌轮廓被薄层脂肪覆盖，站姿无明显肚腩，整体健康但线条偏柔和。", "indigo", 0.48f, 0.24f),
        BodyFatTier(5, "22%~24%", 22.0, 24.0, "腰腹部轻度赘肉", "微胖临界", "肚脐周围与侧腰有轻度脂肪堆积，坐姿出现轻微褶皱，开始适合温和减脂。", "amber", 0.62f, 0.10f),
        BodyFatTier(6, "25%~27%", 25.0, 27.0, "穿衣服还能遮住", "中度偏高", "下腹明显微凸、腰线变模糊，穿宽松 T 恤不易看出，脱衣后腹部圆润。", "amber", 0.76f, 0.03f),
        BodyFatTier(7, "28%~35%", 28.0, 35.0, "腰腹部赘肉明显", "偏胖需关注", "腹部前凸明显、侧腰脂肪厚，建议配合热量缺口与力量 + 有氧稳步减脂。", "coral", 0.89f, 0.0f),
        BodyFatTier(8, "40%+", 36.0, 45.0, "健康风险很高", "腹型肥胖警戒", "腰腹与内脏脂肪负担显著偏高，建议循序渐进饮食控制与低冲击有氧起步。", "coral", 1.0f, 0.0f)
    )

    val femaleTiers: List<BodyFatTier> = listOf(
        BodyFatTier(0, "14%~16%", 14.0, 16.0, "竞赛级极低体脂", "肌肉分离极清晰", "腹肌块状与肩臂线条极为清晰，接近女性生理必需脂肪下限。", "teal", 0.06f, 0.96f),
        BodyFatTier(1, "17%~19%", 17.0, 19.0, "清晰川字马甲线", "高强度运动体型", "腹部平坦且川字马甲线清晰，四肢紧致修长，运动表现出色。", "mint", 0.16f, 0.82f),
        BodyFatTier(2, "20%~22%", 20.0, 22.0, "健康紧致理想", "紧致轻盈", "腰腹紧实平坦、隐约可见马甲线轮廓，兼具女性柔和曲线与健康活力。", "mint", 0.27f, 0.60f),
        BodyFatTier(3, "23%~25%", 23.0, 25.0, "标准健康状态", "最舒适健康区间", "腹部平整柔和、曲线自然匀称，生理节律与日常状态最容易维持。", "sky", 0.38f, 0.36f),
        BodyFatTier(4, "26%~28%", 26.0, 28.0, "匀称柔和体型", "健康略丰润", "腰腹有一层柔和皮下脂肪，整体比例协调健康，肌肉线条不突出。", "indigo", 0.50f, 0.18f),
        BodyFatTier(5, "29%~31%", 29.0, 31.0, "腰腹轻度赘肉", "轻微囤积", "下腹与侧腰触感偏软，坐姿可见小腹微褶，适合增加抗阻与日常步数。", "amber", 0.64f, 0.08f),
        BodyFatTier(6, "32%~35%", 32.0, 35.0, "穿衣服还能修饰", "中度偏高", "小腹圆润感较明显，腰臀过渡变缓，合身衣物可修饰轮廓。", "amber", 0.77f, 0.02f),
        BodyFatTier(7, "36%~40%", 36.0, 40.0, "腰腹脂肪较明显", "建议科学减脂", "腰腹部及上臂大腿脂肪堆积较多，建议规律力量训练 + 适度热量缺口。", "coral", 0.90f, 0.0f),
        BodyFatTier(8, "41%+", 41.0, 50.0, "健康风险偏高", "建议关注代谢健康", "体脂比例明显超标，建议温和饮食调整并结合快走、椭圆机等低冲击有氧。", "coral", 1.0f, 0.0f)
    )

    fun tiers(sex: BodySex): List<BodyFatTier> =
        if (sex == BodySex.MALE) maleTiers else femaleTiers

    fun matchedTier(percent: Double, sex: BodySex): BodyFatTier {
        val list = tiers(sex)
        if (percent <= 0.0) return list[3]
        list.firstOrNull { percent in it.low..it.high }?.let { return it }
        if (percent < list.first().low) return list.first()
        return list.minByOrNull { abs(it.midpoint - percent) } ?: list.last()
    }

    fun navyBodyFatPercent(
        sex: BodySex,
        heightCm: Double,
        neckCm: Double,
        waistCm: Double,
        hipCm: Double = 0.0
    ): Double? {
        if (heightCm !in 100.0..240.0 || neckCm !in 20.0..70.0 || waistCm !in 40.0..200.0) {
            return null
        }
        val raw = when (sex) {
            BodySex.MALE -> {
                val diff = waistCm - neckCm
                if (diff <= 5.0) return null
                val denom = 1.0324 - 0.19077 * log10(diff) + 0.15456 * log10(heightCm)
                if (denom <= 0.0) return null
                495.0 / denom - 450.0
            }
            BodySex.FEMALE -> {
                if (hipCm !in 50.0..220.0) return null
                val diff = waistCm + hipCm - neckCm
                if (diff <= 10.0) return null
                val denom = 1.29579 - 0.35004 * log10(diff) + 0.22100 * log10(heightCm)
                if (denom <= 0.0) return null
                495.0 / denom - 450.0
            }
        }
        if (!raw.isFinite()) return null
        val clamped = raw.coerceIn(4.0, 55.0)
        return round(clamped * 10.0) / 10.0
    }

    fun bmi(weightKg: Double, heightCm: Double): Double? {
        if (weightKg <= 0.0 || heightCm < 100.0) return null
        val h = heightCm / 100.0
        return round((weightKg / (h * h)) * 10.0) / 10.0
    }

    fun bmiStatusText(bmi: Double): String = when {
        bmi < 18.5 -> "偏瘦"
        bmi < 24.0 -> "正常"
        bmi < 28.0 -> "偏重"
        else -> "偏高"
    }

    fun buildTrendPoints(
        records: List<BodyMetricRecordEntity>,
        extractValue: (BodyMetricRecordEntity) -> Double?,
        windowDays: Int = 7
    ): List<BodyTrendPoint> {
        val latestByDay = mutableMapOf<String, Pair<Long, Double>>()
        for (record in records) {
            val value = extractValue(record) ?: continue
            if (value <= 0.0) continue
            val existing = latestByDay[record.dayKey]
            if (existing == null || record.recordedAt > existing.first) {
                latestByDay[record.dayKey] = record.recordedAt to value
            }
        }
        val sorted = latestByDay.entries
            .map { Triple(it.key, it.value.first, it.value.second) }
            .sortedBy { it.first }

        val windowMillis = windowDays.coerceAtLeast(1) * 86_400_000L
        return sorted.mapIndexed { idx, entry ->
            val cutoff = entry.second - windowMillis
            val slice = sorted.subList(0, idx + 1).filter { it.second >= cutoff }
            val avg = if (slice.isEmpty()) entry.third else slice.sumOf { it.third } / slice.size
            BodyTrendPoint(
                dayKey = entry.first,
                epochMillis = entry.second,
                value = entry.third,
                movingAverage = round(avg * 100.0) / 100.0
            )
        }
    }
}
