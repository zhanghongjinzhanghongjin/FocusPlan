# FocusPlan V0.6

FocusPlan 是面向大学生的 Android 学习计划工具。支持 Android 8.0（API 26）及以上。应用在设备上保存任务、专注记录、倒数日和偏好设置，无需登录。

## 安装与构建

正式课程交付包为 **0.6 / Build 10**，应用 ID 为 `app.focusplan`。手机安装应用包，运行 Android 自动化用例时再安装测试包。[应用 APK](dist/v0.6-final/FocusPlan-v0.6-debug.apk) · [仪器测试 APK](dist/v0.6-final/FocusPlan-v0.6-androidTest.apk) · [V0.6 发布与回归报告](docs/v0.6-final.md) · [项目贡献与开发记录](docs/contributions-v0.6.md)

从「今日 → 未来7天学习负荷」设置每周自习时段并查看调整建议。从「任务 → 课程 → 课程表」管理教学周和临时调课。Build 9 的界面验收资料仍保存在[阶段报告](docs/v0.6-p3.1.md)。

课程表验收版为 `0.6-p2`（Build 7），包名 `app.focusplan`。入口位于「任务 → 课程 → 课程表」。已安装的同签名版本可直接覆盖升级，卸载会清除手机内的数据。[P2 功能、兼容性和验收报告](docs/v0.6-p2.md)

- [P2 Debug APK](dist/v0.6-p2/FocusPlan-v0.6-p2-debug.apk)
- [P2 Android Instrumentation Test APK](dist/v0.6-p2/FocusPlan-v0.6-p2-androidTest.apk)
- [V0.5.1 修复和验收记录](docs/v0.5.1.md)

1. 安装 JDK 17 或 21，以及 Android SDK Platform 35、Build Tools 35.0.0。
2. 用 Android Studio 打开项目，或在终端设置 `JAVA_HOME` 和 `ANDROID_HOME`。也可以使用 Android Studio 生成的 `local.properties` 指定 SDK 目录。
3. 运行以下命令。首次构建需要下载 Gradle 和依赖。

