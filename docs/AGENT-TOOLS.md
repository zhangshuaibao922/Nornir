# Nornir 内置助手工具与代码审查

iOS 和 Android 在各自的 `NornirAIAssistantEngine` 中注册相同的 22 个工具。按训练、身体、饮食和账单四项授权筛选，执行时也检查权限。工具由 App 内置助手调用，未开放外部网络接口。

## 增删改查

| 数据 | 查询 | 新增 | 修改 | 删除 |
| --- | --- | --- | --- | --- |
| 身体记录 | `get_body_metrics` | `log_body_metric` | `log_body_metric` 带 `id` | `delete_body_metric` |
| 餐食 | `get_meals` | `log_meal` | `log_meal` 带 `id` | `delete_meal` |
| 账单 | `get_expenses` | `log_expense` | `log_expense` 带 `id` | `delete_expense` |
| 训练 | `get_workouts` | `save_workout_plan_task` 建计划，`log_completed_workout` 补录 | `update_workout_session` 或用 `sessionId` 编辑计划 | `delete_workout_record` 带 `kind` 和 `id` |
| 周计划 | `get_weekly_plan` | `set_weekly_plan` | `set_weekly_plan` 只传变化的星期 | `set_weekly_plan` 用 `clear` 清空或 `inherit` 取消覆盖 |
| 训练模板 | `list_templates` | `create_template` | `create_template` 带 `templateKey` 和完整动作 | `delete_template` |
| 自定义器械 | `list_equipments` | `add_custom_equipment` | `manage_equipment_catalog` 用 `update` | `manage_equipment_catalog` 用 `delete` |

## 调用约定

- 按日期查询时 `from` 包含当天，`to` 不包含当天。身体、餐食、账单的列表最多返回 50 条明细，需要更早数据时缩小日期范围。四类记录都可传 `id` 精确查询。
- 修改最近一次体重，先调用 `get_body_metrics`，取非空的 `latestWeightId`。将其作为 `log_body_metric` 的 `id`，只传 `id` 和 `weightKg`。例如 132.5 斤应传 66.25。再次按原 ID 查询，核对体重和测量时间。未查到目标时停止修改，省略 ID 会新增。
- 改餐食时营养值按一份传入，`portionMultiplier` 为实际份数。账单的 `amountFen` 是整数分，38.50 传 3850。币种符号跟随 App 设置，工具不做汇率换算。
- 训练场次、动作、已记录的组分别使用 `sessionId`、`itemId`、`logId`。改已完成训练的单组时给 `update_workout_session` 传 `action=edit`、原场次和组的 ID，以及只含该组的 `exercises`，使用原单位。结束已有记录的训练用 `action=finish`。
- 删除训练时 `kind` 取 `session`、`item` 或 `set`，`id` 必须对应同类对象。记录删除请求返回本地确认框，用户确认后才删除。周计划清空属于计划更新。

## 同一天安排多场训练

