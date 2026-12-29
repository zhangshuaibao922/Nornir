# Nornir（诺伦）Android 构建与 Google Play 上架指南

本文档说明如何在本地构建、安装 Nornir Android 端，以及后续提审 **Google Play** 所需的签名、政策声明与表单元数据对照。

---

## 一、本地编译、单测与真机安装

Android 工程位于仓库的 `android/` 目录，构建时会自动从共享源 [GymEquipmentSeed.json](../Nornir/Resources/GymEquipmentSeed.json) 同步内置器械库。

### 1. 运行核心单元测试（与 iOS 端 1:1 对齐）
```bash
cd android
./gradlew testDebugUnitTest
```

### 2. 构建并安装调试版 / 精简真机直装版 APK
```bash
cd android
# 调试版（含模拟器 x86_64 与 Compose 调试工具）
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk

# 精简真机直装版（R8 压缩 + 资源裁剪 + ARM64/ARMv7，约 31.8 MB；未配置正式密钥环境变量时自动使用本地 debug 签名便于直接安装）
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```
也可以直接用 **Android Studio** 打开 `android/` 目录，连接开启 USB 调试的 Android 手机或内置模拟器后点运行。

---

## 二、后续更新如何新增健身房器械（双端零漂移）

1. 编辑仓库根目录共享的 [GymEquipmentSeed.json](../Nornir/Resources/GymEquipmentSeed.json)，按现有结构追加新分类或新器械，并将顶层 `"version"` 递增（如 `1` → `2`）。
2. 重新打包发版后，老用户升级打开 Nornir 时，`EquipmentCatalogSeeder` 会自动对比本地记录的 `lastSeededCatalogVersion`，**按 `remoteKey` 幂等增量写入新增器械**，绝不覆盖用户自定义器械或已停用状态。

---

## 三、Google Play 正式打包（AAB）

### 1. 生成 Upload Keystore（仅需生成一次，务必妥善备份）
```bash
keytool -genkeypair -v \
  -keystore nornir-upload.jks \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -alias nornir
```
> 注意：`.gitignore` 已忽略 `android/*.jks` 和 `android/*.keystore`，切勿将密钥提交到 Git 仓库。

### 2. 打签名 AAB 包
在 Android Studio 中通过 **Build → Generate Signed App Bundle / APK → Android App Bundle (`.aab`)** 生成发布包（启用 R8 混淆与资源压缩），或在 `android/app/build.gradle.kts` 中配置环境变量签名后执行：
```bash
cd android
./gradlew bundleRelease
```
输出文件：`android/app/build/outputs/bundle/release/app-release.aab`。

---

## 四、Google Play 审核合规对照表（代码已全部适配）

Nornir Android 端在权限与交互上已按 Google Play 最新政策完成合规设计：

| 审核项 | 当前合规实现 |
|---|---|
| **目标 API 等级** | `targetSdk = 35`（Android 15），支持 Edge-to-Edge 与运行时通知权限 |
| **自动记账权限红线** | **零 `READ_SMS`、零 `AccessibilityService`、零 `READ_MEDIA_IMAGES`**；采用 `NotificationListenerService`（带显著隐私披露弹窗）+ 系统分享菜单 (`ACTION_SEND`) / Android Photo Picker + 本地离线 ML Kit OCR |
| **无 API Key 核心可用** | 训练日历、器械库管理、手动/条码记餐、通知栏自动记账、本地 OCR 截屏记账、CSV 导入、本地 JSON 备份均**零 Key 离线可用** |
| **BYOK AI 隐私同意** | 首次拍照上传至用户自配第三方 AI（DeepSeek / 豆包 / 自定义）前弹出明确知情同意弹窗；API Key 仅存于硬件 Android Keystore（且排除云备份）；设置页不含任何外部购 Key 跳转链接 |
| **Health Connect 声明** | 仅申请最小权限 `WRITE_NUTRITION`（只写不读），并已注册强制要求的 `PermissionsRationaleActivity` 与 Android 14+ `ViewPermissionUsageActivity` 别名 |

### Play Console 提审表单填写参考

1. **隐私政策 URL（必填）**
   - 可用 GitHub Pages 免费托管一页静态说明，包含以下 4 点：
     1. 所有训练、饮食、账单数据仅保存在用户设备本地（Room 数据库），开发者不设服务器、不收集任何个人数据、不含第三方广告/统计 SDK。
     2. 仅当用户主动授权「通知使用权」并勾选应用白名单后，App 才在本地离线解析支付通知提取扣款金额与商户，绝不上传任何通知内容。
     3. 仅当用户主动开启「Health Connect」同步后，App 才向 Health Connect 写入餐食热量与三大营养素，不读取其他健康指标。
     4. 仅当用户自行填写第三方 AI API Key 并点击拍照识图时，照片会由设备直连用户指定的第三方服务商（如 DeepSeek 或火山方舟豆包）。

2. **Data Safety（数据安全表单）**
   - **是否收集或共享任何用户数据**：若无开发者后端且照片仅由用户自带 Key 主动发往用户选定的服务商，请如实说明“无开发者服务器收集”；若审查员提示第三方 AI 传输，可勾选「照片（仅用户主动触发、可选功能、传输加密、不用于广告/画像）」。
   - **数据加密与删除**：本机 API Key 使用 Android Keystore 加密存储；用户可随时在 App 内删除单条记录或卸载清除全部本地数据。

3. **App Content → Health Apps（健康应用声明）**
   - 勾选 **Nutrition management（营养管理）**；
   - Health Connect 用途说明填写：*"Nornir allows users to optionally write logged meal calories and macronutrients (protein, carbohydrates, fat) to Health Connect. Only WRITE_NUTRITION is requested; no health data is read or uploaded to developer servers."*

4. **新个人开发者账号提醒**
   - Google Play 个人开发者新账号（注册费 \$25）需完成 **至少 12 名测试人员连续 14 天封闭测试（Closed Testing）** 才可申请正式生产环境发布。
