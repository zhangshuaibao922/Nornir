import AppIntents
import PhotosUI
import SwiftData
import SwiftUI
import UIKit
import UserNotifications

// MARK: - Signed .shortcut One-Tap Importer (Zero Manual Action Building!)

@MainActor
private final class SignedShortcutImporter: NSObject, UIDocumentInteractionControllerDelegate {
    static let shared = SignedShortcutImporter()

    private var activeController: UIDocumentInteractionController?

    /// Copies the Apple-signed `.shortcut` from app bundle into a clean temp file named `<displayName>.shortcut`
    /// and presents iOS's native Open-In / Share flow directly targeting Apple Shortcuts.
    func importBundledShortcut(resourceName: String, displayName: String) -> String? {
        guard let bundledURL = Bundle.main.url(forResource: resourceName, withExtension: "shortcut") else {
            NornirLogStore.shared.error(.shortcut, "未找到内置快捷指令文件：\(resourceName).shortcut")
            return "未找到内置快捷指令文件，请重新安装应用后重试。"
        }

        let fm = FileManager.default
        let tempDir = URL(fileURLWithPath: NSTemporaryDirectory(), isDirectory: true)
            .appendingPathComponent("NornirShortcuts", isDirectory: true)
        try? fm.createDirectory(at: tempDir, withIntermediateDirectories: true)

        // Prune previous temp copies so tmp stays strictly bounded
        if let existing = try? fm.contentsOfDirectory(at: tempDir, includingPropertiesForKeys: nil) {
            for file in existing { try? fm.removeItem(at: file) }
        }

        let exportURL = tempDir.appendingPathComponent("\(displayName).shortcut")
        do {
            try fm.copyItem(at: bundledURL, to: exportURL)
        } catch {
            NornirLogStore.shared.error(.shortcut, "准备快捷指令导入文件失败：\(error.localizedDescription)")
            return "准备快捷指令文件失败：\(error.localizedDescription)"
        }

        guard let topVC = Self.topMostViewController() else {
            NornirLogStore.shared.warn(.shortcut, "未找到当前顶层视图控制器，无法弹出导入菜单")
            return "无法弹出系统导入菜单，请稍后重试。"
        }

        NornirLogStore.shared.info(.shortcut, "触发一键导入已签名快捷指令：\(displayName).shortcut")

        let docController = UIDocumentInteractionController(url: exportURL)
        docController.uti = "com.apple.shortcuts.shortcut"
        docController.name = displayName
        docController.delegate = self
        self.activeController = docController

        let anchorRect = CGRect(
            x: topVC.view.bounds.midX,
            y: topVC.view.bounds.maxY - 80,
            width: 1,
            height: 1
        )
        let opened = docController.presentOpenInMenu(from: anchorRect, in: topVC.view, animated: true)
        if !opened {
            let activity = UIActivityViewController(activityItems: [exportURL], applicationActivities: nil)
            if let popover = activity.popoverPresentationController {
                popover.sourceView = topVC.view
                popover.sourceRect = anchorRect
            }
            topVC.present(activity, animated: true)
        }
        return nil
    }

    nonisolated func documentInteractionControllerViewControllerForPreview(_ controller: UIDocumentInteractionController) -> UIViewController {
        MainActor.assumeIsolated {
            Self.topMostViewController() ?? UIViewController()
        }
    }

    private static func topMostViewController() -> UIViewController? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let root = scenes.first(where: { $0.activationState == .foregroundActive })?.keyWindow?.rootViewController
            ?? scenes.first?.keyWindow?.rootViewController
        var current = root
        while let presented = current?.presentedViewController {
            current = presented
        }
        return current
    }
}

// MARK: - Guided Zero-Manual Auto-Bookkeeping Setup Wizard

private enum AutoBookkeepingScheme: String, CaseIterable, Identifiable {
    case backTap = "backTap"
    case applePay = "applePay"
    case bankSMS = "bankSMS"

    var id: String { rawValue }

    var shortTitle: String {
        switch self {
        case .backTap: return "敲背截屏"
        case .applePay: return "Apple Pay"
        case .bankSMS: return "银行短信"
        }
    }

    var headline: String {
        switch self {
        case .backTap: return "微信 / 支付宝：敲背 2 下 1 秒入账"
        case .applePay: return "Apple Pay：刷卡 100% 零操作自动记"
        case .bankSMS: return "银行短信：精准区分扣款与加款"
        }
    }

