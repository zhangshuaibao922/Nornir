# Nornir（诺伦）版本更新与双端发版操作手册

> 本手册适用于每次 **Nornir iOS / Android 功能迭代、Bug 修复、官网同步与双端上架/续期**。
> **强制约定**：无论人工执行还是由 AI Agent 协助操作，**每个关键阶段前必须先列出本次将要变更的内容与影响范围，经用户明确确认后再执行**，严禁跳过确认直接推生产、提审或覆盖线上资产。

---

## 核心原则：6 道强制用户确认闸门（Confirmation Gates）

每次发起版本更新时，执行者（或 AI Agent）必须按顺序在以下 **6 个节点**暂停并请用户确认：

| 闸门 | 确认内容 | 确认通过后再执行 |
|---|---|---|
| **Gate 1：版本与范围** | 本次目标版本号（`versionName` / `MARKETING_VERSION`）、构建号（`versionCode` / `CURRENT_PROJECT_VERSION`）、更新日志摘要、发版范围（仅 TestFlight / 环大陆 App Store / 含国区 / Android APK / Google Play / 官网） | 修改版本号配置与共享资源 |
| **Gate 2：安装包与测试验收** | 汇报双端单测通过率、APK 体积、iOS GM Xcode 归档与签名状态；展示新截的商店图或宣传视频预览 | 覆盖 `website/downloads/` 与进入云端/商店上传 |
| **Gate 3：CloudKit 生产部署** | 若改动了 SwiftData `@Model` 或公共器械库，确认是否已真机 Debug 跑通并需要在 CloudKit Console 部署至 Production | 执行 CloudKit Production 部署 |
| **Gate 4：官网更新与上线** | 确认官网要替换的 APK、截图/宣传视频、iOS 下载链接（TestFlight / App Store）、隐私政策更新日期与部署目标 | 部署官网至公网（Cloud Run / Firebase 等） |
| **Gate 5：商店上传与提审** | 确认上传构建版本、更新说明（多语言）、销售地区（环大陆 vs 含国区 ICP 备案）、审核备注与发布方式（手动/自动） | 上传构建、开启 TestFlight 外部测试、提交商店审核 |
| **Gate 6：代码提交与打标** | 展示本次修改文件与同步更新的 `.md` 文档清单，确认是否提交 `git commit`、是否打 `vX.Y.Z` tag、是否 `git push` | 执行 Git 提交/推送 |

---

## 阶段一：版本号与双端共享资源同步（先过 Gate 1）

1. **同步 iOS 版本号**：
   - 编辑 [project.yml](../project.yml)：
     - 新功能/修 Bug 发版递增 `MARKETING_VERSION`（如 `1.0.0` → `1.0.1` 或 `1.1.0`）；
     - **每次重新上传 TestFlight / App Store 必须递增 `CURRENT_PROJECT_VERSION`**（如 `1` → `2`，即使版本号不变也必须 +1）。
   - 执行 `xcodegen generate` 重新生成 `Nornir.xcodeproj`。
2. **同步 Android 版本号**：
   - 编辑 [android/app/build.gradle.kts](../android/app/build.gradle.kts)：
     - 递增 `versionCode`（整数严格递增）；
     - 同步 `versionName` 与 iOS `MARKETING_VERSION` 保持一致。
3. **检查双端共享资源与多语言**：
   - 若新增了内置健身房器械：更新 [Nornir/Resources/GymEquipmentSeed.json](../Nornir/Resources/GymEquipmentSeed.json) 并递增顶层 `"version"` 字段（Android 构建时会自动同步该文件，老用户打开自动按 `remoteKey` 幂等增量入库）。
   - 若新增了 UI 文案：同步补齐 [Nornir/Resources/NornirL10n.json](../Nornir/Resources/NornirL10n.json)（中简 / 中繁 / 英 / 日）及双端 `*.lproj` / `values-*` 资源。
