# Nornir（诺伦）

> iOS 26+ 原生 Liquid Glass & Android 原生 Jetpack Compose Material 3 双端日常轻记录应用：以日历为时间主线，融合 **训练（健身房周计划与任务记录）**、**饮食（拍照 AI 算卡路里）**、**账单（零手动自动记账）** 与 **全局自然语言 AI 助手（BYOK 全量读写工具调用）**。

## 核心特性

1. **统一原生设计语言与个性化导航（Apple iOS 26 Liquid Glass & Android Material 3）**
   - `训练 / 身体 / 饮食 / 账单 / 设置 / AI 助手` 全部共享同一套系统语义背景（iOS `systemGroupedBackground` + `NornirCard`，Android Material 3 `NornirTheme` + `NornirCard`，含浅/深色自适应动态主题色、悬浮胶囊底部导航栏、顶栏圆形悬浮图标与无手势冲突的 `NornirModalSheet`），浅色与深色模式无缝衔接；采用 iOS 26 液态玻璃折带「N」App Icon（绿/橙/蓝三模块色折射玻璃，完整支持 iOS 浅色/深色/着色外观与 Android Adaptive + Monochrome 自适应图标）与底部语义图标（哑铃 / 餐具 / 卡片）；
   - 三个主 Tab 右上角统一提供 **✨ AI 助手** 与 **⚙️ 设置** 两个独立直达入口，消除重复溢出菜单；
   - **启动页面与底部导航自定义**：可在「设置 → 启动页面与底部导航」自定义打开 App 时默认展示的页面（`跟随底部首位 / 记住上次选择 / 训练 / 饮食 / 账单`），并支持拖动实时调整底部 3 个 Tab 的排列顺序（附带实时底栏预览与一键恢复默认顺序）；
   - **小诺伦北欧吉祥物与交互式桌面组件（iOS 26 WidgetKit Small/Medium & Android AppWidget）**：
     - 根据历史拍餐/记餐时间通过中位数自适应学习个人早/午/晚餐习惯窗口，饭点未记餐时切换「小诺伦捧热碗」萌系催饭提醒，记餐后自动消失；
     - 非饭点或训练进行中直接展示今日训练计划进度与实时组间休息倒计时，支持桌面一键 **`+1 组`**、**`+30 秒休息`**、**`跳过休息`**、**`开始训练`**（iOS `AppIntent` + App Group 队列回放 / Android `PendingIntent` + Room 实时落库 + 原生 `Chronometer` 倒计时），复杂编辑点击直达 App；
     - 当天无训练计划或休息日展示多邻国式累计锻炼天数与 4 阶小诺伦成长造型（世界树幼苗 0–2 天 / 雷神锤举铁 3–6 天 / 火焰光环 7–13 天 / 北欧金冠 14+ 天），并在 App 内训练/饮食页克制融入小诺伦与成长档案弹窗；
   - **分组式原生设置中心**：采用彩色圆角图标徽章 + 二级子页面结构（AI 服务配置、数据访问权限、启动页面与底部导航、训练偏好、身体档案、饮食目标、账单与预算/CSV 导入、自动记账、系统联动、数据备份与诊断日志）。
2. **全局 AI 助手（OpenAI / DeepSeek / 豆包 / 自定义，全量 22 项读写工具 + 语音口述 + 发图识图）**
   - 填入自带的 **OpenAI (`https://api.openai.com/v1` / `gpt-4.1-mini`)**、DeepSeek、豆包或任意兼容 OpenAI Function Calling 的 API 地址与 Key，支持 **实时中文语音输入**（iOS `SFSpeechRecognizer` / Android `SpeechRecognizer`）、**直接附加照片对话**，以及在设置中单独指定 **「识图专用模型」** 并一键检测「文本对话 / 工具调用 / 视觉识图」三项能力；
   - 支持思考/推理模型的 `max_completion_tokens` 兼容、长思考长度超限自动扩额重试、Gemini OpenAI 兼容接口 `thought_signature` / `extra_content` 完整透传与容错 JSON 解析；全面暴露动作/器械库 **增删改查**（缺失动作可由 AI 直接新增并紧接着记录训练），以及训练、周计划、身体、饮食与账单全量工具调用；
   - **安全与隐私合规**：API Key 按服务商与域名独立加密存于系统钥匙串 / Android Keystore；首次向第三方服务商发送数据前明确弹窗授权；可在设置中按模块控制 AI 访问权限；写入结果提供真实执行卡片与一键 **撤销**；所有删除操作均强制经过本地原生确认弹窗；无 Key 时全部核心手动/本地功能依然完整可用。