    var subtitle: String {
        switch self {
        case .backTap: return "支持一键导入已签名快捷指令 · 导入后仅需绑定「轻点背面两下」"
        case .applePay: return "约 30 秒 · iOS 自动化触发器需在「快捷指令 → 自动化」内勾选卡片"
        case .bankSMS: return "严格校验银行身份与卡号，精准区分扣款(-)与加款/退款(+)，过滤验证码、还款与营销短信"
        }
    }

    var bundledShortcutSpec: (resourceName: String, displayName: String, buttonTitle: String)? {
        switch self {
        case .backTap:
            return ("NornirBackTapScreenshot", "敲背记账", "一键导入「敲背记账」快捷指令")
        case .bankSMS:
            return ("NornirBankSMSAuto", "Nornir扣款短信记账", "一键导入「扣款短信记账」快捷指令")
        case .applePay:
            return nil
        }
    }

    var symbolName: String {
        switch self {
        case .backTap: return "hand.tap.fill"
        case .applePay: return "apple.logo"
        case .bankSMS: return "envelope.badge.fill"
        }
    }

    var tint: Color {
        switch self {
        case .backTap: return NornirTheme.trainAccent
        case .applePay: return .primary
        case .bankSMS: return .blue
        }
    }

    var matchedSources: Set<PaymentSource> {
        switch self {
        case .backTap: return [.screenshot, .wechatPay, .alipay]
        case .applePay: return [.applePay]
        case .bankSMS: return [.bankSMS]
        }
    }
}

private struct WizardStepItem: Identifiable {
    let id: String
    let number: Int
    let title: String
    let detail: String
    let copyChips: [(label: String, value: String)]
    let actionLabel: String?
    let actionURL: String?
}

