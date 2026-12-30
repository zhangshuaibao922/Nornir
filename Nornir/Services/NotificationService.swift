import Foundation
import SwiftData
import UserNotifications

final class NotificationService: NSObject, UNUserNotificationCenterDelegate, @unchecked Sendable {
    static let shared = NotificationService()

    static let expenseCategoryID = "NORNIR_AUTO_EXPENSE"
    static let undoExpenseActionID = "NORNIR_UNDO_EXPENSE"
    static let flipExpenseSignActionID = "NORNIR_FLIP_EXPENSE_SIGN"

    private override init() {
        super.init()
    }

    func registerCategoriesAndDelegate() {
        let center = UNUserNotificationCenter.current()
        center.delegate = self

        let flipAction = UNNotificationAction(
            identifier: Self.flipExpenseSignActionID,
            title: "切换收入/支出",
            options: []
        )
        let undoAction = UNNotificationAction(
            identifier: Self.undoExpenseActionID,
            title: "撤销这笔记录",
            options: [.destructive]
        )
        let category = UNNotificationCategory(
            identifier: Self.expenseCategoryID,
            actions: [flipAction, undoAction],
            intentIdentifiers: []
        )
        center.setNotificationCategories([category])
    }

    func requestPermissionIfNeeded() async {
        let center = UNUserNotificationCenter.current()
        let settings = await center.notificationSettings()
        guard settings.authorizationStatus == .notDetermined else { return }
        _ = try? await center.requestAuthorization(options: [.alert, .sound, .badge])
    }

    func notifyAutoLoggedExpense(
        id: UUID,
        merchant: String,
        amount: Double,
        isIncome: Bool = false,
        category: ExpenseCategory,
        isDuplicate: Bool
    ) async {
        let sign = isIncome ? "+" : "-"
        let content = UNMutableNotificationContent()
        if isDuplicate {
            content.title = "检测到重复账单，已跳过"
            content.body = "\(merchant) \(sign)¥\(String(format: "%.2f", amount))"
        } else {
            content.title = "已自动记账 · \(category.title)"
            content.body = "\(merchant)  \(sign)¥\(String(format: "%.2f", amount))"
            content.categoryIdentifier = Self.expenseCategoryID
            content.userInfo = ["expenseID": id.uuidString]
            content.sound = .default
        }

        let request = UNNotificationRequest(
            identifier: "nornir-expense-\(id.uuidString)",
            content: content,
            trigger: nil
        )
        try? await UNUserNotificationCenter.current().add(request)
    }

    // Show confirmation banner even while app is open
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions {
        [.banner, .sound]
    }

    // Handle one-tap "撤销这笔记录" or "切换收入/支出" directly from notification
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse
    ) async {
        let actionId = response.actionIdentifier
        guard (actionId == Self.undoExpenseActionID || actionId == Self.flipExpenseSignActionID),
              let idString = response.notification.request.content.userInfo["expenseID"] as? String,
              let uuid = UUID(uuidString: idString) else {
            return
        }
        await MainActor.run {
            let context = NornirModelContainer.shared.mainContext
            let descriptor = FetchDescriptor<ExpenseRecord>(predicate: #Predicate { $0.id == uuid })
            guard let record = try? context.fetch(descriptor).first else { return }
            if actionId == Self.undoExpenseActionID {
                context.delete(record)
            } else if actionId == Self.flipExpenseSignActionID {
                record.isIncome.toggle()
                record.category = record.isIncome
                    ? .income
                    : ExpenseParserService.inferCategory(merchant: record.merchant, fullText: record.rawSnippet)
            }
            try? context.save()
        }
    }
}
