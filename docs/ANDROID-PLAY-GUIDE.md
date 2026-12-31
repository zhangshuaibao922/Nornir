# Nornir（诺伦）Android 构建与 Google Play 上架指南

本次目标为 **1.0.0（versionCode 2）**。直装 APK 和 Google Play 的签名流程不同。构建、官网替换与商店上传分别按[发版手册](RELEASE-UPDATE-GUIDE.md)确认。

---

## 一、本地编译、单测与真机安装

Android 工程位于仓库的 `android/` 目录，构建时会自动从共享源 [GymEquipmentSeed.json](../Nornir/Resources/GymEquipmentSeed.json) 同步内置器械库。

### 1. 运行核心单元测试
```bash
cd android
./gradlew testDebugUnitTest
```

### 2. 构建并安装调试版 / 精简真机直装版 APK
```bash
cd android
# 两种构建按需选择。测试旧包覆盖升级时，先保留原安装。
# 调试版（含模拟器 x86_64 与 Compose 调试工具）
./gradlew assembleDebug

# 直装 APK（R8 压缩、资源裁剪，支持 ARM64 和 ARMv7）
./gradlew assembleRelease
```

官网原直装包 1.0.0（versionCode 1）使用 Android Debug 签名。当前 [Gradle 配置](../android/app/build.gradle.kts) 在 `NORNIR_RELEASE_KEYSTORE` 为空时沿用本机调试签名。不同机器的调试证书可能不同。覆盖升级前用 Android SDK 的 `apksigner` 比对新旧证书的 SHA-256 摘要。

```bash
# 在 android/ 下执行，旧包取自替换前的官网目录
aapt2 dump badging app/build/outputs/apk/release/app-release.apk | head -n 1
apksigner verify --print-certs ../website/downloads/Nornir-Android-v1.0.0.apk
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
# 确认 versionCode 为 2 且新旧证书一致后再覆盖安装
adb install -r app/build/outputs/apk/release/app-release.apk
```

证书不同请先找回原签名，直接卸载会清除本地记录。安装后核对原记录，再验证同日两场训练、逐组调整、体重编辑和组件选择场次。

本次调试版与官网直装版的包名和签名相同。运行 `adb install -r app/build/outputs/apk/debug/app-debug.apk` 会覆盖设备上的直装版，请在独立测试设备或模拟器上验证调试版。

---

## 二、后续更新如何新增健身房器械（双端零漂移）

1. 编辑仓库根目录共享的 [GymEquipmentSeed.json](../Nornir/Resources/GymEquipmentSeed.json)，按现有结构追加新分类或新器械，并将顶层 `"version"` 递增（如 `1` → `2`）。
2. 重新打包发版后，老用户升级打开 Nornir 时，`EquipmentCatalogSeeder` 会自动对比本地记录的 `lastSeededCatalogVersion`，**按 `remoteKey` 幂等增量写入新增器械**，绝不覆盖用户自定义器械或已停用状态。

---

## 三、Google Play 正式打包（AAB）

### 1. 首次生成上传密钥库
已有 Play 应用请沿用已登记的上传密钥。首次生成时在 `android/` 目录执行，妥善备份密钥库。
```bash
keytool -genkeypair -v \
  -keystore nornir-upload.jks \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -alias nornir
```
> 注意：`.gitignore` 已忽略 `android/*.jks` 和 `android/*.keystore`，切勿将密钥提交到 Git 仓库。

### 2. 打签名 AAB 包
通过 Android Studio 的 **Build → Generate Signed App Bundle / APK → Android App Bundle** 选择上传密钥和 Release 变体，核对成品的签名证书。

当前脚本仅用 `NORNIR_RELEASE_KEYSTORE` 判断是否回退到调试签名。单独设置该变量不会加载正式密钥库。使用命令行前需另行配置正式签名，避免提交调试签名或未签名的 AAB。

---

## 四、Google Play 提审前核对

| 审核项 | 当前实现 |
|---|---|
| **目标 API 等级** | `targetSdk = 35`（Android 15）。提交前按 Play Console 提示核对目标 API 和账号测试要求。 |
| **自动记账** | 支付通知经授权后本地解析。系统分享、照片选择器和本地 ML Kit OCR 支持截图记账。未申请 `READ_SMS`、`READ_MEDIA_IMAGES` 或无障碍服务。 |
| **无 API Key 核心可用** | 训练日历、身体记录、手动或扫码记餐、通知记账和本地 OCR 均可使用。未缓存的食品条码查询可能需要联网。 |
| **可选 AI** | 用户配置自己的服务商和 Key。助手首次发送前说明服务商、域名和涉及的数据，可按模块控制访问。API Key 由 Android Keystore 管理的密钥加密。 |
| **Health Connect** | 仅申请 `WRITE_NUTRITION` 写入权限，未申请读取权限。 |

### Play Console 提审表单

1. **隐私政策**
   - 核对[官网隐私政策](../website/privacy.html)和提交的公开链接。区分本地 Room 存储、授权后的支付通知解析、食品条码联网查询及可选 AI 服务。
   - 经用户同意，设备会把消息、图片及请求所需的训练、身体、饮食或账单数据直发给用户指定的 AI 服务商。数据可能包括逐组重量与次数、身体围度、营养或交易明细。
2. **Data Safety（数据安全）**
   - 按实际传输的数据类别、接收方、用途、加密和保留方式核对收集、共享与删除说明。删除本机记录不会自动清除第三方已接收的数据。
3. **Health Apps（健康应用）**
   - 核对训练、身体记录与营养管理功能。用户主动开启并授权后，Health Connect 仅写入餐食热量、蛋白质、碳水和脂肪。体重保存在 App 中，通过助手修改餐食不会自动替换已写入的旧样本。
