# Android 端接入「四阶段训练流程」提示词

> 待 Android 端基础原样生成完成后，直接复制下方整段提示词发给 Android 开发 Agent 即可，实现与 iOS 端 1:1 对齐的「热身 → 力量 → 有氧 → 拉伸」四阶段自由槽位体验。

```text
请为 Nornir Android 端（`android/` 目录）接入「热身 → 力量 → 有氧 → 拉伸」四阶段自由槽位训练流程，与 iOS 端保持 1:1 产品逻辑与数据兼容。

### 参考基线（iOS 端已完成，可直接对照阅读）
- 数据模型与顺推/拉伸推荐：`Nornir/Models/WorkoutModels.swift`
- 共享预置库（已升级 `version: 2`，9 分类 51 项）：`Nornir/Resources/GymEquipmentSeed.json`
- 训练主页与四段槽位：`Nornir/Features/Train/TrainView.swift`
- 四阶段自适应录入：`Nornir/Features/Train/LogWorkoutSetSheet.swift`
- 器械管理默认参数：`Nornir/Features/Train/EquipmentCatalogView.swift`
- 日历分段排版：`Nornir/Services/CalendarSyncService.swift`
- 单元测试参考：`NornirTests/NornirCoreTests.swift`

### 需要完成的具体改动

#### 1. 枚举与纯领域逻辑（`NornirEnums.kt` / `domain/`）
- 新增 `WorkoutPhase` 枚举（`WARMUP("warmup", "热身")`、`STRENGTH("strength", "力量")`、`CARDIO("cardio", "有氧")`、`STRETCH("stretch", "拉伸")`），含 `sortOrder`、`colorToken` 及 `defaultPhase(categoryKey)`。
- 新增 `WorkoutFlowAdvisor`：
  - `warmupQuickCardioKeys = listOf("eq-treadmill", "eq-elliptical", "eq-rowing-erg", "eq-spin-bike")`
  - `suggestedNextPhase(dayLogs)`：空白日→热身；仅完成热身→力量；最近一条是有氧且未拉伸→拉伸；已做拉伸→拉伸；其余（力量进行中）→力量。
  - `recommendedStretchKeys(dayLogs)`：根据当日力量/有氧练过的部位（`cat-chest` / `cat-back` / `cat-legs` / `cat-shoulders` / `cat-arms` / `cat-core` / `cat-cardio`）去重返回推荐拉伸项 key 列表。

#### 2. Room 数据层与备份兼容（`NornirEntities.kt`、`NornirDatabase.kt`、`EquipmentCatalogSeeder.kt`）
- `EquipmentCategoryEntity` 增加 `val isStrengthCategory: Boolean`（排除 `cat-warmup`、`cat-cardio`、`cat-stretch`）。
- `WorkoutSetLogEntity` 增加 6 个带默认值的列（确保 kotlinx.serialization 对旧版 `LocalBackupManager` JSON 备份无损兼容）：
  - `val phaseRaw: String = ""`
  - `val inclinePercent: Double = 0.0`
  - `val speedKmh: Double = 0.0`
  - `val resistanceLevel: Int = 0`
  - `val distanceKm: Double = 0.0`
  - `val caloriesBurned: Double = 0.0`
- 在 `WorkoutSetLogEntity` 增加计算属性：
  - `phase: WorkoutPhase`：优先解析 `phaseRaw`；为空时按旧数据规则推断（`cat-warmup`→热身，`cat-stretch`→拉伸，`cat-cardio` 或 `unit == "min"`→有氧，其余→力量）。
  - `durationMinutes: Double`（`unit == "min"` 时返回 `weight.coerceAtLeast(0.0)`）。
  - `cardioMetricsTags: List<String>`：按非零项依次拼出 `"坡度 X%"`、`"速度 X"`、`"X 档"`、`"X km"`、`"X kcal"`。
  - 更新 `formattedWeight`（`unit == "min" && weight <= 0.0` 显示 `"已打卡"`）与 `formattedSummary`（`unit == "min"` 时自动用 `" · "` 拼接 `cardioMetricsTags`）。
- `NornirDatabase` 升级 `version = 2` 并提供 `MIGRATION_1_2`（使用 `ALTER TABLE workout_set_logs ADD COLUMN ... NOT NULL DEFAULT ...` 补齐 6 列）。
- 同步更新 Android 侧打包的 `GymEquipmentSeed.json` 资产为最新 `version: 2`（与 `Nornir/Resources/GymEquipmentSeed.json` 一致）；确认 `EquipmentCatalogSeeder.seedOrUpgradeIfNeeded` 能增量导入新增的 `cat-warmup`、`cat-stretch` 及 17 个新项目；`addCustomEquipment` 按 `categoryKey` 赋予对应默认图标。

#### 3. 训练主页 UI（Jetpack Compose `TrainScreen`）
- 日历筛选条：顶部「全部」+ 9 个分类；筛选 `cat-warmup` / `cat-cardio` / `cat-stretch` 时按 `log.phase` 匹配（保证用跑步机热身归入热身而非有氧），筛选力量部位时按 `phase == STRENGTH && categoryKeySnapshot == filter` 匹配；日历圆点颜色同步按阶段/部位映射。
- 当日汇总：右侧仅展示非零指标（力量组数、总容量 kg、计时分钟、有氧消耗 kcal）。
- **四段自由槽位条**（紧跟当日标题下方，采用方案 A 柔性引导）：
  - 固定 4 格横排：`热身` · `力量` · `有氧` · `拉伸`。
  - 已完成显示主题浅底 + 勾选标记 + 简明统计（分钟 / 组数 / 已打卡）；未完成若为 `suggestedNextPhase` 显示虚线边框与「去记录」，其余显示「可选」。
  - 点击任意一格直接打开该阶段的录入弹窗；任何阶段均可跳过。
- **当日记录分阶段展示**：按 `热身 → 力量 → 有氧 → 拉伸` 顺序，仅渲染有记录的阶段（跳过的阶段不占位）：
  - 每个阶段带小标题（图标 + 阶段名 + 阶段汇总 + 快捷 `+`）。
  - 热身/拉伸：合并在一个紧凑卡片内逐行显示项目名、备注、时长/已打卡胶囊、时间、删除按钮。
  - 力量：保持原有按器械分组卡片 + PR 徽章 + 每组明细 + 快捷再记一组。
  - 有氧：独立卡片显示项目名、大号圆体分钟数、已填可选参数胶囊列表、备注、快捷复记与删除。
- 底部悬浮 FAB 文案动态跟随 `suggestedNextPhase`（如 `+ 记热身` / `+ 记力量` / `+ 记有氧` / `+ 记拉伸`）。

#### 4. 四阶段自适应录入弹窗（`LogWorkoutSheet` / ModalBottomSheet）
- 未锁定具体器械时顶部提供 4 段切换（热身 / 力量 / 有氧 / 拉伸），切换时联动默认时长并触发轻触觉反馈。
- **热身 & 拉伸模式（轻量动作 + 时长 / 一键打卡）**：
  - 时长步进（±1 分钟）+ 快捷预设（`仅打卡(0)`、`5`、`8`、`10`、`15`、`20` 分）+ 可选备注。
  - 双列多选芯片区：热身页含内置热身动作 + 「轻有氧热身（跑步机/椭圆机/划船机/单车）」分组；拉伸页若今日有力量/有氧记录，顶部置顶「根据今日训练推荐」分组。
  - 不选任何动作也能 1 键打卡（写入 `综合热身打卡` / `全身拉伸打卡`）；多选时名称用 `" · "` 合并为 1 条记录避免重复计算时长；下方实时展示今日已记该阶段条目并支持删除。
- **力量模式**：
  - 分类默认只展示力量部位（搜索时可查全部），保持原有「选器械 → 重量 × 次数 + PR + 自动带出上次」体验，写入 `phaseRaw = "strength"`；历史查询仅匹配 `phase == STRENGTH`。
- **有氧模式（时长必填 + 参数全部选填）**：
  - 顶部横向有氧器械芯片快选（自动默认最近用过的有氧器械或跑步机，切换时自动带出该器械上次有氧时长与选填参数）。
  - 必填时长卡片（±5 分钟 + 数字输入 + `15/20/30/40/45/60` 快捷预设）。
  - 可折叠「强度与数据（全部选填）」区域：跑步机优先排布 `坡度(%) / 速度(km/h) / 距离(km) / 消耗(kcal)`，其他器械优先排布 `阻力档位 / 消耗(kcal) / 距离(km) / 速度(km/h) / 坡度(%)` + 备注 + 一键清空选填；不填也能 1 秒保存。
- 器械库「新增项目」弹窗：当所属分类选为热身/有氧/拉伸时，自动将默认单位切为 `min`、步进 `5.0`、自重 `true`。

#### 5. Android 日历同步（`CalendarSyncManager.kt`）
- 抽离可单测的 `formatWorkoutSummary(logs)`：
  - 标题：`🏋️ 训练 · 热身 / 力量 / 有氧`（仅包含当天实际记录的阶段）。
  - 正文：按 `【热身】`、`【力量】`、`【有氧】`、`【拉伸】` 分段排版，保留有氧参数与热身/拉伸备注。
- 当天所有记录删除为空时保持清理对应日历事件。

#### 6. 单元测试与验证（`NornirCoreTests.kt`）
- 更新 `testSharedGymEquipmentSeedJsonParsesCleanly`：`categories.size == 9`，`equipments.size >= 45`，且包含 `cat-warmup` 与 `cat-stretch`。
- 新增单元测试覆盖：
  1. `WorkoutSetLogEntity` 显式阶段、空 `phaseRaw` 旧数据兼容推断、跑步机用于热身不串阶段、0 分钟「已打卡」、有氧可选参数拼接。
  2. `WorkoutFlowAdvisor` 顺推逻辑与拉伸部位推荐。
  3. `CalendarSyncManager.formatWorkoutSummary` 四阶段排版输出。
  4. `LocalBackupManager` 反序列化不含新列的旧版 JSON 备份。
- 执行 `./gradlew testDebugUnitTest assembleDebug` 确保编译与全部单测通过。
```
