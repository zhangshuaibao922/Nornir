import Foundation
import HealthKit

enum HealthKitAuthorizationResult: Equatable, Sendable {
    case authorized
    case deniedInHealthApp
    case missingEntitlement
    case unavailable
    case failed(String)

    var statusNote: String {
        switch self {
        case .authorized:
            return "已连接 Apple 健康：餐食热量、三大营养素及体重体脂将自动写入。"
        case .deniedInHealthApp:
            return "未开启写入开关：请打开 iPhone「健康 App → 右上角头像 → App → Nornir」，允许写入营养与身体数据。"
        case .missingEntitlement:
            return "当前安装包未包含 HealthKit 签名权限（需开启 HealthKit Capability 并使用支持的开发者证书重新安装）。"
        case .unavailable:
            return "当前设备不支持 Apple 健康。"
        case .failed(let message):
            return "Apple 健康授权失败：\(message)"
        }
    }
}

@MainActor
final class HealthKitSyncService {
    static let shared = HealthKitSyncService()
    private let store = HKHealthStore()

    private init() {}

    var isAvailable: Bool {
        HKHealthStore.isHealthDataAvailable()
    }

    private var writeTypes: Set<HKSampleType> {
        [
            HKQuantityType(.dietaryEnergyConsumed),
            HKQuantityType(.dietaryProtein),
            HKQuantityType(.dietaryCarbohydrates),
            HKQuantityType(.dietaryFatTotal),
            HKQuantityType(.bodyMass),
            HKQuantityType(.bodyFatPercentage)
        ]
    }

    func hasAnyWriteAuthorization() -> Bool {
        guard isAvailable else { return false }
        return writeTypes.contains { store.authorizationStatus(for: $0) == .sharingAuthorized }
    }

    func requestAuthorizationWithDetail() async -> HealthKitAuthorizationResult {
        guard isAvailable else {
            NornirLogStore.shared.warn(.sync, "HealthKit 不可用（设备不支持）")
            return .unavailable
        }

        let types = writeTypes
        do {
            try await store.requestAuthorization(toShare: types, read: [])
        } catch {
            let nsErr = error as NSError
            let desc = error.localizedDescription
            NornirLogStore.shared.error(.sync, "HealthKit 授权异常 domain=\(nsErr.domain) code=\(nsErr.code) msg=\(desc)")
            if desc.localizedCaseInsensitiveContains("entitlement")
                || nsErr.code == HKError.Code.errorInvalidArgument.rawValue
                || nsErr.code == 4 {
                return .missingEntitlement
            }
            return .failed(desc)
        }

        // Apple HealthKit returns normally even when the user taps "Don't Allow"; verify real write status.
        if types.contains(where: { store.authorizationStatus(for: $0) == .sharingAuthorized }) {
            NornirLogStore.shared.info(.sync, "HealthKit 写入权限已授权")
            return .authorized
        }

        NornirLogStore.shared.warn(.sync, "HealthKit 弹窗完成后未获得写入权限（用户拒绝或系统设置关闭）")
        return .deniedInHealthApp
    }

    func requestAuthorization() async -> Bool {
        await requestAuthorizationWithDetail() == .authorized
    }

    func syncMeal(_ meal: MealRecord) async -> Bool {
        guard isAvailable, AIConfigStore.shared.syncHealthKit else { return false }
        guard meal.effectiveCalories > 0 else { return false }

        if !hasAnyWriteAuthorization() {
            let authorized = await requestAuthorization()
            guard authorized else { return false }
        }

        let date = meal.occurredAt
        var samples: [HKQuantitySample] = []

        func appendIfAuthorized(_ type: HKQuantityType, quantity: HKQuantity) {
            guard store.authorizationStatus(for: type) == .sharingAuthorized else { return }
            samples.append(HKQuantitySample(type: type, quantity: quantity, start: date, end: date))
        }

        appendIfAuthorized(
            HKQuantityType(.dietaryEnergyConsumed),
            quantity: HKQuantity(unit: .kilocalorie(), doubleValue: meal.effectiveCalories)
        )
        if meal.effectiveProtein > 0 {
            appendIfAuthorized(
                HKQuantityType(.dietaryProtein),
                quantity: HKQuantity(unit: .gram(), doubleValue: meal.effectiveProtein)
            )
        }
        if meal.effectiveCarbs > 0 {
            appendIfAuthorized(
                HKQuantityType(.dietaryCarbohydrates),
                quantity: HKQuantity(unit: .gram(), doubleValue: meal.effectiveCarbs)
            )
        }
        if meal.effectiveFat > 0 {
            appendIfAuthorized(
                HKQuantityType(.dietaryFatTotal),
                quantity: HKQuantity(unit: .gram(), doubleValue: meal.effectiveFat)
            )
        }

        guard !samples.isEmpty else { return false }

        do {
            try await store.save(samples)
            NornirLogStore.shared.info(.sync, "已写入 Apple 健康餐食 \(meal.title) (\(Int(meal.effectiveCalories)) kcal)")
            return true
        } catch {
            NornirLogStore.shared.error(.sync, "写入 Apple 健康餐食失败：\(error.localizedDescription)")
            return false
        }
    }

    func syncBodyMetric(_ record: BodyMetricRecord) async -> Bool {
        guard isAvailable, AIConfigStore.shared.syncHealthKit else { return false }
        guard record.weightKg > 0 || record.bodyFatPercent > 0 else { return false }

        if !hasAnyWriteAuthorization() {
            let authorized = await requestAuthorization()
            guard authorized else { return false }
        }

        let date = record.recordedAt
        var samples: [HKQuantitySample] = []

        if record.weightKg > 0 {
            let type = HKQuantityType(.bodyMass)
            if store.authorizationStatus(for: type) == .sharingAuthorized {
                samples.append(HKQuantitySample(
                    type: type,
                    quantity: HKQuantity(unit: .gramUnit(with: .kilo), doubleValue: record.weightKg),
                    start: date,
                    end: date
                ))
            }
        }
        if record.bodyFatPercent > 0 {
            let type = HKQuantityType(.bodyFatPercentage)
            if store.authorizationStatus(for: type) == .sharingAuthorized {
                samples.append(HKQuantitySample(
                    type: type,
                    quantity: HKQuantity(unit: .percent(), doubleValue: record.bodyFatPercent / 100.0),
                    start: date,
                    end: date
                ))
            }
        }
        guard !samples.isEmpty else { return false }

        do {
            try await store.save(samples)
            NornirLogStore.shared.info(.sync, "已写入 Apple 健康身体数据 weight=\(record.weightKg) bf=\(record.bodyFatPercent)")
            return true
        } catch {
            NornirLogStore.shared.error(.sync, "写入 Apple 健康身体数据失败：\(error.localizedDescription)")
            return false
        }
    }
}