3. **训练与身体（周计划 + 训练任务闭环 + 体重折线 + 拍照估体脂）**
   - 顶部支持 **「训练 | 身体」** 切换；训练首屏采用统一 `NornirCard` 周计划条（支持「仅本周 / 每周重复」与一键套用「新手三练」，左上角进入完整月历）；
   - **完整训练任务生命周期（创建 → 执行 → 锁定结束 → 安全删除）**：支持从周计划（行内菜单一步排期 + 一键套用「新手三练 / 推拉腿三分化」）直接开练，或在「新建训练任务」中单层内联套用模板与调节组数/次数/重量；周计划编辑器与顶部周日历条**双向同步**单日临时排期（`单日排期 · N动作`），计划外已完成的训练清晰标示为 **`自由练 ✓` / `自由训练 · 已完成（计划外）`**（在「仅本周」中自动锁定防止误改，在「每周重复」中可正常设定未来常规计划并附带「本周已练」提示）；动作选择器支持按真实肌群分类筛选与底部一键添加；执行中参考 Strong/Hevy 采用平铺不跳动表格、已完成行轻绿着色、底部固定组间休息条与键盘「完成」栏，并支持随时新增动作；点击 **「结束今日训练」** 后进入安静的成绩单总结卡（时长 / 组数 / 统一 kg 容量 / PR），已结束的训练自动锁定结构——**仅支持修正填错的重量、次数与总时长（自动重算 PR 并重同步日历），不再允许追加新项目或加组**；待开始计划、进行中与已完成训练均支持经原生确认弹窗彻底删除并自动重算 PR 与同步日历；
   - **本周训练进度与肌群热力图**：与周计划统一采用自然周（周一至周日）口径，轻点「本周肌群热力图」进入正反面人体热力图与单动作 1RM/重量/容量折线曲线；
   - **体重折线图 & 拍照估体脂**：支持 `7天 / 30天 / 90天 / 全部` 单行等宽切换、交互折线图 + 7日平滑移动均值线 + 目标体重虚线 + `kg/斤` 切换；无记录时收敛为单张首录卡片，支持复用自带视觉模型 **拍照 AI 估体脂**、离线 **男女 9 档腰腹体脂对照九宫格** 与 **美国海军围度公式法**；
   - 保留 **热身 → 力量 → 有氧 → 拉伸** 四阶段自由打卡与预置 9 大分类 50+ 器械库，热身/有氧/拉伸（含多选组合记录）自动同步归档至器械分类与历史趋势页，支持 CloudKit 公共库同步与 Apple/Android 日历自动汇总同步（开启开关自动全量回溯已有训练，支持随时一键重新同步及单日手动同步，月视图标题直出训练名、组数与总容量）。
4. **饮食（周日历 + 四餐槽位 + 拍照算卡路里）**
   - 与「训练」共享一致的顶部内联导航栏与 7 天横滑 **饮食日历** 条；核心 **每日营养** 卡片集成热量环、三大营养素（蛋白质/碳水/脂肪）与卡内主按钮，下方提供常驻 **早餐 / 午餐 / 晚餐 / 加餐** 四餐分栏（按餐段直达新增）与常吃复记；
   - 相机拍照 / 相册选图后台异步识别，输出菜品逐项克重、热量与三大营养素（遇包装食品优先按印刷营养成分表换算）；支持份量倍率快捷条（`0.5×`–`1.5×`）实时重算、餐食详情手动微调热量/营养素、一句话补充重算；**真实条形码查询**（本地同条码历史记忆 → Open Food Facts 公共条码库 v2，未收录绝不编造默认值，支持一键拍「营养成分表」AI 换算及离线 `每 100g/100mL · kJ → kcal` 换算器），以及通过 `Nornir.entitlements` 启用的 Apple 健康 / Health Connect 餐食与身体数据同步。
5. **账单（月度预算节奏 + 每日趋势 + 零手动自动记账）**
   - 核心 **月度财务总览** 卡片集成月份切换、支出总额、`剩余预算 / 日均支出 / 本月收入` 三栏 KPI、含「本月已过」时间刻度线的预算进度条、每日支出柱状图及卡内主按钮，搭配「截图识账 / 自动记账」双工具卡与下拉分类筛选明细；
   - 完整 `AppIntents`（iOS：内置 Apple 签名的 `NornirBackTapScreenshot.shortcut` / `NornirBankSMSAuto.shortcut` 支持「一键导入快捷指令」+ `ShortcutsLink()` 直达 + 现场截屏试跑）与通知监听 / 分享截屏（Android）自动化套件：支持 Apple Pay / 微信 / 支付宝 / 银行扣款短信自动记账（仅记扣款，自动静默忽略入账/余额增加/退款/验证码）与语音记账；
   - 本地 Vision OCR / ML Kit OCR + 中文支付规则 + iOS 26 `FoundationModels` 免费离线解析（无需填 Key 即可用）；
   - 商户分类记忆、5 分钟防重复去重、本地通知一键撤销、微信/支付宝 CSV 账单导入。