struct AutomationGuideSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext
    @Environment(\.openURL) private var openURL
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @Query(sort: \ExpenseRecord.occurredAt, order: .reverse) private var allExpenses: [ExpenseRecord]

    @State private var selectedScheme: AutoBookkeepingScheme = .backTap
    @State private var notificationAuthorized: Bool = false
    @State private var completedStepIDs: Set<String> = []
    @State private var copiedToken: String? = nil
    @State private var shortcutImportNote: String? = nil

    // Live verification sandbox
    @State private var sampleText: String = "【招商银行】您尾号8821的信用卡在瑞幸咖啡消费人民币19.90元。"
    @State private var testFeedback: String? = nil
    @State private var testSucceeded: Bool = false
    @State private var showScreenshotTester = false
    @State private var selectedTestScreenshot: PhotosPickerItem? = nil
    @State private var isTestingScreenshot = false

    @State private var hapticSoftTick = 0
    @State private var hapticSuccessTick = 0

    private static let completedStepsDefaultsKey = "nornir.spend.automation.completedSteps.v1"

    private var stepsForSelectedScheme: [WizardStepItem] {
        switch selectedScheme {
        case .backTap:
            return [
                WizardStepItem(
                    id: "bt-1",
                    number: 1,
                    title: "一键导入预制快捷指令（免手搭动作）",
                    detail: "点上方「一键导入」→ 在系统弹窗选择「快捷指令」→ 点「添加快捷指令」。已提前连好「截屏 → Nornir 截屏自动记账」，无需手动添加任何步骤。",
                    copyChips: [],
                    actionLabel: nil,
                    actionURL: nil
                ),
                WizardStepItem(
                    id: "bt-2",
                    number: 2,
                    title: "绑定到「轻点背面两下」或操作按钮",
                    detail: "打开 iPhone「设置 → 辅助功能 → 触控 → 轻点背面 → 轻点两下」，滑到底部勾选刚导入的「敲背记账」（iOS 系统限制无法由 App 自动修改无障碍手势，只需选这一次）。",
                    copyChips: [],
                    actionLabel: nil,
                    actionURL: nil
                ),
                WizardStepItem(
                    id: "bt-3",
                    number: 3,
                    title: "首次敲背选「始终允许」即可永久静默",
                    detail: "付完款停在微信/支付宝成功页，轻敲手机背面 2 下。首次会弹隐私确认框，点「始终允许」后以后全程无感入账！",
                    copyChips: [],
                    actionLabel: nil,
                    actionURL: nil
                )
            ]
        case .applePay:
            return [
                WizardStepItem(
                    id: "ap-1",
                    number: 1,
                    title: "创建「交易」个人自动化",
                    detail: "点下方打开「快捷指令」→ 点底部「自动化」→ 右上角「+」→ 向下滑找到「交易」（iOS 安全沙箱要求自动化触发器必须在系统内创建）。",
                    copyChips: [("复制搜索词：交易", "交易")],
                    actionLabel: "打开「快捷指令」App",
                    actionURL: "shortcuts://"
                ),
                WizardStepItem(
                    id: "ap-2",
                    number: 2,
                    title: "选卡片 + 务必选「立即运行」",
                    detail: "点击「卡片或凭证」勾选你的银行卡/交通卡（建议全选），「触发条件」保持任意金额，最下方务必点「立即运行」→ 点右上角「下一步」。",
                    copyChips: [],
                    actionLabel: nil,
                    actionURL: nil
                ),
                WizardStepItem(
                    id: "ap-3",
                    number: 3,
                    title: "添加 1 个动作并绑定「金额」和「商户」",
                    detail: "点「新建空白自动化」→ 搜「Nornir」→ 点「自动记录一笔交易」。你会看到一行：\n「自动记录 [商户名称] 的 [金额] 交易」\n• 点蓝色 [金额] → 选键盘上方「快捷指令输入」→ 再点它把属性改成「金额」\n• 点蓝色 [商户名称] → 选「快捷指令输入」→ 属性改成「商户」（可留空，交通卡/无商户也会静默记账）\n• 点「完成」即大功告成！",
                    copyChips: [("复制搜索词：Nornir", "Nornir")],
                    actionLabel: nil,
                    actionURL: nil
                )
            ]
        case .bankSMS:
            return [
                WizardStepItem(
                    id: "sms-1",
                    number: 1,
                    title: "一键导入预制「扣款短信记账」指令",
                    detail: "点上方「一键导入」→ 选「快捷指令」→「添加快捷指令」。已内置好短信输入连线与 Nornir 扣款过滤逻辑。",
                    copyChips: [],
                    actionLabel: nil,
                    actionURL: nil
                ),
                WizardStepItem(
                    id: "sms-2",
                    number: 2,
                    title: "在「自动化 → 信息」中绑定关键词",
                    detail: "打开「快捷指令 → 自动化 → + → 信息」，「信息包含」填「消费」或「支出」（选「立即运行」）→「下一步」。",
                    copyChips: [("复制：消费", "消费"), ("复制：支出", "支出"), ("复制：扣款", "扣款")],
                    actionLabel: "打开「快捷指令」App",
                    actionURL: "shortcuts://"
                ),
                WizardStepItem(
                    id: "sms-3",
                    number: 3,
                    title: "一步运行刚导入的指令",
                    detail: "选「运行快捷指令」→ 选中「Nornir扣款短信记账」，输入选「快捷指令输入」并保存即可。",
                    copyChips: [],
                    actionLabel: nil,
                    actionURL: nil
                )
            ]
        }
    }

    private func isSchemeVerifiedByLiveRecord(_ scheme: AutoBookkeepingScheme) -> Bool {
        allExpenses.contains { scheme.matchedSources.contains($0.source) }
    }

    private func completedCount(for scheme: AutoBookkeepingScheme) -> Int {
        let prefix = switch scheme {
        case .backTap: "bt-"
        case .applePay: "ap-"
        case .bankSMS: "sms-"
        }
        return completedStepIDs.filter { $0.hasPrefix(prefix) }.count
    }

    private func totalCount(for scheme: AutoBookkeepingScheme) -> Int {
        3
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: NornirTheme.spacingMD) {
                    // 1. Readiness & Zero-Config Quick Card
                    readinessAndZeroConfigCard

                    // 2. Scheme Selector (Pick 1 at a time — zero text wall!)
                    VStack(alignment: .leading, spacing: 10) {
                        Text("挑 1 个你最常用的方式，跟着 3~4 步配好")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.secondary)
                            .padding(.horizontal, 4)

                        HStack(spacing: 8) {
                            ForEach(AutoBookkeepingScheme.allCases) { scheme in
                                schemeTabPill(scheme)
                            }
                        }
                    }

                    // 3. Visual Wiring Blueprint + Step-by-Step Interactive Checklist
                    selectedSchemeWizardCard

                    // 4. Live Sandbox Tester (Photo OCR + SMS)
                    liveVerificationCard
                }
                .padding(.horizontal, NornirTheme.spacingMD)
                .padding(.top, 10)
                .padding(.bottom, 32)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("免手动记账向导")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
            .photosPicker(isPresented: $showScreenshotTester, selection: $selectedTestScreenshot, matching: .images)
            .onChange(of: selectedTestScreenshot) { _, newItem in
                guard let newItem else { return }
                Task {
                    isTestingScreenshot = true
                    defer { isTestingScreenshot = false; selectedTestScreenshot = nil }
                    if let data = try? await newItem.loadTransferable(type: Data.self) {
                        await testScreenshotOCR(data)
                    }
                }
            }
            .onAppear {
                loadSavedChecklist()
                Task { await refreshNotificationStatus() }
            }
            .sensoryFeedback(.impact(flexibility: .soft), trigger: hapticSoftTick)
            .sensoryFeedback(.success, trigger: hapticSuccessTick)
        }
    }

    // MARK: - Section 1: Readiness & Zero-Config Entry

    private var readinessAndZeroConfigCard: some View {
        NornirCard(padding: 14) {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 10) {
                    Image(systemName: notificationAuthorized ? "bell.badge.fill" : "bell.slash.fill")
                        .font(.title3)
                        .foregroundStyle(notificationAuthorized ? NornirTheme.trainAccent : .orange)
                        .frame(width: 34, height: 34)
                        .background(
                            (notificationAuthorized ? NornirTheme.trainAccent : Color.orange).opacity(0.14),
                            in: RoundedRectangle(cornerRadius: 10, style: .continuous)
                        )

                    VStack(alignment: .leading, spacing: 2) {
                        Text(notificationAuthorized ? "记账通知已就绪" : "第 0 步：先开启入账通知")
                            .font(.subheadline.weight(.semibold))
                        Text(notificationAuthorized
                             ? "每次自动入账会弹横幅确认，并自带一键「撤销」。"
                             : "开启后静默入账才有横幅反馈与撤销按钮。")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }

                    Spacer()

                    if !notificationAuthorized {
                        Button("开启") {
                            Task {
                                await NotificationService.shared.requestPermissionIfNeeded()
                                await refreshNotificationStatus()
                                hapticSuccessTick += 1
                            }
                        }
                        .font(.caption.weight(.semibold))
                        .buttonStyle(.borderedProminent)
                        .controlSize(.small)
                        .tint(NornirTheme.spendAccent)
                    } else {
                        Image(systemName: "checkmark.circle.fill")
                            .foregroundStyle(NornirTheme.trainAccent)
                    }
                }

                Divider()

                // Built-in Zero-Config ShortcutsLink + Siri hint
                VStack(alignment: .leading, spacing: 8) {
                    Text("已内置（零配置立即可用）")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.secondary)

                    Text("可直接对 Siri 说「用 Nornir 记一笔」，或在任意界面点右上角 ✨ 用 AI 语音口述记账。点下方按钮可直达 Nornir 的系统快捷指令集：")
                        .font(.caption)
                        .foregroundStyle(.secondary)

                    ShortcutsLink()
                        .shortcutsLinkStyle(.automatic)
                }
            }
        }
    }

    // MARK: - Section 2: Scheme Selector Pills

    private func schemeTabPill(_ scheme: AutoBookkeepingScheme) -> some View {
        let isSelected = selectedScheme == scheme
        let verified = isSchemeVerifiedByLiveRecord(scheme)
        let done = completedCount(for: scheme)
        let total = totalCount(for: scheme)

        return Button {
            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                selectedScheme = scheme
            }
            hapticSoftTick += 1
        } label: {
            VStack(spacing: 5) {
                HStack(spacing: 4) {
                    Image(systemName: scheme.symbolName)
                        .font(.caption.weight(.semibold))
                    Text(scheme.shortTitle)
                        .font(.caption.weight(.semibold))
                        .lineLimit(1)
                }
                .foregroundStyle(isSelected ? .white : .primary)

                if verified {
                    Label("已生效", systemImage: "checkmark.circle.fill")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(isSelected ? .white.opacity(0.92) : NornirTheme.trainAccent)
                } else {
                    Text("\(done)/\(total) 步")
                        .font(.caption2)
                        .monospacedDigit()
                        .foregroundStyle(isSelected ? .white.opacity(0.85) : .secondary)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 10)
            .padding(.horizontal, 6)
            .background(
                isSelected ? NornirTheme.spendAccent : Color(.secondarySystemGroupedBackground),
                in: RoundedRectangle(cornerRadius: 14, style: .continuous)
            )
        }
        .buttonStyle(.plain)
    }

    // MARK: - Section 3: Visual Blueprint + Interactive Checklist

    private var selectedSchemeWizardCard: some View {
        let steps = stepsForSelectedScheme
        let verified = isSchemeVerifiedByLiveRecord(selectedScheme)

        return NornirCard(padding: 16) {
            VStack(alignment: .leading, spacing: 14) {
                HStack(alignment: .top) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(selectedScheme.headline)
                            .font(.headline)
                        Text(selectedScheme.subtitle)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                    if verified {
                        Text("已生效")
                            .font(.caption2.weight(.bold))
                            .foregroundStyle(NornirTheme.trainAccent)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(NornirTheme.trainAccent.opacity(0.14), in: Capsule())
                    }
                }

                // Visual 2-block schematic so user sees the exact Shortcuts flow at a glance
                visualFlowPreview(for: selectedScheme)

                // Prominent One-Tap Apple-Signed .shortcut Import Button!
                if let spec = selectedScheme.bundledShortcutSpec {
                    VStack(alignment: .leading, spacing: 6) {
                        Button {
                            let err = SignedShortcutImporter.shared.importBundledShortcut(
                                resourceName: spec.resourceName,
                                displayName: spec.displayName
                            )
                            if let err {
                                shortcutImportNote = err
                            } else {
                                shortcutImportNote = "在弹出菜单中轻点「快捷指令」，再点「添加快捷指令」即完成导入。"
                                markStepDone(selectedScheme == .backTap ? "bt-1" : "sms-1")
                                hapticSuccessTick += 1
                            }
                        } label: {
                            Label(spec.buttonTitle, systemImage: "square.and.arrow.down.fill")
                                .font(.headline)
                                .frame(maxWidth: .infinity, minHeight: 24)
                        }
                        .buttonStyle(.glassProminent)
                        .controlSize(.large)
                        .buttonBorderShape(.capsule)
                        .tint(NornirTheme.spendAccent)

                        if let shortcutImportNote {
                            Text(shortcutImportNote)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                } else if selectedScheme == .applePay {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack(spacing: 6) {
                            Text("绑定后在快捷指令里长这样：")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.secondary)
                            Spacer()
                        }
                        HStack(spacing: 4) {
                            Text("自动记录")
                            Text("交易·商户")
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(Color.blue.opacity(0.15), in: RoundedRectangle(cornerRadius: 6, style: .continuous))
                                .foregroundStyle(.blue)
                            Text("的")
                            Text("交易·金额")
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(Color.blue.opacity(0.15), in: RoundedRectangle(cornerRadius: 6, style: .continuous))
                                .foregroundStyle(.blue)
                            Text("交易")
                        }
                        .font(.caption.weight(.semibold))
                        .padding(.horizontal, 10)
                        .padding(.vertical, 8)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10, style: .continuous))

                        Text("提示：国内交通卡通常可直接触发；少数银联银行卡如果刷卡后未触发系统「交易」，建议同时配好「扣款短信」兜底。每次触发记录都会写入「设置 → 诊断日志」方便排查。")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                }

                Divider()

                VStack(spacing: 12) {
                    ForEach(steps) { step in
                        wizardStepRow(step)
                    }
                }
            }
        }
    }

    private func visualFlowPreview(for scheme: AutoBookkeepingScheme) -> some View {
        let (firstIcon, firstText, secondText): (String, String, String) = switch scheme {
        case .backTap: ("camera.viewfinder", "1. 截屏", "2. Nornir · 截屏自动记账")
        case .applePay: ("creditcard.fill", "触发：Apple Pay 交易", "执行：Nornir · 自动记录一笔交易")
        case .bankSMS: ("message.fill", "触发：短信包含「消费/支出」", "执行：Nornir · 解析扣款短信记账")
        }

        return VStack(spacing: 6) {
            HStack(spacing: 8) {
                Image(systemName: firstIcon)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(NornirTheme.spendAccent)
                Text(firstText)
                    .font(.caption.weight(.semibold))
                Spacer()
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10, style: .continuous))

            Image(systemName: "arrow.down")
                .font(.caption2.weight(.bold))
                .foregroundStyle(.tertiary)

            HStack(spacing: 8) {
                Image(systemName: "bolt.fill")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.white)
                    .frame(width: 20, height: 20)
                    .background(NornirTheme.spendAccent, in: RoundedRectangle(cornerRadius: 5, style: .continuous))
                Text(secondText)
                    .font(.caption.weight(.semibold))
                Spacer()
                Text("本地免费")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(NornirTheme.spendAccent.opacity(0.10), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
    }

    private func wizardStepRow(_ step: WizardStepItem) -> some View {
        let isDone = completedStepIDs.contains(step.id)

        return VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 10) {
                Button {
                    toggleStepDone(step.id)
                } label: {
                    Image(systemName: isDone ? "checkmark.circle.fill" : "\(step.number).circle.fill")
                        .font(.title3)
                        .foregroundStyle(isDone ? NornirTheme.trainAccent : NornirTheme.spendAccent)
                        .frame(width: 26, height: 26)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(isDone ? "取消完成第\(step.number)步" : "标记完成第\(step.number)步")

                VStack(alignment: .leading, spacing: 4) {
                    Text(step.title)
                        .font(.subheadline.weight(.semibold))
                        .strikethrough(isDone, color: .secondary)
                        .foregroundStyle(isDone ? .secondary : .primary)

                    Text(step.detail)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }

            if !step.copyChips.isEmpty || step.actionURL != nil {
                VStack(alignment: .leading, spacing: 8) {
                    if !step.copyChips.isEmpty {
                        HStack(spacing: 8) {
                            ForEach(step.copyChips, id: \.value) { chip in
                                let justCopied = copiedToken == chip.value
                                Button {
                                    UIPasteboard.general.string = chip.value
                                    copiedToken = chip.value
                                    hapticSoftTick += 1
                                } label: {
                                    Label(
                                        justCopied ? "已复制「\(chip.value)」" : chip.label,
                                        systemImage: justCopied ? "checkmark" : "doc.on.doc"
                                    )
                                    .font(.caption.weight(.medium))
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 6)
                                    .background(
                                        justCopied
                                            ? NornirTheme.trainAccent.opacity(0.16)
                                            : Color(.tertiarySystemGroupedBackground),
                                        in: Capsule()
                                    )
                                    .foregroundStyle(justCopied ? NornirTheme.trainAccent : .primary)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }

                    if let actionLabel = step.actionLabel, let urlStr = step.actionURL, let url = URL(string: urlStr) {
                        Button {
                            openURL(url)
                            markStepDone(step.id)
                        } label: {
                            Label(actionLabel, systemImage: "arrow.up.forward.app.fill")
                                .font(.subheadline.weight(.semibold))
                                .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.borderedProminent)
                        .controlSize(.regular)
                        .tint(NornirTheme.spendAccent)
                    }
                }
                .padding(.leading, 36)
            }
        }
        .padding(12)
        .background(
            isDone ? NornirTheme.trainAccent.opacity(0.06) : Color(.tertiarySystemGroupedBackground).opacity(0.55),
            in: RoundedRectangle(cornerRadius: 14, style: .continuous)
        )
    }

    // MARK: - Section 4: Live Sandbox Verification (Screenshot OCR + Bank SMS)

    private var liveVerificationCard: some View {
        NornirCard(padding: 16) {
            VStack(alignment: .leading, spacing: 12) {
                Text("立即验证解析效果")
                    .font(.headline)

                Button {
                    showScreenshotTester = true
                } label: {
                    HStack {
                        if isTestingScreenshot {
                            ProgressView().controlSize(.small)
                        } else {
                            Image(systemName: "viewfinder")
                        }
                        Text(isTestingScreenshot ? "正在离线 OCR 识别截屏…" : "从相册选一张微信/支付宝付款截屏试跑")
                            .font(.subheadline.weight(.semibold))
                        Spacer()
                        Image(systemName: "chevron.right")
                            .font(.caption)
                            .foregroundStyle(.tertiary)
                    }
                    .padding(.vertical, 4)
                }
                .buttonStyle(.bordered)
                .tint(NornirTheme.spendAccent)
                .disabled(isTestingScreenshot)

                Divider()

                Text("或测试扣款短信 / 一句话解析：")
                    .font(.caption)
                    .foregroundStyle(.secondary)

                TextField("粘贴银行短信或输入如：打车花了28元", text: $sampleText, axis: .vertical)
                    .lineLimit(2...4)
                    .font(.subheadline)
                    .padding(10)
                    .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10, style: .continuous))

                Button("测试解析并试记一笔") {
                    Task {
                        let isBank = ExpenseParserService.detectSource(in: sampleText) == .bankSMS
                        let parsed: ParsedExpense? = isBank
                            ? ExpenseParserService.parseBankTransactionSMS(sampleText)
                            : await ExpenseParserService.parseIntelligently(rawText: sampleText)

                        if let parsed {
                            let (record, _) = ExpenseParserService.saveParsedExpense(parsed, in: modelContext, skipDuplicateCheck: true)
                            let sign = record.isIncome ? "+" : "-"
                            testSucceeded = true
                            testFeedback = "已成功入账：\(record.merchant) \(sign)¥\(String(format: "%.2f", record.amount)) · \(record.category.title)"
                            hapticSuccessTick += 1
                        } else if isBank {
                            testSucceeded = true
                            testFeedback = "检测到非动账短信（如验证码、还款提醒、账单通知、提额或广告），已严格过滤忽略。"
                        } else {
                            testSucceeded = false
                            testFeedback = "未识别出金额，请换一段包含数字金额的文本试试。"
                        }
                    }
                }
                .font(.subheadline.weight(.semibold))
                .buttonStyle(.borderedProminent)
                .tint(NornirTheme.spendAccent)

                if let testFeedback {
                    Text(testFeedback)
                        .font(.caption.weight(.medium))
                        .foregroundStyle(testSucceeded ? NornirTheme.trainAccent : .orange)
                }
            }
        }
    }

    // MARK: - Helpers

    private func testScreenshotOCR(_ data: Data) async {
        let ocr = (try? await ExpenseParserService.recognizeText(from: data)) ?? ""
        guard let parsed = await ExpenseParserService.parsePaymentScreenshot(
            imageData: data,
            ocrText: ocr,
            allowRemoteAI: true
        ) else {
            testSucceeded = false
            testFeedback = "未在该截屏中识别到清晰金额，请换一张完整的支付成功页截图。"
            return
        }
        let (record, _) = ExpenseParserService.saveParsedExpense(parsed, in: modelContext, skipDuplicateCheck: true)
        let sign = record.isIncome ? "+" : "-"
        testSucceeded = true
        testFeedback = "截屏识别成功并已入账：\(record.merchant) \(sign)¥\(String(format: "%.2f", record.amount)) · \(record.category.title)"
        hapticSuccessTick += 1
    }

    private func toggleStepDone(_ id: String) {
        if completedStepIDs.contains(id) {
            completedStepIDs.remove(id)
        } else {
            completedStepIDs.insert(id)
        }
        saveChecklist()
        hapticSoftTick += 1
    }

    private func markStepDone(_ id: String) {
        completedStepIDs.insert(id)
        saveChecklist()
    }

    private func loadSavedChecklist() {
        let saved = UserDefaults.standard.stringArray(forKey: Self.completedStepsDefaultsKey) ?? []
        completedStepIDs = Set(saved)
    }

    private func saveChecklist() {
        UserDefaults.standard.set(Array(completedStepIDs), forKey: Self.completedStepsDefaultsKey)
    }

    private func refreshNotificationStatus() async {
        let settings = await UNUserNotificationCenter.current().notificationSettings()
        notificationAuthorized = settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional
    }
}