```powershell
.\gradlew.bat :domain:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

macOS 或 Linux 使用 `./gradlew`。Debug APK 生成于 `app/build/outputs/apk/debug/app-debug.apk`。在已连接的手机或运行中的模拟器上，可用 `adb install -r app/build/outputs/apk/debug/app-debug.apk` 安装。

Windows 上如遇中文目录导致的 Android 工具链路径错误，可用纯英文路径打开项目，或在 PowerShell 将当前项目映射到一个空闲盘符后从该盘符构建。JDK、SDK 和 Gradle 缓存路径也应使用纯英文路径。

```powershell
subst R: (Get-Location).Path
Set-Location R:\
.\gradlew.bat :domain:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest
```

可用 `adb install -r dist/v0.6-final/FocusPlan-v0.6-debug.apk` 从同签名 Build 9 覆盖升级。运行桌面 SQLite 迁移与事务回归可执行 `python scripts/check_migrations.py`。设备测试请使用专用测试设备或模拟器。[设备检查清单](docs/device-checks.md)

## 使用

- **今日**按设备本地时间显示时分秒、日期、星期和问候语，展示当天计划完成进度、专注时长和临近的任务截止与重要日期。可快速新增任务、直接开始自由专注或打开学习统计。
- **任务**支持新增、编辑、完成、取消完成和移入回收站，可按课程、标签、状态与优先级筛选。周视图支持切换周和查看各日任务。
- **课程**从任务页进入，按学期管理。课程详情汇总关联任务的完成情况、专注时长和次数及考试计划。
- **专注**支持正计时、单次倒计时和循环专注。三种模式都可直接选择课程，或从关联任务带入课程。历史记录保存开始专注时的课程名称。
- **日历**用边框表示选中日期，单独标记今天。可直接点击相邻月份日期切换月份，颜色标记区分计划、完成、截止、其他事件和专注。选中日期可浏览当天的活动和专注起止时间，并查看截至当天的周、月累计与七天、四周趋势。
- **倒数日**支持六种类型、置顶与编辑。全天事件按本地日期显示剩余天数。精确事件可选目标时分，页面可见时按秒刷新，到期后显示到期状态。
- **考试冲刺**从考试倒数日创建计划。设置起始日、每日容量和章节后生成预览，确认后批量创建复习任务。任务列表、日历和考试详情共享进度，手动保留的日期可锁定。
- **学习统计**显示今日和本周专注与完成的任务，提供近七天与近四周图表。提前结束的有效时长计入总时长，专注次数只包含完整完成。
- **个人中心**从「今日」右上角头像进入。可更改昵称，选择四款内置头像，独立设置深浅模式和六种全局配色，选择循环时长、系统默认通知声或闹钟声，开关声音与震动，在提醒检查中查看实际通知渠道、申请权限、打开渠道设置或发送测试通知，亦可查看软件版本和 Build。
- **数据管理**位于个人中心。学习历史可按完成日期筛选并查看关联专注时长。回收站支持恢复、永久删除和清空。可导出可读 JSON，或用系统文件选择器保存完整的 `.fpbackup` 文件。恢复时先显示记录数量，点击确认后替换数据。恢复前的状态另存为本机副本，同一页面可预览并恢复。

## 项目结构和技术栈

| 目录 | 职责 |
| --- | --- |
| `domain/src/main/kotlin` | 纯 Kotlin 计时状态机、周计划、筛选和统计计算 |
| `domain/src/test/kotlin` | JUnit 业务逻辑单元测试 |
| `app/src/main/java/app/focusplan/ui` | Compose、Material 3、Navigation Compose、ViewModel 和 StateFlow |
| `app/src/main/java/app/focusplan/data` | Room 实体与 DAO、仓库、事务与 DataStore |
| `app/src/main/java/app/focusplan/reminder` | AlarmManager、广播接收器、通知渠道及权限状态 |
| `app/src/androidTest` | Room 迁移、导航、计时持久化、个人资料与备份恢复的设备测试 |
| `app/schemas` | Room 历史版本结构，供迁移测试使用 |

项目使用 AGP 8.9.2、Gradle 8.11.1、Kotlin 与 Compose 编译插件 2.1.20、Compose BOM 2025.05.01、Navigation 2.9.0、Room 2.7.1、DataStore 1.1.7 和 Coroutines 1.10.2。编译与目标 API 为 35，Java 字节码目标为 17。

## 本地数据

| 表 | 主要字段和关联 |
| --- | --- |
| `tasks` | 任务、预计时长、计划与截止日期、完成与回收站状态，以及可空的标签、课程和考试计划关联。复习任务支持日期锁定 |
| `tags` | 自动 ID 和唯一名称 |
| `countdowns` | 自动 ID、名称、类型、目标日期、可空的本地目标分钟、备注、置顶、创建时间 |
| `courses` | 学期、名称、教师、备注、颜色和归档时间。规范化学期与名称组合唯一 |
| `exam_plans` | 考试名称与日期快照、复习起始日和每日分钟数。关联已有考试倒数日及可空课程 |
| `timetable_terms` | 学期名称和起止本地日期 |
| `timetable_rules` | 关联学期与已有课程，保存星期、起止时间、地点、周次范围和单双周规则 |
| `timetable_exceptions` | 原始课次日期与规则组合唯一，记录取消或调整后的日期、时间和地点 |
| `focus_sessions` | 专注模式、起止时间、有效时长、完成标记、可空任务及课程关联，附历史名称快照 |
| `timer_state` | 当前阶段、截止点、暂停与累计时长、任务关联，以及开始专注时的课程归属与名称 |
| `purged_completions` | 永久删除已完成任务时保留的匿名完成时间，用于历史统计 |
| `pending_timer_completions` | 当前设备尚待投递的阶段完成事件；与计时状态及专注记录同事务保存 |
| `restore_settings` | 恢复期间临时保存待写入 DataStore 的设置，完成后清除 |

日期使用本地历法的 epoch day。时间点使用 Unix epoch 毫秒，界面按设备时区显示。专注以结束当天归档。正计时手动保存且有效时长大于零时计为一次，提前结束的倒计时只计有效时长。休息和暂停均不计时。取消完成会更新任务统计。移入回收站保留任务关联；永久删除已完成任务时保留完成时间，专注记录保留时长、模式与任务名称快照。DataStore 保存昵称、头像、主题和计时提醒偏好。详见[数据库迁移与功能更新](docs/v0.4.md)。

当前 Room v7 包含从 v1 开始的连续迁移。备份 Schema 7 可导入 Schema 3–7，包含 DataStore 自习时段。全周休息和未设置使用不同表示。[逐版本兼容规则](docs/v0.6-final.md)

## 后台计时与限制

- 倒计时开始和继续时将目标结束时间写入 Room，通过 AlarmManager 调度提醒。接收器与应用恢复共用结算逻辑，专注记录与阶段转换在同一事务内提交。正计时按累计时长和最近开始时间推导显示，暂停时持久化累计值。
- 循环专注结束后从截止时间起算休息，休息结束停在待开始状态。即使后台回调晚至两个阶段都已结束，恢复时也会结算专注。单次倒计时到点后直接结束。
- Android 13+ 的通知需要用户授权，Android 12+ 可在设置中授予闹钟与提醒权限。无精确闹钟授权时通过普通闹钟提醒。系统取消精确闹钟授权导致原闹钟被取消时，重新打开应用会恢复调度。省电策略可能延迟提醒，通知渠道和勿扰模式可能影响声音及震动。
- 系统强制停止应用后，后台回调依赖系统恢复机制。重新打开应用会按持久化时间补结算。手动修改设备时间会影响基于时钟的计时截止点和显示。卸载或清除应用数据会删除本地记录。
- 本次交付为 Debug 签名构建。备份为本地明文文件，含个人资料和学习记录；文件上限为 32 MiB。可读 JSON 用于查阅，恢复时请选择完整备份文件。

Android 平台行为参考 [闹钟与精确闹钟权限](https://developer.android.com/develop/background-work/services/alarms) 和 [通知运行时权限](https://developer.android.com/develop/ui/views/notifications/notification-permission)。
