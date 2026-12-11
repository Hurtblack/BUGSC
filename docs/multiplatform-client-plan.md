# Windows / iOS 客户端实施边界（历史计划）

2026-12-11：产品现仅支持 Android 和 iOS。以下为原始迁移记录。当前构建说明见 [iOS 宿主](../iosApp/README.md)。

## 定位

Windows 和 iOS 是 SCMobiGlas 的新增客户端，不是从 Android 复制业务实现。

- `app` 保留 Android Fragment/XML UI，并依赖共享核心。
- `shared` 保存三端唯一的模型、规则、解析、Repository 和数据源接口。
- `composeApp` 保存 Windows 与 iOS 共用的 Compose Multiplatform UI。
- `iosApp` 是 SwiftUI 宿主；系统能力通过接口交给 iOS 实现。

## 代码归属规则

代码满足以下条件时直接保持原包名移入 `shared/commonMain`：

- 不引用 Android `Context`、View、Fragment 或资源 ID；
- 不依赖 JVM 独有 API；
- 相同输入在三端应得到相同结果。

代码包含平台行为时，先分离规则与适配器：

| 能力 | 共享层 | Android | Desktop | iOS |
|---|---|---|---|---|
| 本地设置 | key/value 接口 | SharedPreferences | 文件/Preferences | UserDefaults |
| 安全凭据 | credential 接口 | Keystore | DPAPI/Keychain | Keychain |
| 网络 | 请求模型与 Repository | 平台引擎 | JVM 引擎 | Darwin 引擎 |
| 资源 | 资源读取接口 | assets | classpath | Bundle |
| 外部网页 | open-url 接口 | Intent | 系统浏览器 | UIApplication |
| 登录网页 | 会话协议 | WebView | 浏览器/JCEF | WKWebView |
| 通知/闹钟 | 提醒模型 | AlarmManager | Windows 通知 | UserNotifications |

闹钟不是首版依赖。机库倒计时可以先共享，系统提醒由各平台按需实现。

## UI 接入顺序

UI 接入只选择当前已经稳定的能力，不以 WBCCU 作为样板：

1. 工具、资讯、查询、个人信息的自适应导航与页面容器；
2. BUG、蓝图、任务、矿物、维克洛、飞船等本地查询界面；
3. 新闻、每日 WB、SCM 市场等在线只读界面；
4. MobiGuide 与 SCM 登录、交易、仓库；
5. RSI 登录、Cookie、库存以及各平台通知。

宽屏使用侧边导航，窄屏/iPhone 使用底部导航；业务状态和页面内容尽量共享，窗口、返回手势、键鼠快捷键等由平台适配。

一级信息架构与 Android 手机版保持一致：

- 工具
- 资讯
- 查询
- 个人信息

具体功能均为二级页面。BUG、MobiGuide、灯状态计时和每日 WB 属于工具；蓝图、任务、飞船、维克洛、SCM 市场、仓库、矿物和 RSI 库存属于查询。不得为单个功能新增一级 Tab。

## 当前验证基线

- Kotlin 2.2.20
- Compose Multiplatform 1.7.3
- Android API 24+
- Desktop JVM 17
- iOS x64、arm64、simulator arm64 targets
- Windows 安装包目标：MSI、EXE（必须在 Windows 主机或 CI 上生成）

首个进入共享核心的现有实现是 `BlueprintCalculator`。它保持原包名，Android 已继续使用同一实现；共享单测、Desktop、Android 和 iOS simulator 编译均已验证。

## 已完成的客户端页面

### BUG 查询

- `Bug` 模型和内置问题数据位于 `shared/commonMain`；
- 搜索、标签、硬件条件、收藏条件和排序由 `BugQueryEngine` 统一实现；
- Android `BugRepository` 保留 SharedPreferences、分享码和本地投稿，只把查询委托给共享引擎；
- Desktop/iOS 从工具聚合页进入共用的搜索、筛选、列表、详情和临时收藏 UI；
- 宽屏为列表/详情双栏，窄屏为列表进入详情。

客户端收藏目前只保存在当前运行会话。平台存储接口接入后再与 Android 收藏数据格式统一。

### 工具页第一批

工具首页在 Android、Desktop 和 iOS 统一按以下优先级呈现：

1. 每日 WB
2. 灯状态计时辅助
3. MobiGuide
4. 其他已接入工具
5. BUG 分享/解决

未完成的 WBCCU 不进入工具首页。

- 每日 WB 的模型、折扣计算和内置快照位于 `shared/commonMain`；进入页面会主动同步，Android 直连 RSI，Desktop/iOS 拉取公开数据快照，失败时回退内置数据。
- 灯状态计时的 24/12/5 分钟推演、同步源解析和下一次开启时间计算位于 `shared/commonMain`；进入页面会主动同步权威锚点，失败时继续使用已有锚点，Desktop/iOS 同时支持手动校准。
- MobiGuide 的 OpenAI 兼容请求/响应协议位于 `shared/commonMain`；Desktop 使用 JVM HTTP，iOS 使用 `NSURLSession`，API Key 只保存在当前会话。
- Android 系统闹钟能力保持不变；Desktop/iOS 通知仍按平台适配器边界后续接入。

### 资讯与登录

- 资讯模型、HTML 摘要清理、图片链接规范化、分页与页数协议位于 `shared/commonMain`。
- Desktop/iOS 资讯页支持进入自动刷新、关键词搜索、分页加载、手动刷新和系统浏览器打开原文。
- CitizenWiki 返回 Cloudflare HTML 挑战时会给出明确提示，不会把网页内容当作新闻 JSON 解析。
- RSI 登录请求与响应状态机位于 `shared/commonMain`，支持账号密码、图片验证码和邮箱二步验证码；密码始终不保存。
- Windows 使用当前用户范围的 DPAPI 加密 RSI 会话，iOS 使用 Keychain；退出登录会同步清除安全存储。
- RSI 机库的共享轻量解析器支持条目、价格、保险和可礼赠/回收/升级状态；登录成功或恢复会话后自动同步，也可手动重试。
- 当前 OSS 构建的 SCM 后端登录原本处于禁用状态，Desktop/iOS 个人信息页只显示该状态，不提供无效登录表单。

### 查询页第一批

- 蓝图图鉴、任务搜索和矿物查询均使用 Android 已有 JSON 数据，通过构建期 Compose `files/` 资源打包到 Desktop/iOS，不维护重复数据副本。
- 共享查询层负责蓝图材料反查、任务标题/类型/地点/奖励蓝图检索，以及矿物中英文名、稀有度、星系和产地检索。
- 宽屏使用列表/详情双栏，窄屏使用列表进入详情；三项均支持即时关键词过滤。
- RSI 机库库存也作为查询页二级入口启用，复用个人信息页的登录态、安全存储和自动同步结果。
- 打包资源测试会读取真实蓝图、任务和采矿 JSON 并完成全量解析，防止资源路径或数据格式在构建时失效。
