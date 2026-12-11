# 阶段 0：迁移起点与功能对照

2026-09-28。本轮从已有脏工作区继续，HEAD 为 `569a789885b70b95ad9c8b8140b9647a15ed2468`，不能用 HEAD 代表本轮起点。开始时 `shared`、`composeApp`、`iosApp` 和多份文档未跟踪，Android 及资源已有大量修改。起始状态和公开文件 SHA-256 清单保存在本机 `/tmp/ios-migration-start-status.txt`、`/tmp/ios-migration-start.json`；未 reset、stash、提交或覆盖无关修改。

以下为源码基线，**不是 Android 实机验收**。Android 模拟器曾启动，但用户关闭并明确不继续；后续仅执行构建/单测，不再启动 Android 模拟器。因此主要页面及加载/空/错误/弹窗的 Android 基准截图仍缺失，不能标记阶段 0 全部验收通过。

| 入口 / 子流程 | Android 证据（app/src/main/java/com/euedrc/bugsc 下） | 起始共享程度 | 分发与验收边界 |
|---|---|---|---|
| 四栏导航、工具、查询聚合搜索、最近搜索 | MainActivity、ToolsFragment、QueryFragment、query/QuerySearchEngine | 简化 UI，聚合搜索 Android 专有 | OSS 本地可用；搜索空、无结果、别名与排序需对照 |
| BUG 搜索、GPU/CPU/显存/内存/类型筛选、排序、收藏 | BugListFragment、data/BugRepository | 模型和过滤共享；跨平台收藏原为内存 | 两分发本地可用；包含原用户投稿，保存键保持不变 |
| BUG 详情、投稿、分享码导入导出、Issue Council 文本/网页 | BugDetailFragment、BugSubmitFragment、BugIssueCouncilFormatter、IssueCouncilFragment | 详情简化 UI，其余 Android 专有/系统差异 | 旧页面保留；iOS 投稿/分享码留阶段 3 |
| 每日 WB 列表、价格/时间/外链、刷新与回退 | wb/WbFragment、WbRepository | 共享模型/简化 UI | 本地快照可用，远端独立验证 |
| 灯计时、同步、校准、设置、提醒 | HangarTimerFragment、HangarTimerEngine | 共享推演/简化 UI；提醒系统差异 | 不更改 Android 闹钟或已有设置 |
| MobiGuide 对话、配置、历史、查询工具、订单草稿和确认 | agent/AgentChatFragment、AgentSettingsFragment、AgentRuntime、ScmOrderDraftTool | 共享协议，跨平台基础对话 | 私有工具受分发限制；真实提交必须确认 |
| 角色修复、网站工具栏 | CharacterRepairFragment、ToolsFragment | Android 专有/网页 | 当前工具栏显示未启用提示；不扩展新能力 |
| 新闻刷新、搜索、分页、图片、外链 | news/NewsFragment、NewsRepository | 共享协议/简化 UI | 公开网络，挑战与缓存另验 |
| 蓝图图鉴、详情、品质材料计算、属性与任务反查 | blueprint/BlueprintFragment、BlueprintDetailSheet、BlueprintCalculator | 共享计算器，简化 UI | OSS 本地；不改变 Room 索引 |
| 任务搜索、合法性筛选、折叠标签、前置与奖励 | MissionQueryFragment、blueprint/MissionDetailSheet | 共享解析，简化 UI | 不以截断明细代替完整页面 |
| 矿物筛选、概率/含量、产地详情 | mining/MiningFragment | 共享解析，简化 UI | OSS 本地 |
| 飞船列表/在线详情/缓存、配装、槽位选择、电力、恢复 | shipfit/ShipFitFragment、ShipLoadoutFragment、ShipQueryRepository | Android 专有 | 本地两分发；在线受接口边界限制 |
| 维克洛交易/材料反查/任务与详情 | wikelo/WikeloFragment | 部分模型共享，UI 占位 | OSS 本地 |
| RSI 登录、验证码/二步验证、资料、机库/库存、退出 | RsiLoginFragment、InventoryFragment、RsiInventoryClient | 共享协议/简化 UI | 本轮不使用真实账户、不宣称认证通过 |
| SCM 登录/验证码、注册、找回/改密、资料、签到、退出 | scm/*Fragment、ProfileFragment | 共享基础协议，跨平台登录残缺 | Android full 私有实现；iOS 公开入口禁用 |
| 市场搜索/详情、出售求购、我的挂单、创建/编辑/撤销 | market/MarketFragment、MarketDetailFragment、publish/* | Android 专有 | full 接口；状态转换及写入确认阶段 6 |
| 交易列表/详情、各状态操作 | market/transaction/* | Android 专有 | full；不发起真实交易 |
| 仓库搜索/详情、创建/出入库与刷新 | warehouse/* | Android 专有 | full；库存写入另验 |
| 消息列表、会话、发送、分页、未读与角标 | chat/* | Android 专有 | full；不发送消息 |
| 协议/隐私/免责声明、版本更新、诊断导出 | LegalFragment、ProfileFragment、diagnostics/* | Android 专有/系统差异 | 不迁移 APK 更新流程到 iOS |
| WBCCU | wbccu/*、导航与 ToolsFragment | 历史 Android 实现 | 当前工具首页无入口；不因文件存在自动算启用功能 |

## BUG 视觉与数据基线

Android `fragment_bug_list.xml` 使用 12dp 页面边距、20sp 标题、卡片/输入区、类型与硬件筛选。`colors.xml` 的背景 `#060A10`、面板 `#0D1620`、强调色 `#21D4FF`、正文 `#D8EAF2`、次级文字 `#7C95A8` 为共享组件来源。共享详情完整显示全部解决步骤和注意事项；小屏单列，宽屏列表/详情并排。

收藏为 `bug_storage` SharedPreferences 中的 JSON 数组；用户投稿独立存储。迁移不改键名、分享码 `BUG|` 格式或用户投稿 JSON，不清空任何原数据。共享 Android 页读取同一 Repository，旧页面保留现有投稿、导入、导出、Issue Council 操作。

## 工具链起点

Kotlin 2.2.20、Compose Multiplatform 1.7.3、AGP 8.13.2、JDK 17、Xcode 26.6 / iOS SDK 26.5。首次构建因重复解压 Kotlin/Native 到内置盘失败（No space left on device），不是源码验证通过。后续复用 `~/.konan` 中现有同版本工具链，构建产物转存用户授权的 FP80 空间。最终结果见 verification.md。

本轮工具链调整：Compose Multiplatform 1.8.2，保留 Kotlin 2.2.20/AGP 8.13.2；依据官方 iOS 1.8 稳定版说明及兼容表，避免同时升级所有工具链。首次 1.8.2 插件下载也被内置盘空间阻断，因此本次验证使用 FP80 独立 Gradle 用户目录和项目缓存，起初保留全局缓存原位；后续空间再次不足时，经逐文件 SHA-256 校验，将原 Kotlin 编译器和公开 Kotlin Maven 缓存内容保留迁至 FP80，以原路径符号链接继续访问，详情见 verification.md。旧模块 build 产物经哈希校验迁至构建卷，`build.pre-ios-migration` 链接保留访问（仅本机排除跟踪）；新的 build 符号链接指向 FP80 的本次构建目录。这些链接和机器路径不提交，干净检出仍按默认目录构建。