6. **轻量化诊断日志管理与一键分享（严格内存 & 磁盘封顶）**
   - 设置 →「诊断日志与分享」提供实时内存/磁盘占用监测、分类与错误筛选、一键分享脱敏 `.txt` 日志文件及一键清空；
   - 内存中采用固定 **300 条环形缓冲**（单条截断 512 字符，零 UI 重绘开销）；磁盘存放在 `Caches`（排除 iCloud 备份）并采用 **双文件 256 KB 轮转覆盖（硬盘总上限严格封顶 512 KB）** + 7 天过期自动清理 + 自动脱敏 API Key 与图片 Base64。

7. **官方介绍与下载网站（Apple 设计语言 · 44 秒官方宣传片 · Google Cloud Run 安全加固）**
   - 位于 `website/`（已上线至 `https://nornir-app.cloud.run`），采用 Apple.com 与 iOS 26 Liquid Glass 视觉语言，内置浅/深色自适应主题切换、**44 秒 1080p Apple 发布会风官方宣传片**（3D 液态玻璃折射开场 + 100% 真实 iOS 26 实机微距画面 + 7 章节快速跳转与 `preload="metadata"` 省流播放）、实机 iPhone 截图三模块切换器、可现场试玩的 **小诺伦交互式桌面组件**、中英双语 **隐私政策（`privacy.html`）与技术支持页（`support.html`）**、Android 精简签名版直链下载（`v1.0.0 · 31.6 MB`）及 iOS **「App Store 等待上架 ing」** 毛玻璃弹窗；
   - 零第三方依赖 Node.js 静态服务（`website/server.mjs`）+ 非 root 容器 `Dockerfile`，支持 `.mp4` HTTP `206` 分段流式播放，内置防超额账单与防恶意攻击保护：防伪造 `X-Forwarded-For` 单 IP 滑窗限流、APK 10 分钟/小时/全局并发/每日总量熔断、爬虫/脚本 UA 拦截、`robots.txt` 禁止抓取 `/downloads/`、严格 CSP/HSTS/XFO 安全响应头与 Slowloris 超时防护，并支持 `APK_REDIRECT_URL` 零出站流量跳转；开箱适配 **Google Antigravity Remote Agent（免绑卡 Starter Tier `*.cloud.run`）**、Cloud Run 与 Firebase Hosting。

## 目录结构

- `Nornir/` — SwiftUI + Swift 6 + SwiftData iOS 26+ 应用源码
- `NornirWidgets/` — iOS 26 WidgetKit「小诺伦」Small / Medium 交互式桌面组件扩展
- `NornirTests/` — Swift Testing 核心单元测试
- `android/` — Kotlin + Jetpack Compose + Room + AppWidget + Health Connect Android 原生应用源码（Google Play 合规，自动共享 `GymEquipmentSeed.json`）
- `website/` — Apple 风格官方介绍与 APK 下载网站（含 `server.mjs`、`Dockerfile`、`cloudrun-service.yaml` 与安全限流防护）
- `Dockerfile` / `firebase.json` — 根目录一键云部署配置（适配 Antigravity Apps Cloud Run / Firebase Hosting）
- `.agent/skills/` — iOS 26 Liquid Glass 与 Apple 流体动效约束 Skill
- `docs/USER-GUIDE.md` — iOS 零代码基础真机安装、自动记账配置、CloudKit 器械管理与 App Store 上架指南
- `docs/TESTFLIGHT-GUIDE.md` — iOS TestFlight 4 步极简分发指南
- `docs/ANDROID-PLAY-GUIDE.md` — Android 本地构建、单测、器械增量更新与 Google Play 上架合规指南
- `docs/RELEASE-UPDATE-GUIDE.md` — 双端版本更新、安装包构建、官网同步、CloudKit 生产部署与商店提审操作手册（含 6 道强制用户确认闸门）

## 快速开始

- **iOS**：打开 `Nornir.xcodeproj`，或阅读 [docs/USER-GUIDE.md](docs/USER-GUIDE.md)。
- **Android**：用 Android Studio 打开 `android/` 或执行 `cd android && ./gradlew assembleRelease`，详见 [docs/ANDROID-PLAY-GUIDE.md](docs/ANDROID-PLAY-GUIDE.md)。
- **官方 Web 站点（云端部署 & 安全配置）**：本地预览可执行 `node website/server.mjs`，云端一键部署至 Google Cloud Run / Antigravity Apps 详见 [website/README.md](website/README.md)。
