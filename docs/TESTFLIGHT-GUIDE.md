# Nornir TestFlight 发布 4 步极简指南

适合先发给自己和朋友长期试玩：**不需要工信部 ICP 备案、不需要商店宣传截图、每次构建可用 90 天、无需插数据线随时推送更新。**

---

## 前提确认
- 需要一个**已开通的苹果开发者账号（Apple Developer Program，¥688/年）**。
  - 如果你现在用的是免费个人 Apple ID，先在 iPhone 下载 **Apple Developer** App 开通个人开发者（通常 1～2 天通过）。

---

## 第 1 步：在 App Store Connect 建应用占位（只需做一次）
1. 登录 **[appstoreconnect.apple.com](https://appstoreconnect.apple.com)** → 点 **App → `+` → 新建 App**。
2. 填写：
   - **平台**：勾选 `iOS`
   - **名称**：`Nornir`（如提示重名可填 `Nornir 诺伦`）
   - **主要语言**：简体中文
   - **套装 ID（Bundle ID）**：选一个你独有的（例如 `com.你的拼音名.nornir`，如还没建点页面上的“在开发者门户注册新 ID”一步建好）
   - **SKU**：填 `nornir-tf-001`
3. 点 **创建** 即可（**不用填商店简介、不用传截图、也不用填隐私政策链接**）。

---

## 第 2 步：在 Xcode 确认签名与 Bundle ID
1. 打开 `/Users/cardo/code/Nornir/Nornir.xcodeproj` → 左侧点 **Nornir** → **TARGETS → Nornir → Signing & Capabilities**。
2. **Team** 选你的付费开发者团队，把 **Bundle Identifier** 改成与第 1 步完全一致的 ID。
3. *(可选但推荐)* 点左上角 **`+ Capability`** 添加 **iCloud（勾选 CloudKit）** 和 **HealthKit**，然后把 `Nornir/Resources/Info.plist` 中的 `NornirCloudKitEnabled` 从 `NO` 改为 `YES`——这样自己和朋友的数据都会自动同步到各自 iCloud，且支持你在云端 CloudKit Console 添加全局健身房器械！

---

## 第 3 步：Xcode 一键 Archive 上传到 TestFlight
1. Xcode 顶部设备下拉菜单选择 **Any iOS Device (arm64)**。
2. 顶部菜单栏点 **Product → Archive**（等 1 分钟打包完成）。
3. 自动弹出 **Organizer** 窗口 → 点右侧蓝色按钮 **Distribute App** → 选 **TestFlight & App Store** → 一路点 **Next / Distribute** 上传。
4. 因为工程里已经帮你配好了 **`PrivacyInfo.xcprivacy`** 和 **`ITSAppUsesNonExemptEncryption = NO`**，上传后大约 5～10 分钟就会直接显示「准备测试」，无需手动填任何出口合规表单！

---

## 第 4 步：发给自己和朋友安装（两种方式任选）

回到 App Store Connect → 点进 **Nornir** → 点顶部 **TestFlight** 标签：

### 方式 A：内部测试（Internal Testing）—— **完全免审核，10 分钟秒装！**（最推荐给自己和熟人用）
1. 在 App Store Connect 首页 → **用户和访问** 中，把朋友的 Apple ID 邮箱加进来（角色选「开发者」或「App 管理」即可，最多 100 人）。
2. 回到 **Nornir → TestFlight → 内部测试** → 点 **`+`** 新建一个群组（如“亲友内测”），勾选你和朋友。
3. 手机在 App Store 免费装一个苹果官方 **TestFlight** App，打开立刻看到 **Nornir → 点「安装」**，直接畅用 90 天！每次我帮你改完新功能，你只要把版本号 `Build` 加 1 再点一次 Archive，大家手机 10 分钟内就会弹出更新提示。

### 方式 B：外部测试（External Testing）—— **发一个公开邀请链接**（适合不方便加进团队的朋友）
1. 在 **TestFlight → 外部测试** 点 **`+`** 新建群组 → 勾选刚上传的构建版本 → 填写简短测试说明（例如：“测试训练日历、本地 OCR 自动记账与自填 Key 拍照算卡路里”）。
2. 苹果会做一次轻量 Beta 审核（通常几小时～1 天，**不需要 ICP 备案**）。
3. 通过后开启 **「启用公开链接」**，把链接丢给朋友，他们在 iPhone 点开链接就能通过 TestFlight 一键安装（最多支持 10,000 人）。