// MARK: - Smart Paste & Manual Expense Sheet

struct QuickAddExpenseSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext

    @State private var smartInput: String = ""
    @State private var amount: Double = 0
    @State private var merchant: String = ""
    @State private var category: ExpenseCategory = .dining
    @State private var isIncome: Bool = false
    @State private var occurredAt: Date
    @State private var note: String = ""
    @State private var parsedStatus: String? = nil

    init(initialDate: Date = Date()) {
        _occurredAt = State(initialValue: initialDate)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    HStack(spacing: 8) {
                        TextField("输入或粘贴短信（如：瑞幸咖啡 19.9）", text: $smartInput)
                        Button("识别") {
                            Task { await runSmartParse() }
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(NornirTheme.spendAccent)
                        .disabled(smartInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }

                    if let parsedStatus {
                        Text(parsedStatus)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                } header: {
                    Text("一句话 / 粘贴短信快速识别")
                }

                Section("交易明细") {
                    Picker("类型", selection: $isIncome) {
                        Text("支出").tag(false)
                        Text("收入").tag(true)
                    }
                    .pickerStyle(.segmented)

                    HStack {
                        Text("金额 (¥)")
                        Spacer()
                        TextField("0.00", value: $amount, format: .number)
                            .keyboardType(.decimalPad)
                            .multilineTextAlignment(.trailing)
                            .font(.title3.weight(.bold))
                            .monospacedDigit()
                    }

                    TextField("商户 / 项目名称", text: $merchant)

                    if !isIncome {
                        Picker("分类", selection: $category) {
                            ForEach(ExpenseCategory.expenseOnlyCases) { cat in
                                Label(cat.title, systemImage: cat.symbolName).tag(cat)
                            }
                        }
                    }

                    DatePicker("时间", selection: $occurredAt)
                    TextField("备注（可选）", text: $note)
                }
            }
            .navigationTitle("记一笔")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        let resolvedCategory: ExpenseCategory = isIncome ? .income : category
                        let parsed = ParsedExpense(
                            amount: amount,
                            isIncome: isIncome,
                            merchant: merchant.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? resolvedCategory.title : merchant,
                            category: resolvedCategory,
                            source: .manual,
                            occurredAt: occurredAt,
                            note: note,
                            rawSnippet: smartInput
                        )
                        _ = ExpenseParserService.saveParsedExpense(parsed, in: modelContext, skipDuplicateCheck: true)
                        dismiss()
                    }
                    .disabled(amount <= 0)
                }
            }
        }
    }

    private func runSmartParse() async {
        if let parsed = await ExpenseParserService.parseIntelligently(rawText: smartInput) {
            amount = parsed.amount
            merchant = parsed.merchant
            isIncome = parsed.isIncome
            category = parsed.category
            parsedStatus = "已自动填入：\(parsed.merchant) ¥\(String(format: "%.2f", parsed.amount)) · \(parsed.category.title)"
        } else {
            parsedStatus = "未识别出金额，请在下方直接填写。"
        }
    }
}

