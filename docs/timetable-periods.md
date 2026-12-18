# 课表节次时间（自定义 / 自动顺延）

## 数据

`AppData.periodTimes: List<String>`，元素形如 `"08:30-09:15"`，下标 0 = 第 1 节，空列表 = 用默认值。
落盘在 `app_data_v1`（`data/Models.kt` 的 `toJson` / `fromJson`，schema 6 之后新增字段，旧数据读回为空自动回落）。

## 生效规则

`util/TimeUtils.kt`：

| 函数 | 说明 |
|---|---|
| `periodTable(data)` | 生效节次表。`periodTimes` 解不出时间就整体回落 `PERIOD_TIMES`；条数不足 10 用默认补齐，多于 10 保留全部 |
| `periodCount(data)` | 行数（网格 / 小组件用） |
| `periodTime(period, data)` | `"08:30–09:15"` |
| `periodStart(period, data)` / `periodEnd(period, data)` | `LocalTime?` |
| `courseTimeLabel(course, data)` | `"08:30-11:10"` |
| `currentOrNext(list, time, data)` | 当前 / 下一节课判定 |
| `minutesOf / formatHm / shiftHm` | `"HH:mm"` 与分钟数互转，跨零点按 24h 取模 |
| `periodStrings(data)` | 编辑面板初值，元素 `"HH:mm-HH:mm"` |
| `applyPeriodEdit(rows, index, newStart, newEnd)` | 单节改动 + 后续整体顺延的纯逻辑版本（面板内用同一套算法） |

调用点全部带 `data`：`TimetableScreen`（网格时间列、课程详情）、`HomeScreen`（今日课表，经 `DailyAgenda.periodTimes`）、`DailyAgenda`、`ClassroomScreen`（第 N 节标签、默认选中的当前节次）、`widget/Widgets.kt`（今日 / 日程 / 周视图 / 明日 / 下一节 五个小组件）。

## 编辑面板

课表页右上 `+` → 底部面板「节次时间 · 自定义上下课时间」→ `PeriodTimesDialog`（`TimetableScreen.kt`）：

- 10 行起止时间，单行文本，过滤为非数字/冒号，长度 5；每格独立保存输入原文，避免 `08:` 这种半截输入被格式化打断。
- 改 **开始时间**：本节时长不变，结束时间跟着走；**后面各节整体平移相同分钟数**。
- 改 **结束时间**：只改本节时长；后面各节仍整体平移相同分钟数。
- 单节倒挂（开始 ≥ 结束）即时提示，不落盘；保存前再整体校验一遍。
- 「恢复默认」回到 `PERIOD_TIMES`，「保存」写 `AppViewModel.setPeriodTimes`。

## 验证（emulator-5554，2026-12-18）

1. 第 1 节 `08:30` 改 `08:00` → 面板内 10 行全部 −30 分钟：`08:00-08:45 / 08:50-09:35 / 09:55-10:40 / 10:45-11:30 / 14:00-14:45 / 14:50-15:35 / 15:55-16:40 / 16:45-17:30 / 19:00-19:45 / 19:50-20:35`，每行时长仍 45 分。
2. 保存后 `shared_prefs/ptu_campus_store.xml` 的 `app_data_v1` 里 `"periodTimes":["08:00-08:45", ...]` 十条齐全。
3. 课表网格时间列直接显示 `08:00 / 08:45 … 19:50 / 20:35`，课程块落在第 1–2 节。