4. **隐私清单与权限变更自检**（仅当新增系统权限或新 API 时）：
   - iOS：核对 [Nornir/Resources/Info.plist](../Nornir/Resources/Info.plist)（权限文案、保持 `UIRequiresFullScreen = true` 与仅竖屏）、[Nornir/Resources/Nornir.entitlements](../Nornir/Resources/Nornir.entitlements)、[Nornir/Resources/PrivacyInfo.xcprivacy](../Nornir/Resources/PrivacyInfo.xcprivacy) 与 [NornirWidgets/PrivacyInfo.xcprivacy](../NornirWidgets/PrivacyInfo.xcprivacy)。
   - Android：核对 [android/app/src/main/AndroidManifest.xml](../android/app/src/main/AndroidManifest.xml)（严守零 `READ_SMS`、零 `AccessibilityService`、零 `READ_MEDIA_IMAGES` 红线）。

---

## 阶段二：双端测试与正式安装包构建（完成后过 Gate 2）

### 1. Android 端（精简直装 APK + 可选 Google Play AAB）
```bash
cd android
# 1) 运行全部单元测试
./gradlew testDebugUnitTest

# 2) 构建 R8 压缩 + ARM64/ARMv7 精简直装版 APK
./gradlew assembleRelease

# 3) 若同时上架 Google Play（需配置正式 Upload Keystore 环境变量）
# ./gradlew bundleRelease
```
- 产出路径：
  - APK：`android/app/build/outputs/apk/release/app-release.apk`
  - AAB：`android/app/build/outputs/bundle/release/app-release.aab`
- 记录 APK 精确字节数与 MB 大小（供阶段四同步官网文案）。

### 2. iOS 端（正式版 GM Xcode 测试、归档与签名导出）
> ⚠️ **关键防坑**：App Store Connect **严禁接收 Beta 版 Xcode 构建的包**！本机若同时装有 Beta 版与正式版 Xcode，命令必须显式指定正式版 **`DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer`**。

```bash
# 1) 确认使用正式版 Xcode（非 beta）
DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer xcodebuild -version

# 2) 重新生成工程并运行全部 iOS 单元测试
xcodegen generate
xcodebuild test -project Nornir.xcodeproj -scheme Nornir \
  -destination 'platform=iOS Simulator,name=iPhone 17 Pro Max' \
  CODE_SIGNING_ALLOWED=NO

# 3) 使用正式版 Xcode 构建 Release 归档（.xcarchive）
DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer xcodebuild archive \
  -project Nornir.xcodeproj -scheme Nornir -configuration Release \
  -destination 'generic/platform=iOS' \
  -archivePath <ARCHIVE_PATH>/Nornir.xcarchive \
  -allowProvisioningUpdates
```
- 核对归档输出：**零错误、零验证警告**，且 `.app` 与 `PlugIns/NornirWidgets.appex` 内均包含 `PrivacyInfo.xcprivacy`。

---

## 阶段三：CloudKit Schema 与云端器械库核验（过 Gate 3）

