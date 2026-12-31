# Nornir TestFlight 发布 4 步极简指南

本次目标为 **1.0.0（Build 3）**。更新现有应用从第 2 步开始。构建验收和上传分别按[发版手册](RELEASE-UPDATE-GUIDE.md)确认。

---

## 前提确认
- 确认拥有目标开发团队的签名和 App Store Connect 访问权限。

---

## 第 1 步：在 App Store Connect 建应用占位（只需做一次）
1. 登录 **[appstoreconnect.apple.com](https://appstoreconnect.apple.com)** → 点 **App → `+` → 新建 App**。
2. 填写：
   - **平台**：勾选 `iOS`
   - **名称**：`Nornir`（如提示重名可填 `Nornir 诺伦`）
   - **主要语言**：简体中文
   - **套装 ID（Bundle ID）**：选一个你独有的（例如 `com.你的拼音名.nornir`，如还没建点页面上的“在开发者门户注册新 ID”一步建好）
   - **SKU**：填 `nornir-tf-001`
3. 点 **创建**，按当前页面提示补齐资料。

---

## 第 2 步：在 Xcode 确认签名与 Bundle ID
1. 在 [project.yml](../project.yml) 核对版本和构建号，运行 `xcodegen generate` 后打开仓库根目录的 `Nornir.xcodeproj`。
2. 在 **Signing & Capabilities** 核对主应用与组件的团队、Bundle ID、App Groups，以及主应用的 HealthKit、iCloud 和 CloudKit 权限。
3. `NornirCloudKitEnabled` 已默认为 `YES`。未登录 iCloud 或云端容器初始化失败时，App 使用本地存储。本次未改 SwiftData 持久化结构，无需部署新的 CloudKit Schema。

---

## 第 3 步：归档与上传
1. 使用正式版 Xcode，命令行显式指定 `DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer`。在 Xcode 选择 **Any iOS Device (arm64)**，点 **Product → Archive**。
2. 在 **Organizer** 核对主应用和组件的版本、签名、隐私清单与验证结果。取得上传确认后，选择 **Distribute App → TestFlight & App Store**。查看后台处理结果并按提示核对出口合规信息。

---

## 第 4 步：发给自己和朋友安装（两种方式任选）

回到 App Store Connect → 点进 **Nornir** → 点顶部 **TestFlight** 标签：

### 方式 A：内部测试
在 **内部测试** 选择已有团队测试组，添加已处理的构建。测试人员通过 TestFlight 安装。

### 方式 B：外部测试
在 **外部测试** 选择群组和构建，填写测试说明。确认分发范围后按页面提示提交 Beta 审核，获准后再邀请测试人员。

### 本次测试重点

- 不填 Key，验证同日两场独立保存、逐组调整重量和次数、组件选择场次、手动或扫码记餐和本地 OCR。已有训练进行中时应能排下一场，不能并行开练。
- 只改体重后核对原时间、备注、体脂和照片。确认 Apple 健康中的旧样本未被自动替换或重复写入。
- 使用自选 AI 服务时，核对同意弹窗的服务商和域名、各模块访问开关及删除确认。