1. 用 `get_workouts` 查询当天，例如 `{"from":"2026-12-28","to":"2026-12-29"}`。按标题、状态、开始时间和动作区分各场，无法确认目标时先询问用户。只有周安排、尚未创建具体场次的日期可用 `get_weekly_plan` 查看。
2. 用户说“保留晨练，晚上再跑 20 分钟”时，调用一次 `save_workout_plan_task`，省略 `sessionId`，传 `{"day":"2026-12-28","title":"晚间跑步","additional":true,"exercises":[{"equipment":"跑步机","work":{"phase":"cardio","minutes":20}}]}`。记下返回的新 `sessionId`。训练进行中也可保存下一场。
3. 仅在当天只有周安排时，选填的 `additional` 决定是否保留原安排。加练传 `true`，即使同名或同模板也会保留两场。替换当天安排传 `false`。默认保留不同标题且没有共用同一模板的原安排。休息日和空白安排不会额外生成场次。将周安排保存为具体场次时，同步清空本周这一天的安排。即使删除当天所有场次，原任务也不会再次出现，后续每周的重复规则仍有效。`set_weekly_plan` 的同一次调用中，每个星期几只能出现一次。
4. 改计划只给 `save_workout_plan_task` 传目标 `sessionId`、日期、标题和要修改的内容，不能同时指定 `additional=true`。用 `update_workout_session` 的 `start` 和 `finish` 开始或结束指定场次。已有训练进行中时不能启动另一场，也不要自动结束上一场。`append` 只给同一场追加动作。
5. `get_workouts` 中的 `items[].rows` 是目标组数值，`logs` 是已记录的各组。单日、按 ID 或 `view=detail` 查询可读取全部明细。跨日列表各返回最多 50 场和 50 组，看到 `truncated=true` 时可按日期或 `id` 补查。
6. 调整待开始计划中的一组，先按 `sessionId` 读取本场，保留全部动作和其余各组，构造完整的 `exercises` 再保存。以 20 kg、三组分别做 10、11、10 次为例，传 `"work":{"unit":"kg","sets":[{"weight":20,"reps":10},{"weight":20,"reps":11},{"weight":20,"reps":10}]}`。这种调整不要同时传 `templateKey`，指定模板会重新生成动作清单。

## 本轮代码审查

| 影响 | 发现与处理 |
| --- | --- |
| 高 | 点击最新体重曾走新增流程，历史详情缺少编辑。两处现按原记录保存，清空输入时禁用保存，保留照片、测量时间和未编辑字段。 |
| 高 | 失效 ID 可能新增记录，部分更新可能重置日期或营养值。改为拒绝失效目标，未提供的字段沿用原值。错误周日期和失效模板在更改计划前返回错误。 |
| 高 | 已有完成组的训练被整体覆盖时会丢失动作关联或重复计数。现禁止覆盖或改期，仍可改标题或结束训练。已完成组的单位不匹配时拒绝写入。 |
| 高 | 同日加练可能遮住原周计划，助手还可并行开练。现保留独立任务，开始训练前检查其他进行中的场次。 |
| 高 | 桌面组件可能把旧操作记入另一场。多场待开始时进入训练页选择，已开始的记录与休息计时按场次处理。 |
| 中 | 同一器械的历史组数曾按天合并。现取最近一场，按实际组序预填。取消新增不落库，保存周计划只写主动调整的日期。 |
| 中 | 错误训练 ID 可触发无效删除，模板会恢复已删除的最后一个动作。现先查明目标再确认，删除最后一项仅解除该场次的模板关联。 |
| 中 | 账单提示写死人民币符号。现使用设置的符号。iOS 餐食营养或时间发生变化时会清除旧的健康同步标记。 |

## 验证范围

两端 Debug 构建和单元测试通过。iOS 通过 40 项，Android 通过 43 项。iOS 使用内存数据库覆盖工具调用和确认删除，Android 使用本地测试覆盖体重写入、训练覆盖限制、单位和删除目标校验。

Android 模拟器还使用独立的临时测试包，通过实际工具执行器和 Room 数据库跑通体重、餐食、账单、训练计划的增删改查。测试检查了删除确认前后记录数、失效 ID、修改时原有字段保留，以及无效日期和失效模板不会覆盖周计划。测试包的启动脚本未加入 App。

两端模拟器分别走过新增 68.5 kg、从最新记录改为 67.75 kg、从历史改为 66.25 kg、重启核对。

两端模拟器都验证了同日多场、逐组编辑、开练后管理其他场次、定向删除和周安排追加与取消。iOS 另验证了 20 kg 的三组分别记录 10、11、10 次，结束后容量为 620 kg。小组件通过 iOS 快照及队列测试、Android 模拟器广播事件验证，未在桌面实测布局。

尚未验证真机、云端同步、外部模型调用和 Apple 健康写回。现有 Apple 健康样本缺少供 App 定位的同步标识，编辑体重或通过助手改餐食仅更新 App 记录，不会自动替换旧样本。