- **仅当本次改动了 SwiftData `@Model` 结构**时必须执行：
  1. 确认新增字段均有默认值或为 `Optional`，严禁 `@Attribute(.unique)`，关系均为 `Optional`。
  2. 用真机连接 Xcode 以 Debug 模式运行一次（确保手机已登录 iCloud），让新 Schema 写入 CloudKit Development 环境。
  3. 登录 [CloudKit Console](https://icloud.developer.apple.com) → 选择容器 `iCloud.com.nornir.app` → **Schema → Deploy Schema Changes… → Deploy to Production**。
- **若只想新增健身房器械（不想发版）**：
  - 直接在 CloudKit Console → `Public Database` 新增 `NornirGymEquipment` 记录即可，全部 iOS 用户打开 App 自动拉取，无需重提商店审核。

---

## 阶段四：官网（`website/`）同步更新与部署（过 Gate 4）

每次发布新版本后，检查以下 5 项官网内容并向用户确认后同步更新：

1. **Android APK 与版本号/体积**：
   - 将新 APK 复制到 `website/downloads/Nornir-Android-v<X.Y.Z>.apk`（若保留固定文件名 `Nornir-Android-v1.0.0.apk` 或升级为新版本号文件名，需同步检查 [website/index.html](../website/index.html)、[website/app.js](../website/app.js)、[website/README.md](../website/README.md)、[README.md](../README.md) 中的链接、版本号和 `MB` 大小）。
2. **iOS 下载入口**：
   - 确认官网 iOS 按钮状态：
     - 外区已过审：指向正式 App Store 链接 `https://apps.apple.com/app/id6854167253`；
     - 面向国区用户：同步提供 TestFlight 公开邀请链接 `https://testflight.apple.com/join/u5xUnBT6`；
     - 未来完成国区 ICP 备案后：统一指向 App Store 链接并移除 TestFlight 临时提示。
3. **截图与宣传视频**：
   - 若核心 UI 有可见改版：在 `iPhone 17 Pro Max` 模拟器灌入演示数据，重新截取 6.9 英寸高清商店图（`1320×2868`、sRGB、无 Alpha、状态栏 `9:41`）保存至 `docs/appstore-screenshots/6.9-inch/`，并同步导出网页压缩版到 `website/assets/screen-*.png`。
   - 若更新了官网宣传视频：将成片（如 `website/assets/nornir-promo.mp4` + 封面图 `poster`）放入 `website/assets/`，确认 [website/server.mjs](../website/server.mjs) 的 `MIME_TYPES` 支持 `.mp4` / `.webm` 且总包体适合云端带宽（建议 H.264 压缩在 5–15 MB 以内并支持 `Accept-Ranges` 分片播放）。
4. **法律与支持页面**：
   - 若新增了数据收集项、第三方服务或系统权限：更新 [website/privacy.html](../website/privacy.html)（含“最后更新日期”）与 [website/support.html](../website/support.html)。
5. **本地冒烟测试 & 云端重新部署（`nornir-web`）**：
   - 线上官网信息：
     - **自定义正式域名**：`https://nornir-app.cloud.run`
     - **默认域名**：`https://nornir-web-zaiphnx3va-ue.a.run.app`
     - **服务位置**：Google Cloud Run `nornir-web`（项目 `proud-alpha-43zd3` / 区域 `us-east1` / Starter Tier 免绑卡模式）
     - **App Store / Play 必填固定链接**：
       - 隐私政策：`https://nornir-app.cloud.run/privacy.html`
       - 技术支持：`https://nornir-app.cloud.run/support.html`
   - ⚠️ **重要提醒**：Starter Tier 模式下 `git push` 到 `origin/main` **不会自动触发重新构建或部署**！每次更新完 APK、截图、视频或 `privacy.html` 后，必须在推送代码后显式触发一次 `nornir-web` 重新部署（如在远程 Agent 中下达“重新部署 `nornir-web`”或通过 `gcloud alpha run deploy`），并访问线上 URL 抽检 `/`、`/privacy.html`、`/support.html`、`/healthz` 与 APK SHA-256 均已更新为最新版本。
   ```bash
   node --check website/server.mjs
   # 本地启动抽检 /、/privacy.html、/support.html、/healthz 与 APK 下载均返回 200
   ```

---

## 阶段五：双端应用商店提审与 TestFlight 分发（过 Gate 5）

### 1. iOS 上传构建到 App Store Connect
使用 `ExportOptions.plist`（`method: app-store-connect`、`destination: upload`、`teamID: CN34N2PKK8`、`signingStyle: automatic`）通过正式版 Xcode 上传：
```bash
DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer xcodebuild -exportArchive \
  -archivePath <ARCHIVE_PATH>/Nornir.xcarchive \
  -exportOptionsPlist <EXPORT_OPTIONS_UPLOAD_PLIST> \
  -exportPath <UPLOAD_LOG_DIR> \
  -allowProvisioningUpdates
```
等待 5～10 分钟苹果后台处理完毕。

### 2. TestFlight 内测与国区 90 天续期维护
- **内部测试（免审）**：在 App Store Connect → **TestFlight → 内部测试** 先装到自己真机验收 Release 包（重点测：无 Key 离线核心功能、桌面小诺伦交互、iCloud 同步、Apple 健康写入、快捷指令自动记账）。
- **外部测试（公开链接，覆盖国区用户）**：选定新构建 → 填写“测试内容” → 提交轻量 Beta 审核 → 保持公开链接开启。
- **⏰ 90 天续期提醒**：TestFlight 每个构建 90 天到期；建议在第 75～85 天时将 `CURRENT_PROJECT_VERSION` +1 重新上传一次，用户端无缝续期且数据不丢失。

### 3. App Store 正式版本提审
在 [App Store Connect（Apple ID: `6854167253`）](https://appstoreconnect.apple.com/apps/6854167253/distribution/ios/version/inflight)：
1. 点左侧 `+` 新建版本（如 `1.0.1`），或在现有 `准备提交` 版本中勾选新构建。
2. 更新各语言（简体中文 / 繁体中文 / English / 日本語）的 **「此版本的新增内容」**。
3. 核对关键项：
   - 截图（若 UI 改版替换 6.9" 图）；
   - 隐私政策 URL 与技术支持 URL 线上可访问；
   - 销售范围（无 ICP 备案保持**环大陆不含中国大陆**；备案完成后填备案号并勾回中国大陆）；
   - **App Review Notes**：保持清晰的 BYOK 无 Key 可用说明与 HealthKit 非医疗声明；
   - 发布方式建议选 **「手动发布此版本」**，过审后由你确认再点发布，同时同步官网链接。

### 4. Android Google Play 更新（如启用 Play 商店）
1. 登录 Google Play Console → 选择 Nornir → **测试/正式版 → 创建新版本**。
2. 上传 `app-release.aab`，填写各语言发行说明。
3. 若权限或 SDK 有变动，同步核对 **数据安全（Data Safety）** 与 **健康应用（Health Connect）** 声明，详见 [ANDROID-PLAY-GUIDE.md](ANDROID-PLAY-GUIDE.md)。

---

## 阶段六：文档同步、Git 提交与归档（过 Gate 6）

1. 检查并同步本次受影响的 Markdown 文档（[README.md](../README.md)、[USER-GUIDE.md](USER-GUIDE.md)、[TESTFLIGHT-GUIDE.md](TESTFLIGHT-GUIDE.md)、[ANDROID-PLAY-GUIDE.md](ANDROID-PLAY-GUIDE.md)、[website/README.md](../website/README.md)）。
2. 向用户展示变更文件摘要，**确认后**再执行 `git commit`（以及用户要求时才打 `git tag` 或 `git push`）。

---

## 附录：AI Agent 每次发版必用确认话术模板

每次用户提出“发新版 / 更新上架 / 同步官网”时，AI Agent 应先输出如下清单让用户勾选确认：

```markdown
### 本次 Nornir 发版确认清单（Gate 1）
1. **版本号**：`vX.Y.Z`（iOS Build `N` / Android versionCode `M`）
2. **本次更新摘要**：<列出核心修复与新功能>
3. **涉及范围（请确认要执行的项）**：
   - [ ] 编译并替换官网 Android 精简版 APK
   - [ ] 用正式版 Xcode 归档并上传 iOS 到 App Store Connect / TestFlight
   - [ ] 同步更新官网截图 / 宣传视频 / 隐私支持页并重新部署
   - [ ] 刷新 CloudKit Production Schema（仅模型变更时需要）
   - [ ] 提交 App Store（环大陆 / 含国区）与 TestFlight 外部测试
   - [ ] 提交 Google Play AAB
   - [ ] 同步文档并执行 Git Commit / Tag / Push
请确认以上内容，我将按阶段推进，并在每个对外发布节点再次向你确认。
```
