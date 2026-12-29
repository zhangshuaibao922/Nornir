import SwiftUI
import UIKit

struct DiagnosticLogsView: View {
    @State private var entries: [NornirLogEntry] = []
    @State private var stats: NornirLogStorageStats = NornirLogStore.shared.storageStats()
    @State private var selectedCategory: NornirLogCategory? = nil
    @State private var errorsOnly: Bool = false
    @State private var shareFileURL: URL? = nil
    @State private var showClearConfirm = false
    @State private var copiedFeedback = false

    private var filteredEntries: [NornirLogEntry] {
        entries.reversed().filter { entry in
            if errorsOnly && entry.level.priority < NornirLogLevel.warning.priority {
                return false
            }
            if let cat = selectedCategory, entry.category != cat {
                return false
            }
            return true
        }
    }

    var body: some View {
        List {
            // 1. Strict Resource Budget Card (Memory + Disk Transparency)
            Section {
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        Label("磁盘占用（双文件循环上限）", systemImage: "internaldrive")
                            .font(.subheadline.weight(.medium))
                        Spacer()
                        Text("\(stats.diskUsedKB) KB / \(stats.diskLimitKB) KB")
                            .font(.subheadline.weight(.semibold))
                            .monospacedDigit()
                            .foregroundStyle(NornirTheme.trainAccent)
                    }

                    ProgressView(
                        value: min(1.0, Double(stats.diskBytesUsed) / Double(max(1, stats.diskBytesLimit)))
                    )
                    .tint(NornirTheme.trainAccent)

                    HStack {
                        Label("内存环形缓冲", systemImage: "memorychip")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Spacer()
                        Text("\(stats.memoryEntryCount) / \(stats.memoryEntryLimit) 条")
                            .font(.caption.weight(.medium))
                            .monospacedDigit()
                            .foregroundStyle(.secondary)
                    }
                }
                .padding(.vertical, 4)

                // Share & Quick Actions
                if let url = shareFileURL {
                    ShareLink(item: url, subject: Text("Nornir 诊断日志"), message: Text("Nornir 本地诊断日志（已自动脱敏 API Key 与图片数据）")) {
                        Label("一键分享诊断日志文件", systemImage: "square.and.arrow.up")
                            .font(.headline)
                    }
                } else {
                    Button {
                        refreshAll()
                    } label: {
                        Label("准备诊断日志文件", systemImage: "arrow.clockwise")
                    }
                }

                Button {
                    let text = filteredEntries.prefix(60).map(\.formattedLine).joined(separator: "\n")
                    UIPasteboard.general.string = text.isEmpty ? "（当前无匹配日志）" : text
                    copiedFeedback = true
                } label: {
                    Label(copiedFeedback ? "已复制最近日志 ✓" : "复制当前筛选日志", systemImage: "doc.on.doc")
                }

                Button("清空全部本地日志", role: .destructive) {
                    showClearConfirm = true
                }
            } header: {
                Text("内存与磁盘管理")
            } footer: {
                Text("日志保存在系统 Caches 目录（排除 iCloud 备份），超过 256 KB 自动轮转覆盖（总硬盘严格封顶 512 KB），7 天以上旧文件自动清理，内存中仅保留最近 300 条，绝不堆积垃圾。导出前自动脱敏 API Key 与图片数据。")
            }

            // 2. Filter Controls
            Section("筛选") {
                Toggle("仅看警告与错误", isOn: $errorsOnly)

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        categoryChip(title: "全部", category: nil)
                        ForEach(NornirLogCategory.allCases) { cat in
                            categoryChip(title: cat.title, category: cat)
                        }
                    }
                    .padding(.vertical, 2)
                }
            }

            // 3. Log Feed (Latest First)
            Section("最近日志（\(filteredEntries.count) 条）") {
                if filteredEntries.isEmpty {
                    Text("当前筛选条件下暂无日志记录。")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(filteredEntries.prefix(150)) { entry in
                        VStack(alignment: .leading, spacing: 4) {
                            HStack(spacing: 6) {
                                Circle()
                                    .fill(levelColor(entry.level))
                                    .frame(width: 7, height: 7)
                                Text(entry.category.title)
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(.secondary)
                                Text(entry.level.rawValue)
                                    .font(.caption2.weight(.bold))
                                    .foregroundStyle(levelColor(entry.level))
                                Spacer()
                                Text(shortTime(entry.timestamp))
                                    .font(.caption2)
                                    .foregroundStyle(.tertiary)
                                    .monospacedDigit()
                            }
                            Text(entry.message)
                                .font(.system(.caption, design: .monospaced))
                                .foregroundStyle(.primary)
                                .textSelection(.enabled)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        .padding(.vertical, 2)
                    }
                }
            }
        }
        .navigationTitle("诊断日志")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    refreshAll()
                } label: {
                    Image(systemName: "arrow.clockwise")
                }
                .accessibilityLabel("刷新日志")
            }
        }
        .onAppear {
            refreshAll()
        }
        .confirmationDialog("清空全部诊断日志？", isPresented: $showClearConfirm, titleVisibility: .visible) {
            Button("立即清空", role: .destructive) {
                NornirLogStore.shared.clearAllLogs()
                refreshAll()
            }
            Button("取消", role: .cancel) {}
        } message: {
            Text("将清空内存缓冲并删除磁盘上的全部日志文件，释放至 0 KB。")
        }
    }

    private func categoryChip(title: String, category: NornirLogCategory?) -> some View {
        let active = selectedCategory == category
        return Button {
            selectedCategory = category
        } label: {
            Text(title)
                .font(.caption.weight(.medium))
                .padding(.horizontal, 10)
                .padding(.vertical, 6)
                .foregroundStyle(active ? .white : .primary)
                .background(active ? NornirTheme.trainFilledAccent : Color(.tertiarySystemFill), in: Capsule())
        }
        .buttonStyle(.plain)
    }

    private func levelColor(_ level: NornirLogLevel) -> Color {
        switch level {
        case .error: return .red
        case .warning: return .orange
        case .info: return NornirTheme.trainAccent
        case .debug: return .secondary
        }
    }

    private func shortTime(_ date: Date) -> String {
        let full = NornirLogStore.formatTimestamp(date)
        return String(full.suffix(12))
    }

    private func refreshAll() {
        copiedFeedback = false
        stats = NornirLogStore.shared.storageStats()
        entries = NornirLogStore.shared.recentEntries()
        shareFileURL = NornirLogStore.shared.createShareableLogFile()
    }
}