// MARK: - Edit Expense & Learn Merchant Rule

struct EditExpenseSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext

    @Bindable var expense: ExpenseRecord
    @State private var rememberMerchantRule: Bool = true

    var body: some View {
        NavigationStack {
            Form {
                Section("交易信息") {
                    Picker("类型", selection: $expense.isIncome) {
                        Text("支出").tag(false)
                        Text("收入").tag(true)
                    }
                    .pickerStyle(.segmented)
                    .onChange(of: expense.isIncome) { _, newIsIncome in
                        if newIsIncome {
                            expense.category = .income
                        } else if expense.category == .income {
                            expense.category = ExpenseParserService.inferCategory(
                                merchant: expense.merchant,
                                fullText: expense.note
                            )
                        }
                    }

                    HStack {
                        Text("金额 (¥)")
                        Spacer()
                        TextField("0.00", value: $expense.amount, format: .number)
                            .keyboardType(.decimalPad)
                            .multilineTextAlignment(.trailing)
                            .monospacedDigit()
                    }
                    TextField("商户名称", text: $expense.merchant)

                    if !expense.isIncome {
                        Picker("分类", selection: $expense.category) {
                            ForEach(ExpenseCategory.expenseOnlyCases) { cat in
                                Label(cat.title, systemImage: cat.symbolName).tag(cat)
                            }
                        }
                        Toggle("记住该商户分类，下次自动归类", isOn: $rememberMerchantRule)
                    }

                    DatePicker("时间", selection: $expense.occurredAt)
                    TextField("备注", text: $expense.note)
                }

                Section {
                    LabeledContent("记录来源", value: expense.source.title)
                }

                Section {
                    Button("删除这笔账单", role: .destructive) {
                        modelContext.delete(expense)
                        try? modelContext.save()
                        dismiss()
                    }
                }
            }
            .navigationTitle("编辑账单")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") {
                        expense.dayKey = DayKeyFormatter.dayKey(for: expense.occurredAt)
                        if rememberMerchantRule && !expense.isIncome {
                            ExpenseParserService.rememberMerchantCategory(
                                merchant: expense.merchant,
                                category: expense.category,
                                in: modelContext
                            )
                        }
                        try? modelContext.save()
                        dismiss()
                    }
                }
            }
        }
    }
}
