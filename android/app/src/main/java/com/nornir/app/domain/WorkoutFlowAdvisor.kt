package com.nornir.app.domain

import com.nornir.app.data.local.WorkoutPhase
import com.nornir.app.data.local.WorkoutSetLogEntity

/**
 * Pure domain helper mirroring iOS WorkoutFlowAdvisor:
 * - Suggests the natural next workout phase along Warm-up -> Strength -> Cardio -> Stretch
 * - Recommends post-workout stretching items based on trained muscle groups & cardio
 */
object WorkoutFlowAdvisor {
    val warmupQuickCardioKeys: List<String> = listOf(
        "eq-treadmill",
        "eq-elliptical",
        "eq-rowing-erg",
        "eq-spin-bike"
    )

    fun suggestedNextPhase(dayLogs: List<WorkoutSetLogEntity>): WorkoutPhase {
        if (dayLogs.isEmpty()) return WorkoutPhase.WARMUP
        val ordered = dayLogs.sortedBy { it.performedAt }
        val phasesPresent = ordered.map { it.phase }.toSet()

        if (phasesPresent == setOf(WorkoutPhase.WARMUP)) {
            return WorkoutPhase.STRENGTH
        }
        if (WorkoutPhase.STRETCH in phasesPresent) {
            return WorkoutPhase.STRETCH
        }
        if (ordered.lastOrNull()?.phase == WorkoutPhase.CARDIO) {
            return WorkoutPhase.STRETCH
        }
        return WorkoutPhase.STRENGTH
    }

    fun recommendedStretchKeys(dayLogs: List<WorkoutSetLogEntity>): List<String> {
        val result = mutableListOf<String>()
        val seen = mutableSetOf<String>()

        fun appendUnique(key: String) {
            if (seen.add(key)) result.add(key)
        }

        for (log in dayLogs) {
            if (log.phase != WorkoutPhase.STRENGTH && log.phase != WorkoutPhase.CARDIO) continue
            when (log.categoryKeySnapshot) {
                "cat-chest" -> {
                    appendUnique("eq-stretch-chest")
                    appendUnique("eq-stretch-shoulder")
                }
                "cat-back" -> {
                    appendUnique("eq-stretch-back")
                    appendUnique("eq-stretch-shoulder")
                }
                "cat-legs" -> {
                    appendUnique("eq-stretch-legs")
                    appendUnique("eq-stretch-hips")
                    appendUnique("eq-stretch-calves")
                    appendUnique("eq-stretch-foam-roller")
                }
                "cat-shoulders" -> {
                    appendUnique("eq-stretch-shoulder")
                }
                "cat-arms" -> {
                    appendUnique("eq-stretch-arms")
                    appendUnique("eq-stretch-chest")
                }
                "cat-core" -> {
                    appendUnique("eq-stretch-core")
                    appendUnique("eq-stretch-back")
                }
                "cat-cardio" -> {
                    appendUnique("eq-stretch-legs")
                    appendUnique("eq-stretch-calves")
                    appendUnique("eq-stretch-hips")
                    appendUnique("eq-stretch-foam-roller")
                }
            }
        }

        if (result.isEmpty() && dayLogs.any { it.phase == WorkoutPhase.CARDIO }) {
            appendUnique("eq-stretch-legs")
            appendUnique("eq-stretch-calves")
            appendUnique("eq-stretch-hips")
        }

        return result
    }
}
